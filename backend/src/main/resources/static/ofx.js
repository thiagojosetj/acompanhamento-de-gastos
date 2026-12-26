/* Local, deliberately restricted OFX reader. No network or storage access. */
(function (root) {
  "use strict";
  class OfxError extends Error {
    constructor(code) { super(code); this.name = "OfxError"; this.code = code; }
  }
  const fail = code => { throw new OfxError(code); };
  const children = {
    OFX: ["SIGNONMSGSRSV1", "BANKMSGSRSV1", "CREDITCARDMSGSRSV1"],
    SIGNONMSGSRSV1: ["SONRS"], SONRS: ["STATUS", "DTSERVER", "LANGUAGE", "FI", "INTU.BID"],
    STATUS: ["CODE", "SEVERITY", "MESSAGE"], FI: ["ORG", "FID"],
    BANKMSGSRSV1: ["STMTTRNRS"], STMTTRNRS: ["TRNUID", "STATUS", "STMTRS"],
    STMTRS: ["CURDEF", "BANKACCTFROM", "BANKTRANLIST", "LEDGERBAL", "AVAILBAL"],
    CREDITCARDMSGSRSV1: ["CCSTMTTRNRS"], CCSTMTTRNRS: ["TRNUID", "STATUS", "CCSTMTRS"],
    CCSTMTRS: ["CURDEF", "CCACCTFROM", "BANKTRANLIST", "LEDGERBAL", "AVAILBAL"],
    CCACCTFROM: ["ACCTID", "ACCTKEY"],
    BANKACCTFROM: ["BANKID", "BRANCHID", "ACCTID", "ACCTTYPE"],
    BANKTRANLIST: ["DTSTART", "DTEND", "STMTTRN"],
    STMTTRN: ["TRNTYPE", "DTPOSTED", "DTUSER", "TRNAMT", "FITID", "NAME", "MEMO", "CHECKNUM", "REFNUM"],
    LEDGERBAL: ["BALAMT", "DTASOF"], AVAILBAL: ["BALAMT", "DTASOF"]
  };
  const entity = {amp: "&", lt: "<", gt: ">", quot: '"', apos: "'"};
  function decodeText(text) {
    return text.replace(/&([^;\s<&]*);|&/g, (all, key) => {
      if (!key || !Object.hasOwn(entity, key)) fail("ENTITY");
      return entity[key];
    });
  }
  function parseTree(source, xml) {
    const root = {tag: "", nodes: [], text: ""}, stack = [root];
    const tokens = source.match(/<[^<>]*>|[^<>]+|[<>]/g) || [];
    for (const token of tokens) {
      if (!token.startsWith("<")) {
        const top = stack.at(-1);
        if (children[top.tag] || top === root) {
          if (token.trim()) fail("STRUCTURE");
        } else top.text += token;
        continue;
      }
      const match = /^<(\/?)([A-Z][A-Z0-9_.]*)>$/.exec(token);
      if (!match) fail("STRUCTURE");
      const [, closing, tag] = match;
      let top = stack.at(-1);
      // OFX 1.x permits omitted end tags on scalar elements only.
      if (!xml && top !== root && !children[top.tag] && !(closing && tag === top.tag)) {
        stack.pop(); top = stack.at(-1);
      }
      if (closing) {
        if (stack.length === 1 || top.tag !== tag) fail("STRUCTURE");
        stack.pop();
      } else {
        if (stack.length > 12 || (top === root ? tag !== "OFX" : !children[top.tag]?.includes(tag))) fail("STRUCTURE");
        if (tag !== "STMTTRN" && top.nodes.some(node => node.tag === tag)) fail("DUPLICATE_FIELD");
        const node = {tag, nodes: [], text: ""}; top.nodes.push(node); stack.push(node);
      }
    }
    if (!xml && stack.length > 1 && !children[stack.at(-1).tag]) stack.pop();
    if (stack.length !== 1 || root.nodes.length !== 1) fail("STRUCTURE");
    return root.nodes[0];
  }
  function one(node, tag, required = true) {
    const found = node?.nodes.filter(item => item.tag === tag) || [];
    if (found.length !== 1) {
      if (!required && !found.length) return null;
      fail("MISSING_FIELD");
    }
    return found[0];
  }
  function scalar(node, tag, required = true) {
    const field = one(node, tag, required);
    if (!field) return "";
    const value = decodeText(field.text.trim());
    if (!value || /[\x00-\x1f\x7f]/.test(value)) fail("EMPTY_FIELD");
    return value;
  }
  function status(node) {
    const st = one(node, "STATUS");
    if (scalar(st, "CODE") !== "0" || scalar(st, "SEVERITY") !== "INFO") fail("STATUS");
  }
  function cardIssuer(signon) {
    if (!signon) return null;
    const response = one(signon, "SONRS"), fi = one(response, "FI", false);
    const org = scalar(fi, "ORG", false).normalize("NFC").replace(/\s+/gu, " ").toUpperCase();
    const fid = scalar(fi, "FID", false), bid = scalar(response, "INTU.BID", false);
    // A vendor code only disambiguates institutions when the OFX FID is absent.
    if (fid) return ["FI", org, fid];
    if (bid) return ["INTU.BID", org, bid];
    return org ? ["ORG", org] : null;
  }
  function ambiguousCard(number) {
    const compact = number.replace(/[_.-]/g, "");
    return compact.length <= 4 || /^\d{1,11}$/.test(compact) || /x{2,}/i.test(compact);
  }
  function civilDate(raw) {
    const m = /^(\d{4})(\d{2})(\d{2})(?:(\d{2})(\d{2})(\d{2})(?:\.\d{1,3})?(?:\[([+-]?\d{1,2}(?:\.\d{1,2})?)(?::[A-Za-z0-9+-]{1,12})?\])?)?$/.exec(raw);
    if (!m) fail("DATE");
    const [, y, mo, d, h, mi, s, offset] = m, year = Number(y), month = Number(mo), day = Number(d);
    const leap = year % 4 === 0 && (year % 100 !== 0 || year % 400 === 0);
    const days = [31, leap ? 29 : 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31];
    if (year < 1 || year > 9998 || month < 1 || month > 12 || day < 1 || day > days[month - 1]
        || (h !== undefined && (+h > 23 || +mi > 59 || +s > 59))
        || (offset !== undefined && Math.abs(Number(offset)) > 14)) fail("DATE");
    return `${y}-${mo}-${d}`;
  }
  function amount(raw, type) {
    const m = /^([+-]?)(\d{1,9})(?:\.(\d{1,2}))?$/.exec(raw);
    if (!m) fail("AMOUNT");
    const cents = BigInt(m[2]) * 100n + BigInt((m[3] || "").padEnd(2, "0"));
    if (!cents || cents > 99999999999n || (type === "DEBIT" ? m[1] !== "-" : m[1] === "-")) fail("AMOUNT");
    return (type === "DEBIT" ? "-" : "") + cents.toString();
  }
  function addDeclaration(fields, name, value) {
    if (fields.has(name)) fail("HEADER");
    fields.set(name, value);
  }
  function sgmlDeclarations(header) {
    const fields = new Map();
    for (const line of header.split(/\r\n|\n|\r/)) {
      if (!line.trim()) continue;
      const match = /^([A-Z][A-Z0-9]*):(.*)$/.exec(line.trim());
      if (!match) fail("HEADER");
      addDeclaration(fields, match[1], match[2].trim());
    }
    if (fields.get("OFXHEADER") !== "100" || fields.get("DATA") !== "OFXSGML" || !/^1\d\d$/.test(fields.get("VERSION") || "")) fail("HEADER");
    return fields;
  }
  function xmlDeclarations(header) {
    const fields = new Map();
    let remaining = header;
    while (remaining.trim()) {
      const match = /^\s*([A-Z][A-Z0-9]*)\s*=\s*(["'])([^"']*)\2/.exec(remaining);
      if (!match) fail("HEADER");
      addDeclaration(fields, match[1], match[3]);
      remaining = remaining.slice(match[0].length);
      if (remaining && !/^\s/.test(remaining)) fail("HEADER");
    }
    if (fields.get("OFXHEADER") !== "200" || !/^2\d\d$/.test(fields.get("VERSION") || "")) fail("HEADER");
  }
  function decode(bytes, encoding) {
    if (!(bytes instanceof ArrayBuffer) && !(bytes instanceof Uint8Array)) fail("INPUT");
    const data = bytes instanceof Uint8Array ? bytes : new Uint8Array(bytes);
    if (!data.length || data.length > 65536) fail("SIZE");
    if (encoding !== undefined && !["utf-8", "windows-1252"].includes(encoding)) fail("ENCODING");
    // Header declarations are ASCII. Latin decoding here only inspects declarations.
    const bom = data[0] === 0xef && data[1] === 0xbb && data[2] === 0xbf;
    const prefix = new TextDecoder("windows-1252").decode(data.subarray(bom ? 3 : 0, Math.min(data.length, 1024)));
    const xml = /^\uFEFF?\s*<\?xml\b/i.test(prefix);
    let declared;
    if (xml) {
      const m = /^\uFEFF?\s*<\?xml\s+version=(["'])1\.0\1(?:\s+encoding=(["'])([^"']+)\2)?\s*\?>/.exec(prefix);
      if (!m) fail("ENCODING");
      declared = m[3]?.toLowerCase();
    } else {
      const header = prefix.slice(0, prefix.indexOf("<") < 0 ? 0 : prefix.indexOf("<"));
      const fields = sgmlDeclarations(header);
      const enc = fields.get("ENCODING")?.toUpperCase();
      const charset = fields.get("CHARSET")?.toUpperCase();
      if (enc === "UTF-8" && (charset === "NONE" || !charset)) declared = "utf-8";
      else if (enc === "USASCII" && charset === "1252") declared = "windows-1252";
      else fail("ENCODING");
    }
    if (declared && !["utf-8", "windows-1252"].includes(declared)) fail("ENCODING");
    if (encoding && declared && encoding !== declared) fail("ENCODING");
    if (bom && (encoding || declared || "utf-8") !== "utf-8") fail("ENCODING");
    let text;
    try { text = new TextDecoder(encoding || declared || "utf-8", {fatal: true}).decode(data); }
    catch { fail("ENCODING"); }
    if (/[\x00-\x08\x0b\x0c\x0e-\x1f\x7f]/.test(text)) fail("STRUCTURE");
    if (xml) {
      text = text.replace(/^\s*<\?xml\s+version=["']1\.0["'](?:\s+encoding=["'][^"']+["'])?\s*\?>/i, "");
      const header = /^\s*<\?OFX\s+([^<>?]*)\?>/.exec(text);
      if (header) {
        xmlDeclarations(header[1]);
        text = text.slice(header[0].length);
      }
    } else text = text.slice(text.indexOf("<"));
    if (/<!|<\?/.test(text)) fail("ENTITY");
    return {text, xml};
  }
  async function parse(bytes, options = {}) {
    const {text, xml} = decode(bytes, options.encoding);
    const ofx = parseTree(text, xml);
    function validateFields(node) {
      if (children[node.tag]) {
        if (!node.nodes.length) fail("EMPTY_FIELD");
        node.nodes.forEach(validateFields);
      } else {
        const value = decodeText(node.text.trim());
        if (!value || /[\x00-\x1f\x7f]/.test(value)) fail("EMPTY_FIELD");
      }
    }
    validateFields(ofx);
    const signon = one(ofx, "SIGNONMSGSRSV1", false);
    if (signon) status(one(signon, "SONRS"));
    const bankMessage = one(ofx, "BANKMSGSRSV1", false);
    const cardMessage = one(ofx, "CREDITCARDMSGSRSV1", false);
    if (Boolean(bankMessage) === Boolean(cardMessage)) fail("ACCOUNT");
    const card = Boolean(cardMessage);
    const response = one(cardMessage || bankMessage, card ? "CCSTMTTRNRS" : "STMTTRNRS");
    scalar(response, "TRNUID");
    status(response);
    const statement = one(response, card ? "CCSTMTRS" : "STMTRS");
    if (scalar(statement, "CURDEF") !== "BRL") fail("CURRENCY");
    const account = one(statement, card ? "CCACCTFROM" : "BANKACCTFROM");
    if (!card && scalar(account, "ACCTTYPE") !== "CHECKING") fail("ACCOUNT");
    const bank = card ? "" : scalar(account, "BANKID");
    const branch = card ? "" : scalar(account, "BRANCHID", false);
    const key = card ? scalar(account, "ACCTKEY", false) : "";
    const number = scalar(account, "ACCTID");
    const issuer = card ? cardIssuer(signon) : null;
    const validIdentifier = value => /^[A-Za-z0-9._-]{1,80}$/.test(value);
    if ((!card && !validIdentifier(bank)) || !validIdentifier(number)
        || (branch && !validIdentifier(branch)) || (key && !validIdentifier(key))) fail("ACCOUNT");
    if (card && !issuer && !key && ambiguousCard(number)) fail("CARD_ISSUER");
    const list = one(statement, "BANKTRANLIST");
    const start = civilDate(scalar(list, "DTSTART")), end = civilDate(scalar(list, "DTEND"));
    if (start > end) fail("DATE");
    const rows = list.nodes.filter(node => node.tag === "STMTTRN");
    if (!rows.length || rows.length > 200) fail("COUNT");
    const seen = new Set(), parsed = [];
    for (const row of rows) {
      const fit = scalar(row, "FITID"), type = scalar(row, "TRNTYPE");
      if (fit.length > 255 || seen.has(fit)) fail("FITID");
      seen.add(fit);
      if (!["DEBIT", "CREDIT", ...(card ? ["PAYMENT"] : [])].includes(type)) fail("TYPE");
      const date = civilDate(scalar(row, "DTPOSTED"));
      if (date < start || date > end) fail("DATE");
      const description = scalar(row, "NAME", false) || scalar(row, "MEMO", false);
      if (!description || description.length > 120 || /[,"\x00-\x1f\x7f]/.test(description)) fail("DESCRIPTION");
      if (card && [number, key, fit].some(identifier => identifier && description.includes(identifier))) fail("DESCRIPTION");
      const amountMinor = amount(scalar(row, "TRNAMT"), type);
      parsed.push({fit, date, description, amountMinor, type});
    }
    const crypto = root.crypto || (typeof require === "function" ? require("node:crypto").webcrypto : null);
    if (!crypto?.subtle) fail("CRYPTO");
    const encoder = new TextEncoder();
    async function fingerprint(identity) {
      const material = encoder.encode(JSON.stringify(identity));
      const digest = new Uint8Array(await crypto.subtle.digest("SHA-256", material));
      return Array.from(digest.subarray(0, 16), b => b.toString(16).padStart(2, "0")).join("");
    }
    const transactions = [];
    for (const row of parsed) {
      const identity = card ? ["clara-ofx-card-v1", number, key, row.fit] : ["clara-ofx-v1", bank, branch, number, row.fit];
      // Keep the precise pre-issuer key so the ledger can catch ambiguous historical matches.
      const legacy = (card ? "ofx_card_" : "ofx_") + await fingerprint(identity);
      const id = issuer ? legacy + "_" + await fingerprint(["clara-ofx-card-v2", issuer, number, key, row.fit]) : legacy;
      transactions.push({id, date: row.date, description: row.description, amountMinor: row.amountMinor, type: row.type});
    }
    if (new Set(transactions.map(row => row.id)).size !== transactions.length) fail("FITID");
    return card ? {currency: "BRL", accountType: "CREDIT_CARD", transactions} : {currency: "BRL", transactions};
  }
  const api = {parse, OfxError};
  root.ClaraOfx = api;
  if (typeof module === "object" && module.exports) module.exports = api;
})(globalThis);
