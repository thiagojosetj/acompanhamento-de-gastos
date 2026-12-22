"use strict";

const test = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const vm = require("node:vm");
const sheet = require("../../main/resources/static/bank-sheet.js");
const review = require("../../main/resources/static/ofx-review.js");

const bytes = text => new TextEncoder().encode(text).buffer;
const read = text => sheet.read(bytes(text));
const options = (overrides = {}) => ({bank: "btg", source: "account", alias: "carteira-01",
  date: 0, description: 1, amount: 2, id: -1, ...overrides});
const rows = (data, headers = ["Dia", "Histórico", "Valor"]) => ({headers, rows: data});
const error = code => exception => exception.code === code && exception.message === code;

test("rejects balances, non-BRL and missing explicit currencies before review", async () => {
  const line = ["05/09/2026", "Compra teste", "-1,00"];
  for (const title of ["SaldoFinal", "saldo disponível", "ClosingBalance"]) {
    await assert.rejects(sheet.parse(rows([line], ["Data", "Descrição", title]), options()), error("MAPPING"));
  }
  for (const title of ["Valor em USD", "Preço (€)", "Valor US$", "Valor em dólares"]) {
    await assert.rejects(sheet.parse(rows([line], ["Data", "Descrição", title]), options()), error("AMOUNT"));
  }
  for (const title of ["Moeda", "Currency", "Código da moeda", "Moeda da transação"]) {
    const headers = ["Data", "Descrição", "Valor (R$)", title];
    const good = [...line, "BRL"];
    assert.equal((await sheet.parse(rows([good], headers), options())).transactions.length, 1);
    for (const other of ["", "USD", "EUR", "BRL/USD"]) {
      await assert.rejects(sheet.parse(rows([good, [...line, other]], headers), options()), error("AMOUNT"));
    }
  }
});

test("synthetic BTG semicolon text with BOM maps account movements for review", async () => {
  const table = read('\uFEFFData;Descrição;Movimento;ID\r\n"2/3/2026";"Café";"-R$ 1.234,56";synthetic-1\r\n03/03/2026;Recebido;+45,67;synthetic-2\r\n');
  assert.deepEqual(table.headers, ["Data", "Descrição", "Movimento", "ID"]);
  const parsed = await sheet.parse(table, options({id: 3}));
  assert.deepEqual(Object.keys(parsed), ["currency", "transactions"]);
  assert.equal(parsed.currency, "BRL");
  assert.deepEqual(parsed.transactions.map(({id, ...rest}) => rest), [
    {date: "2026-03-02", description: "Café", amountMinor: "-123456", type: "DEBIT"},
    {date: "2026-03-03", description: "Recebido", amountMinor: "4567", type: "CREDIT"}
  ]);
  assert.ok(parsed.transactions.every(row => /^ofx_[a-f0-9]{32}$/.test(row.id)));
  assert.match(review.csv(parsed.transactions, ["EXPENSE", "INCOME"]), /2026-03-02,Café,123456,EXPENSE/);
});

test("synthetic Rico comma text requires quoted decimal cells and normalizes card-positive purchases", async () => {
  const table = read('Movimento,Dia,ID,Detalhe\n"R$ 20,50",2026-02-28,A,"Compra com cartão"\n"-5,00",2026-02-28,B,Crédito');
  const selected = options({bank: "rico", source: "card-positive", amount: 0, date: 1, id: 2, description: 3});
  const parsed = await sheet.parse(table, selected);
  assert.equal(parsed.accountType, "CREDIT_CARD");
  assert.deepEqual(parsed.transactions.map(row => [row.amountMinor, row.type]), [["-2050", "DEBIT"], ["500", "CREDIT"]]);
  assert.ok(parsed.transactions.every(row => /^ofx_card_[a-f0-9]{32}$/.test(row.id)));
  assert.match(review.csv(parsed.transactions, ["CARD_PURCHASE", "SKIP"]), /20?50,CARD_PURCHASE/);
  assert.throws(() => review.csv(parsed.transactions, ["CARD_PURCHASE", "INCOME"]));
  const correctedSign = await sheet.parse(table, {...selected, source: "card-negative"});
  assert.deepEqual(correctedSign.transactions.map(row => row.id), parsed.transactions.map(row => row.id));
});

test("synthetic XP tab file supports negative card convention and ordinal for identical rows", async () => {
  const table = read('Quando\tMovimento\tDetalhe\n1/1/2026\t-1,01\tCompra\n01/01/2026\t-R$ 1,01\tCompra\n2026-01-02\t+3,00\tRecebimento');
  const selected = options({bank: "xp", source: "card-negative", description: 2, amount: 1});
  const parsed = await sheet.parse(table, selected);
  assert.deepEqual(parsed.transactions.map(row => row.amountMinor), ["-101", "-101", "300"]);
  assert.equal(new Set(parsed.transactions.map(row => row.id)).size, 3);
  const another = await sheet.parse({...table, rows: [...table.rows].reverse()}, selected);
  assert.deepEqual(new Set(another.transactions.map(row => row.id)), new Set(parsed.transactions.map(row => row.id)));
  assert.deepEqual((await sheet.parse(table, selected)).transactions, parsed.transactions);
  const alias = await sheet.parse(table, {...selected, alias: "outra-carteira"});
  const bank = await sheet.parse(table, {...selected, bank: "rico"});
  for (const different of [alias, bank]) assert.ok(different.transactions.every(row => !parsed.transactions.some(prior => row.id === prior.id)));
});

test("rejects malformed, empty, ambiguous, excessive and invalid UTF-8 input without exposing content", () => {
  for (const invalid of [
    "", "a;b;c\n", "a;b;c\n1;2", "a;b;b\n1;2;3", "a;b;B\n1;2;3",
    "a; ;c\n1;2;3", "a;b;c\n1;2;3\n\n", "a;b;c\n1;\"broken;3", 'a;b;c\n1;"a\nb";3',
    'a;b;c\n1;"a"x;3', 'a;b;c\n1;a"b;3', "a;b;c\r1;2;3", "a;b;c\n1;\x00;3",
    "a;b,c\n1;2,3", "a;b;c\n" + "1;2;3\n".repeat(201), "a;b;c\n1;" + "x".repeat(65536) + ";3"
  ]) assert.throws(() => read(invalid), error("FORMAT"));
  assert.throws(() => sheet.read(Uint8Array.of(0xff, 0xfe, 0x00, 0xd8).buffer), error("ENCODING"));
  const quoted = read('a;b;c\n1;"aspas ""duplas""";3');
  assert.deepEqual(quoted.rows, [["1", 'aspas "duplas"', "3"]]);
});

test("Windows-1252 is explicit, preserves accents and refuses incompatible BOMs", async () => {
  const encoded = Uint8Array.from(Buffer.from("Data;Descrição;Valor\r\n1/2/2026;Café;12,34\r\n", "latin1")).buffer;
  assert.throws(() => sheet.read(encoded), error("ENCODING"));
  const table = sheet.read(encoded, {encoding: "windows-1252"});
  assert.deepEqual(table.headers, ["Data", "Descrição", "Valor"]);
  assert.deepEqual(table.rows, [["1/2/2026", "Café", "12,34"]]);
  const parsed = await sheet.parse(table, options());
  assert.equal(parsed.transactions[0].description, "Café");
  assert.equal(parsed.transactions[0].amountMinor, "1234");
  const utf8 = bytes("\uFEFFData;Descrição;Valor\n1/2/2026;Café;12,34");
  assert.throws(() => sheet.read(utf8, {encoding: "windows-1252"}), error("ENCODING"));
  assert.deepEqual(sheet.read(utf8, {encoding: "utf-8"}).rows, [["1/2/2026", "Café", "12,34"]]);
  assert.throws(() => sheet.read(Uint8Array.of(0xff, 0xfe, 0x41, 0).buffer, {encoding: "windows-1252"}), error("ENCODING"));
  assert.throws(() => sheet.read(bytes("A;B\nC;D"), {encoding: "iso-8859-1"}), error("ENCODING"));
});

test("skips only the requested physical prefix and still rejects ambiguous or excessive tables", () => {
  const prefix = "Movimentos de exemplo\r\n\r\nPeríodo selecionado\r\n";
  const data = "Data;Descrição;Valor\r\n1/2/2026;Café;12,34\r\n";
  const full = bytes(prefix + data);
  assert.throws(() => sheet.read(full), error("FORMAT"));
  assert.throws(() => sheet.read(full, {skipLines: 2}), error("FORMAT"));
  assert.deepEqual(sheet.read(full, {skipLines: 3}), read(data));
  assert.throws(() => sheet.read(full, {skipLines: 4}), error("FORMAT"));
  for (const skipLines of [-1, 11, 1.5, "3", null]) assert.throws(() => sheet.read(full, {skipLines}), error("FORMAT"));
  const ten = "Título\n".repeat(10);
  const twoHundred = "Data;Descrição;Valor\n" + "1/2/2026;Café;12,34\n".repeat(200);
  assert.equal(sheet.read(bytes(ten + twoHundred), {skipLines: 10}).rows.length, 200);
  assert.throws(() => sheet.read(bytes(ten + twoHundred + "1/2/2026;Café;12,34\n"), {skipLines: 10}), error("FORMAT"));
  assert.throws(() => sheet.read(bytes("x".repeat(65536) + "\n" + data), {skipLines: 1}), error("FORMAT"));
  assert.throws(() => sheet.read(bytes("Título\na;b,c\n1;2,3"), {skipLines: 1}), error("FORMAT"));
  assert.throws(() => sheet.read(bytes("Título\na;a;c\n1;2;3"), {skipLines: 1}), error("FORMAT"));
  assert.throws(() => sheet.read(bytes("Título\na;b;c\n1;\"a\nb\";3"), {skipLines: 1}), error("FORMAT"));
  assert.throws(() => sheet.read(Uint8Array.from([0xff, 10, ...new Uint8Array(bytes(data))]).buffer,
    {skipLines: 1}), error("ENCODING"));
});

test("rejects invalid mappings, dates, descriptions, identifiers and non-BRL amounts", async () => {
  const good = rows([["2026-02-28", "Movimento", "1,00"]]);
  for (const override of [{alias: ""}, {alias: "a".repeat(33)}, {alias: "x\n"}, {bank: "outro"}, {source: "other"},
    {date: 1}, {description: 3}, {id: 2}, {id: -2}, {amount: 1.5}]) {
    await assert.rejects(sheet.parse(good, options(override)), error("MAPPING"));
  }
  await assert.rejects(sheet.parse({...good, headers: ["Data", "Detalhe", "Saldo disponível"]}, options()), error("MAPPING"));
  for (const date of ["2026-02-29", "1900-02-29", "0000-01-01", "9999-12-31", "2026-06-31", "31/13/2026", "1/1/26", "=TODAY()"]) {
    await assert.rejects(sheet.parse(rows([[date, "Movimento", "1,00"]]), options()), error("DATE"));
  }
  for (const description of ["", "     ", "a".repeat(121), "texto, inválido", 'texto "inválido"', "linha\x00", "=1+1", "Saldo anterior"]) {
    await assert.rejects(sheet.parse(rows([["2026-02-28", description, "1,00"]]), options()), error("DESCRIPTION"));
  }
  for (const amount of ["0,00", "-0,00", "1.234", "1.23", "1,2", "1,234", "1,234.56", "1.23,45",
    "1.000.000.000,00", "R$ USD 1,00", "USD 3,00", "$ 1,00", "Saldo 1,00", "1 234,56", "--1,00", "(1,00)", "=1+1"]) {
    await assert.rejects(sheet.parse(rows([["2026-02-28", "Movimento", amount]]), options()), error("AMOUNT"));
  }
  const four = ["Data", "Detalhe", "Valor", "ID"];
  for (const fit of ["", "=A1", "a".repeat(256)]) {
    await assert.rejects(sheet.parse(rows([["2026-02-28", "Movimento", "1,00", fit]], four), options({id: 3})), error("FITID"));
  }
  await assert.rejects(sheet.parse(rows([["2026-02-28", "Movimento", "1,00", "A"], ["2026-03-01", "Outro", "1,00", " A "]], four), options({id: 3})), error("FITID"));
});

test("normalizes equivalent dates, signs, Unicode and money while separating explicit IDs from synthetic IDs", async () => {
  const first = rows([["1/2/2000", "Cafe\u0301", "R$ +999.999.999,99"]]);
  const second = rows([["2000-02-01", "Café", "999999999,99"]]);
  const firstParsed = await sheet.parse(first, options());
  const secondParsed = await sheet.parse(second, options());
  assert.deepEqual(firstParsed, secondParsed);
  assert.equal(firstParsed.transactions[0].amountMinor, "99999999999");
  const withId = await sheet.parse(rows([["2000-02-01", "Café", "999999999,99", "ID-1"]], ["A", "B", "C", "D"]), options({id: 3}));
  assert.notEqual(withId.transactions[0].id, firstParsed.transactions[0].id);
  const changed = await sheet.parse(rows([["2000-02-01", "Café", "1,00", "ID-1"]], ["A", "B", "C", "D"]), options({id: 3}));
  assert.equal(changed.transactions[0].id, withId.transactions[0].id);
});

test("global browser entry point fails safely when cryptographic digest is unavailable", async () => {
  const source = fs.readFileSync(path.join(__dirname, "../../main/resources/static/bank-sheet.js"), "utf8");
  const sandbox = vm.createContext({TextEncoder, TextDecoder});
  const browserSheet = vm.runInContext(source + "\n;ClaraSheet;", sandbox);
  await assert.rejects(browserSheet.parse(rows([["2026-02-28", "Movimento", "1,00"]]), options()), error("CRYPTO"));
});
