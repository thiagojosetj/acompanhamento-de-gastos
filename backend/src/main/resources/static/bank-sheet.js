/* Explicitly mapped, local reader for delimited text exported from spreadsheets. */
(function (root) {
  "use strict";

  class SheetError extends Error {
    constructor(code) { super(code); this.name = "SheetError"; this.code = code; }
  }
  const fail = code => { throw new SheetError(code); };
  const controls = /[\x00-\x1f\x7f-\x9f\u2028\u2029\uFEFF]/;
  const banks = new Set(["btg", "rico", "xp"]);
  const sources = new Set(["account", "card-negative", "card-positive"]);

  function headersValid(headers) {
    if (!Array.isArray(headers) || headers.length < 2) return false;
    const names = new Set();
    for (const header of headers) {
      if (typeof header !== "string" || !header.trim() || controls.test(header)) return false;
      const name = header.trim().normalize("NFC").toLowerCase();
      if (names.has(name)) return false;
      names.add(name);
    }
    return true;
  }

  function fields(line, delimiter) {
    const result = [];
    let position = 0;
    while (true) {
      let value = "";
      if (line[position] === '"') {
        position++;
        let closed = false;
        while (position < line.length) {
          const character = line[position++];
          if (character !== '"') value += character;
          else if (line[position] === '"') { value += '"'; position++; }
          else { closed = true; break; }
        }
        if (!closed || position < line.length && line[position] !== delimiter) return null;
      } else {
        const start = position;
        while (position < line.length && line[position] !== delimiter) position++;
        value = line.slice(start, position);
        if (value.includes('"')) return null;
      }
      result.push(value);
      if (position === line.length) return result;
      position++;
    }
  }

  function tableWithDelimiter(lines, delimiter) {
    const headers = fields(lines[0], delimiter);
    if (!headersValid(headers)) return null;
    const rows = [];
    for (const line of lines.slice(1)) {
      const row = fields(line, delimiter);
      if (!row || row.length !== headers.length) return null;
      rows.push(row);
    }
    return {headers: headers.map(header => header.trim()), rows};
  }

  function read(bytes, options = {}) {
    if (!(bytes instanceof ArrayBuffer) || !bytes.byteLength || bytes.byteLength > 65536) fail("FORMAT");
    if (!options || typeof options !== "object") fail("FORMAT");
    const encoding = options.encoding === undefined ? "utf-8" : options.encoding;
    const skipLines = options.skipLines === undefined ? 0 : options.skipLines;
    if (encoding !== "utf-8" && encoding !== "windows-1252") fail("ENCODING");
    if (!Number.isInteger(skipLines) || skipLines < 0 || skipLines > 10) fail("FORMAT");
    const prefix = new Uint8Array(bytes, 0, Math.min(3, bytes.byteLength));
    const utf8Bom = prefix[0] === 0xef && prefix[1] === 0xbb && prefix[2] === 0xbf;
    const utf16Bom = (prefix[0] === 0xff && prefix[1] === 0xfe) || (prefix[0] === 0xfe && prefix[1] === 0xff);
    if (utf16Bom || utf8Bom && encoding !== "utf-8") fail("ENCODING");
    let text;
    try { text = new TextDecoder(encoding, {fatal: true}).decode(bytes); }
    catch (_) { fail("ENCODING"); }
    text = text.replace(/\r\n/g, "\n");
    if (/[\x00-\x08\x0b-\x1f\x7f-\x9f\u2028\u2029\uFEFF]/.test(text)) fail("FORMAT");
    let lines = text.split("\n");
    if (lines.at(-1) === "") lines.pop();
    lines = lines.slice(skipLines);
    if (lines.length < 2 || lines.length > 201 || lines.some(line => !line.trim())) fail("FORMAT");
    const candidates = [";", ",", "\t"].map(delimiter => tableWithDelimiter(lines, delimiter)).filter(Boolean);
    if (candidates.length !== 1) fail("FORMAT");
    return candidates[0];
  }

  function validateTable(table) {
    if (!table || !headersValid(table.headers) || !Array.isArray(table.rows) ||
        !table.rows.length || table.rows.length > 200) fail("FORMAT");
    for (const row of table.rows) {
      if (!Array.isArray(row) || row.length !== table.headers.length ||
          Array.from(row).some(cell => typeof cell !== "string" || /[\r\n]/.test(cell))) fail("FORMAT");
    }
  }

  function balanceLabel(text) {
    return text.trim().normalize("NFD").replace(/\p{M}/gu, "").toLowerCase();
  }

  function mapping(table, options) {
    if (!options || !banks.has(options.bank) || !sources.has(options.source) ||
        typeof options.alias !== "string" || options.alias.length < 1 || options.alias.length > 32 ||
        /[^A-Za-z0-9_-]/.test(options.alias)) fail("MAPPING");
    const indexes = [options.date, options.description, options.amount];
    if (options.id !== -1) indexes.push(options.id);
    if (indexes.some(index => !Number.isInteger(index) || index < 0 || index >= table.headers.length) ||
        new Set(indexes).size !== indexes.length) fail("MAPPING");
    const label = balanceLabel(table.headers[options.amount]);
    if (/saldo|balance/.test(label)) fail("MAPPING");
    if (/[$€£¥]|(?:^|[^a-z])(?:usd|eur|gbp|ars|jpy|dolar(?:es)?|euro(?:s)?)(?:$|[^a-z])/.test(label.replace(/r\$/g, ""))) fail("AMOUNT");
    table.headers.forEach((header, index) => {
      const heading = balanceLabel(header).replace(/[\s_-]+/g, "");
      if (/^(?:moeda(?:da(?:compra|transacao)|original)?|currency(?:code)?|codigodamoeda)$/.test(heading)
          && table.rows.some(row => !/^(?:brl|r\$|real|reais)$/.test(balanceLabel(row[index])))) fail("AMOUNT");
    });
    return {bank: options.bank, source: options.source, alias: options.alias,
      date: options.date, description: options.description, amount: options.amount, id: options.id};
  }

  function civilDate(raw) {
    const value = raw.trim();
    const iso = /^(\d{4})-(\d{2})-(\d{2})$/.exec(value);
    const local = /^(\d{1,2})\/(\d{1,2})\/(\d{4})$/.exec(value);
    if (!iso && !local || controls.test(raw)) fail("DATE");
    const [year, month, day] = (iso ? iso.slice(1) : [local[3], local[2], local[1]]).map(Number);
    const leap = year % 4 === 0 && (year % 100 !== 0 || year % 400 === 0);
    const length = [31, leap ? 29 : 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31][month - 1];
    if (year < 1 || year > 9998 || !length || day < 1 || day > length) fail("DATE");
    return [String(year).padStart(4, "0"), String(month).padStart(2, "0"), String(day).padStart(2, "0")].join("-");
  }

  function description(raw) {
    const value = raw.trim().normalize("NFC");
    if (!value || value.length > 120 || controls.test(raw) || /[,"]/.test(value) || value.startsWith("=") ||
        /^(?:saldo(?:\s+(?:inicial|anterior|final|atual|disponivel|do dia|em conta))?|(?:opening |closing |available |current )?balance)$/.test(balanceLabel(value))) fail("DESCRIPTION");
    return value;
  }

  function signedAmount(raw, source) {
    if (controls.test(raw)) fail("AMOUNT");
    let value = raw.trim();
    let sign = "";
    if (/^[+-]/.test(value)) {
      sign = value[0];
      value = value.slice(1).trimStart();
    }
    if (value.startsWith("R$")) {
      value = value.slice(2).trimStart();
      if (!sign && /^[+-]/.test(value)) {
        sign = value[0];
        value = value.slice(1).trimStart();
      }
    }
    if (!/^(?:\d+|[1-9]\d{0,2}(?:\.\d{3})+),\d{2}$/.test(value)) fail("AMOUNT");
    const digits = value.replace(/[.,]/g, "").replace(/^0+(?=\d)/, "");
    if (digits === "0" || digits.length > 11) fail("AMOUNT");
    const negative = (sign === "-") !== (source === "card-positive");
    return {amountMinor: (negative ? "-" : "") + digits, type: negative ? "DEBIT" : "CREDIT"};
  }

  function explicitId(raw) {
    const value = raw.trim().normalize("NFC");
    if (!value || value.length > 255 || controls.test(raw) || value.startsWith("=")) fail("FITID");
    return value;
  }

  async function parse(table, options) {
    validateTable(table);
    const selected = mapping(table, options);
    const card = selected.source !== "account";
    const namespace = ["clara-sheet-v1", selected.bank, selected.alias, card ? "card" : "account"];
    const ids = new Set(), ordinals = new Map(), prepared = [];
    for (const row of table.rows) {
      const date = civilDate(row[selected.date]);
      const detail = description(row[selected.description]);
      const movement = signedAmount(row[selected.amount], selected.source);
      let identity;
      if (selected.id !== -1) {
        const fit = explicitId(row[selected.id]);
        if (ids.has(fit)) fail("FITID");
        ids.add(fit);
        identity = [...namespace, "id", fit];
      } else {
        const content = [date, detail, movement.amountMinor];
        const fingerprint = JSON.stringify(content);
        const ordinal = (ordinals.get(fingerprint) || 0) + 1;
        ordinals.set(fingerprint, ordinal);
        identity = [...namespace, "content", ...content, ordinal];
      }
      prepared.push({identity, date, description: detail, ...movement});
    }
    const crypto = root.crypto || (typeof require === "function" ? require("node:crypto").webcrypto : null);
    if (!crypto?.subtle) fail("CRYPTO");
    const transactions = [];
    for (const row of prepared) {
      let digest;
      try { digest = new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(JSON.stringify(row.identity)))); }
      catch (_) { fail("CRYPTO"); }
      const id = (card ? "ofx_card_" : "ofx_") + Array.from(digest.subarray(0, 16), byte => byte.toString(16).padStart(2, "0")).join("");
      transactions.push({id, date: row.date, description: row.description, amountMinor: row.amountMinor, type: row.type});
    }
    if (new Set(transactions.map(row => row.id)).size !== transactions.length) fail("FITID");
    return card ? {currency: "BRL", accountType: "CREDIT_CARD", transactions} : {currency: "BRL", transactions};
  }

  const api = {read, parse, SheetError};
  root.ClaraSheet = api;
  if (typeof module === "object" && module.exports) module.exports = api;
})(globalThis);
