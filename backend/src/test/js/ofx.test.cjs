const test = require("node:test");
const assert = require("node:assert/strict");
const {parse, OfxError} = require("../../main/resources/static/ofx.js");

const leaf = (tag, value) => `<${tag}>${value}</${tag}>`;
const aggregate = (tag, value) => `<${tag}>${value}</${tag}>`;
function transaction({id = "fake-1", date = "20260612123000[-3:BRT]", type = "DEBIT", amount = "-12.34", name = "Café", extra = ""} = {}) {
  return aggregate("STMTTRN", leaf("TRNTYPE", type) + leaf("DTPOSTED", date) + leaf("TRNAMT", amount)
    + leaf("FITID", id) + leaf("NAME", name) + extra);
}
function statement(rows = transaction(), {currency = "BRL", account = "123-4", kind = "CHECKING"} = {}) {
  const status = aggregate("STATUS", leaf("CODE", "0") + leaf("SEVERITY", "INFO"));
  const bank = aggregate("BANKACCTFROM", leaf("BANKID", "999") + leaf("BRANCHID", "001")
    + leaf("ACCTID", account) + leaf("ACCTTYPE", kind));
  const list = aggregate("BANKTRANLIST", leaf("DTSTART", "20260601") + leaf("DTEND", "20260630") + rows);
  return aggregate("OFX", aggregate("BANKMSGSRSV1", aggregate("STMTTRNRS",
    leaf("TRNUID", "0") + status + aggregate("STMTRS", leaf("CURDEF", currency) + bank + list))));
}
const xml = body => '<?xml version="1.0" encoding="UTF-8"?>' + body;
const bytes = text => new TextEncoder().encode(text);
const bad = async (input, code) => assert.rejects(parse(input), error => error instanceof OfxError
  && (!code || error.code === code) && !error.message.includes("fake-1"));

test("XML preserves civil date, signed cents and does not expose bank identifiers", async () => {
  const result = await parse(bytes(xml(statement(transaction() + transaction({id: "fake-2", type: "CREDIT", amount: "10.01"})))));
  assert.equal(result.currency, "BRL");
  assert.deepEqual(result.transactions.map(({date, description, amountMinor, type}) => ({date, description, amountMinor, type})), [
    {date: "2026-06-12", description: "Café", amountMinor: "-1234", type: "DEBIT"},
    {date: "2026-06-12", description: "Café", amountMinor: "1001", type: "CREDIT"}
  ]);
  assert.match(result.transactions[0].id, /^ofx_[0-9a-f]{32}$/);
  assert.doesNotMatch(JSON.stringify(result), /fake-1|123-4|999/);
});

test("stable IDs are scoped to bank account and FITID", async () => {
  const id = async options => (await parse(bytes(xml(statement(transaction(options?.row), options))))).transactions[0].id;
  assert.equal(await id(), await id({row: {name: "Outro nome"}}));
  assert.notEqual(await id(), await id({account: "567-8"}));
  assert.notEqual(await id(), await id({row: {id: "fake-2"}}));
});

test("SGML with omitted scalar end tags and Windows-1252", async () => {
  const body = statement().replace(/<\/([A-Z0-9_.]+)>/g, (tag, name) =>
    ["OFX", "BANKMSGSRSV1", "STMTTRNRS", "STATUS", "STMTRS", "BANKACCTFROM", "BANKTRANLIST", "STMTTRN"].includes(name) ? tag : "");
  const header = "OFXHEADER:100\r\nDATA:OFXSGML\r\nVERSION:102\r\nENCODING:USASCII\r\nCHARSET:1252\r\n\r\n";
  const data = Uint8Array.from(Buffer.from(header + body, "latin1"));
  assert.equal((await parse(data)).transactions[0].description, "Café");
});

test("UTF-8 BOM and XML OFX processing instruction", async () => {
  const input = "\uFEFF" + xml('<?OFX OFXHEADER="200" VERSION="220"?>' + statement());
  assert.equal((await parse(bytes(input))).transactions.length, 1);
});

test("SGML rejects repeated declarations and incompatible UTF-8 BOMs", async () => {
  const header = "OFXHEADER:100\nDATA:OFXSGML\nVERSION:102\nENCODING:USASCII\nCHARSET:1252\n";
  for (const duplicate of ["OFXHEADER:100", "VERSION:103", "ENCODING:UTF-8", "CHARSET:NONE"]) {
    await bad(bytes(`${header}${duplicate}\n\n${statement()}`), "HEADER");
  }
  await bad(bytes(`\uFEFF${header}\n${statement()}`), "ENCODING");
  const utf8 = header.replace("USASCII", "UTF-8").replace("1252", "NONE");
  assert.equal((await parse(bytes(`\uFEFF${utf8}\n${statement()}`))).transactions[0].description, "Café");
  assert.equal((await parse(bytes(`${utf8.replace(/\n/g, "\r")}\r${statement()}`))).transactions.length, 1);
});

test("XML OFX declaration must use version 2.x and agree with the BOM", async () => {
  for (const header of [
    '<?OFX OFXHEADER="100" VERSION="102"?>', '<?OFX OFXHEADER="200" VERSION="300"?>',
    '<?OFX OFXHEADER="200" VERSION="220" VERSION="230"?>', '<?OFX VERSION="220"?>',
    '<?OFX OFXHEADER="200"VERSION="220"?>'
  ]) await bad(bytes(xml(header + statement())), "HEADER");
  await bad(bytes('\uFEFF<?xml version="1.0" encoding="windows-1252"?>' + statement()), "ENCODING");
  await bad(bytes('<?xml version="1.0\' encoding="UTF-8"?>' + statement()), "ENCODING");
  const valid = "<?OFX OFXHEADER='200' VERSION='230' SECURITY='NONE'?>";
  assert.equal((await parse(bytes(xml(valid + statement())))).transactions.length, 1);
});

test("civil dates retain valid fractional offsets and reject out-of-range offsets", async () => {
  for (const offset of ["+14", "-14.00", "+5.75", "-3:BRT"]) {
    assert.equal((await parse(bytes(xml(statement(transaction({date: `20260612123000[${offset}]`})))))).transactions[0].date, "2026-06-12");
  }
  for (const offset of ["+14.01", "-15", "-99:BRT"]) {
    await bad(bytes(xml(statement(transaction({date: `20260612123000[${offset}]` })))), "DATE");
  }
});

test("rejects ambiguous accounts, currency, missing fields, corrections and duplicates", async () => {
  for (const body of [
    statement(undefined, {currency: "USD"}), statement(undefined, {kind: "SAVINGS"}),
    statement(undefined, {account: ""}), statement(transaction({id: ""})),
    statement(transaction() + transaction()), statement(transaction({extra: leaf("CORRECTFITID", "fake-0")})),
    statement(transaction({extra: leaf("CORRECTACTION", "DELETE")})),
    statement(transaction({name: ""})), statement(transaction({type: "XFER"})),
    statement().replace("</BANKMSGSRSV1>", "</BANKMSGSRSV1><BANKMSGSRSV1></BANKMSGSRSV1>"),
    statement().replace(leaf("CURDEF", "BRL"), "")
  ]) await bad(bytes(xml(body)));
});

test("rejects invalid amounts and dates without rounding", async () => {
  for (const amount of ["12.34", "-0.00", "-1.234", "-1000000000", "NaN", "-1,20", "-1e2", ""]) {
    await bad(bytes(xml(statement(transaction({amount})))));
  }
  for (const date of ["20260230", "20260631235959", "20260612246000", "20260701", "00000101"]) {
    await bad(bytes(xml(statement(transaction({date})))));
  }
  assert.equal((await parse(bytes(xml(statement(transaction({amount: "-999999999.99"})))))).transactions[0].amountMinor, "-99999999999");
});

test("rejects external entities, DTD, malformed XML, duplicate fields and invalid encoding", async () => {
  for (const body of [
    '<!DOCTYPE OFX [<!ENTITY x SYSTEM "file:///secret">]>' + statement(),
    statement(transaction({name: "&unknown;"})), statement(transaction({name: "A & B"})),
    statement().replace("</STMTTRN>", ""), statement(transaction({extra: leaf("FITID", "other")}))
  ]) await bad(bytes(xml(body)));
  const invalid = Uint8Array.from([...bytes('<?xml version="1.0" encoding="UTF-8"?>'), 0xff]);
  await bad(invalid, "ENCODING");
  await assert.rejects(parse(bytes(xml(statement())), {encoding: "windows-1252"}), OfxError);
});

test("enforces byte and transaction limits", async () => {
  await bad(new Uint8Array(65537), "SIZE");
  const rows = Array.from({length: 201}, (_, i) => transaction({id: "fake-" + i})).join("");
  await bad(bytes(xml(statement(rows))), "COUNT");
  assert.equal((await parse(bytes(xml(statement(rows.slice(0, rows.lastIndexOf("<STMTTRN>"))))))).transactions.length, 200);
});

function cardStatement(rows = transaction(), {currency = "BRL", account = "card-fake-abc", key = ""} = {}) {
  const status = aggregate("STATUS", leaf("CODE", "0") + leaf("SEVERITY", "INFO"));
  const card = aggregate("CCACCTFROM", leaf("ACCTID", account) + (key ? leaf("ACCTKEY", key) : ""));
  const list = aggregate("BANKTRANLIST", leaf("DTSTART", "20260601") + leaf("DTEND", "20260630") + rows);
  return aggregate("OFX", aggregate("CREDITCARDMSGSRSV1", aggregate("CCSTMTTRNRS",
    leaf("TRNUID", "0") + status + aggregate("CCSTMTRS", leaf("CURDEF", currency) + card + list))));
}

function signedCard(body, {org = "", fid = "", bid = ""}) {
  const status = aggregate("STATUS", leaf("CODE", "0") + leaf("SEVERITY", "INFO"));
  const fi = (org ? leaf("ORG", org) : "") + (fid ? leaf("FID", fid) : "");
  const signon = aggregate("SIGNONMSGSRSV1", aggregate("SONRS", status
    + (fi ? aggregate("FI", fi) : "") + (bid ? leaf("INTU.BID", bid) : "")));
  return body.replace("<OFX>", "<OFX>" + signon);
}

test("same partial card and FITID from distinct issuers prepare separate purchases with stable legacy keys", async () => {
  const read = async (issuer, options = {}, row = {}) => parse(bytes(xml(signedCard(
    cardStatement(transaction(row), {account:"7890", ...options}), issuer))));
  const first = {org:"Banco Fictício", fid:"fake-A"};
  const result = await read(first);
  const id = result.transactions[0].id;
  const oldHash = require("node:crypto").createHash("sha256")
    .update(JSON.stringify(["clara-ofx-card-v1", "7890", "", "fake-1"])).digest("hex").slice(0, 32);
  assert.match(id, /^ofx_card_[a-f0-9]{32}_[a-f0-9]{32}$/);
  assert.equal(id.slice(0, 41), "ofx_card_" + oldHash);
  const key = async (...args) => (await read(...args)).transactions[0].id;
  assert.equal(id, await key(first));
  assert.equal(id, await key({org:" BANCO  FICTÍCIO ", fid:"fake-A", bid:"extra"}));
  assert.equal(id, await key(first, {}, {name:"Nome revisado", amount:"-15.42", date:"20260614"}));
  for (const issuer of [{...first, fid:"fake-B"}, {...first, org:"Outro banco"}]) {
    const second = await key(issuer);
    assert.notEqual(id, second);
    assert.equal(second.slice(0, 41), id.slice(0, 41));
  }
  for (const account of [{account:"7891"}, {key:"card-key"}]) assert.notEqual(id, await key(first, account));
  assert.notEqual(id, await key(first, {}, {id:"fake-2"}));
  assert.notEqual(await key({bid:"issuer-A"}), await key({bid:"issuer-B"}));
  assert.notEqual(await key({org:"Shared", bid:"issuer-A"}), await key({org:"Shared", bid:"issuer-B"}));
  assert.notEqual(await key({fid:"issuer-A"}), await key({fid:"issuer-B"}));
  assert.notEqual(await key({org:"issuer-A"}), await key({org:"issuer-B"}));
  const prepared = require("../../main/resources/static/ofx-review.js").csv(result.transactions, ["CARD_PURCHASE"]);
  assert.equal(prepared.split("\n")[1], id + ",2026-06-12,Café,1234,CARD_PURCHASE");
  assert.doesNotMatch(JSON.stringify(result) + prepared, /fake-1|fake-A|Banco Fictício/);
});

test("SGML and XML identify the same issuer despite the optional vendor code", async () => {
  const body = signedCard(cardStatement(undefined, {account:"7890"}), {org:"Fictícia", fid:"issuer-1"});
  const sgml = body.replace(/<\/(ORG|FID|ACCTID|DTPOSTED|TRNTYPE|TRNAMT|FITID|NAME)>/g, "");
  const header = "OFXHEADER:100\nDATA:OFXSGML\nVERSION:102\nENCODING:UTF-8\nCHARSET:NONE\n";
  const vendor = body.replace("</SONRS>", "<INTU.BID>extra</INTU.BID></SONRS>");
  assert.deepEqual(await parse(bytes(header + sgml)), await parse(bytes(xml(vendor))));
  await bad(bytes(xml(body.replace("</FI>", "<FID>other</FID></FI>"))), "DUPLICATE_FIELD");
});

test("unidentified partial card needs manual review, while a stable card keeps its original ID", async () => {
  for (const account of ["7890", "XXXX-7890", "1234XXXX5678"]) {
    await bad(bytes(xml(cardStatement(undefined, {account}))), "CARD_ISSUER");
    await bad(bytes(xml(signedCard(cardStatement(undefined, {account}), {}))), "CARD_ISSUER");
  }
  for (const options of [{account:"card-fake-abc"}, {account:"7890", key:"key-fake"}]) {
    const result = await parse(bytes(xml(cardStatement(undefined, options))));
    const oldHash = require("node:crypto").createHash("sha256")
      .update(JSON.stringify(["clara-ofx-card-v1", options.account, options.key || "", "fake-1"])).digest("hex");
    assert.equal(result.transactions[0].id, "ofx_card_" + oldHash.slice(0, 32));
  }
});

test("card OFX keeps debits, credits and payments signed without exposing identifiers", async () => {
  const rows = transaction() + transaction({id:"fake-2", type:"CREDIT", amount:"+10.01"})
    + transaction({id:"fake-3", type:"PAYMENT", amount:"27.55"});
  const result = await parse(bytes(xml(cardStatement(rows))));
  assert.equal(result.accountType, "CREDIT_CARD");
  assert.equal(result.currency, "BRL");
  assert.deepEqual(result.transactions.map(({type, amountMinor}) => [type, amountMinor]),
    [["DEBIT", "-1234"], ["CREDIT", "1001"], ["PAYMENT", "2755"]]);
  assert.ok(result.transactions.every(row => /^ofx_card_[a-f0-9]{32}$/.test(row.id)));
  assert.doesNotMatch(JSON.stringify(result), /card-fake-abc|fake-[123]/);
});

test("card IDs are stable and scoped separately from current-account IDs", async () => {
  const id = async (body) => (await parse(bytes(xml(body)))).transactions[0].id;
  const first = await id(cardStatement());
  assert.equal(first, await id(cardStatement(transaction({name:"Outro comércio"}))));
  assert.notEqual(first, await id(cardStatement(undefined, {account:"card-fake-def"})));
  assert.notEqual(first, await id(cardStatement(undefined, {key:"key-fake"})));
  assert.notEqual(first, await id(cardStatement(transaction({id:"fake-2"}))));
  assert.notEqual(first, await id(statement()));
  const hash = require("node:crypto").createHash("sha256")
    .update(JSON.stringify(["clara-ofx-v1", "999", "001", "123-4", "fake-1"])).digest("hex");
  assert.equal(await id(statement()), "ofx_" + hash.slice(0, 32));
});

test("card SGML supports omitted scalar closing tags", async () => {
  const body = cardStatement().replace(/<\/([A-Z0-9_.]+)>/g, (tag, name) =>
    ["OFX", "CREDITCARDMSGSRSV1", "CCSTMTTRNRS", "STATUS", "CCSTMTRS", "CCACCTFROM", "BANKTRANLIST", "STMTTRN"].includes(name) ? tag : "");
  const header = "OFXHEADER:100\nDATA:OFXSGML\nVERSION:102\nENCODING:UTF-8\nCHARSET:NONE\n";
  assert.equal((await parse(bytes(header + body))).transactions[0].amountMinor, "-1234");
});

test("card refuses mixed statements, accounts, currencies, pending and suspect transaction types or signs", async () => {
  for (const body of [
    cardStatement().replace("</OFX>", statement().slice(5)),
    cardStatement().replace("</CCACCTFROM>", "</CCACCTFROM><CCACCTFROM><ACCTID>other</ACCTID></CCACCTFROM>"),
    cardStatement().replace("</CCSTMTTRNRS>", "</CCSTMTTRNRS><CCSTMTTRNRS></CCSTMTTRNRS>"),
    cardStatement(undefined, {currency:"USD"}), cardStatement(undefined, {account:""}),
    cardStatement(undefined, {account:"****1234"}),
    cardStatement().replace("</BANKTRANLIST>", "</BANKTRANLIST><BANKTRANLISTP></BANKTRANLISTP>"),
    cardStatement(transaction({extra: leaf("CORRECTFITID", "old-fake")})),
    cardStatement(transaction({type:"XFER"})), cardStatement(transaction({type:"DEBIT", amount:"1"})),
    cardStatement(transaction({type:"CREDIT", amount:"-1"})),
    cardStatement(transaction({type:"PAYMENT", amount:"-1"})),
    cardStatement(transaction({name:"Compra card-fake-abc"})),
    cardStatement(transaction({name:"Compra fake-1"}))
  ]) await bad(bytes(xml(body)));
  await bad(bytes(xml(statement(transaction({type:"PAYMENT",amount:"1"})))), "TYPE");
});
