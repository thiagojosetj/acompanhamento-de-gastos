"use strict";
const test = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const vm = require("node:vm");

const elements = new Map();
const document = {
  getElementById(id) {
    if (!elements.has(id)) elements.set(id, {value: "", hidden: false, addEventListener() {}, replaceChildren() {}});
    return elements.get(id);
  }
};
const source = fs.readFileSync(path.join(__dirname, "../../main/resources/static/app.js"), "utf8");
const context = vm.createContext({document, fetch: () => new Promise(() => {}), console, URLSearchParams});
const {parseCents, formatCents} = vm.runInContext(source + "\n;({parseCents, formatCents})", context);

test("converts decimal input exactly to integer cents", () => {
  assert.equal(parseCents("25,90"), 2590);
  assert.equal(parseCents("0.01"), 1);
  assert.equal(parseCents("100"), 10000);
  assert.equal(parseCents("999999999,99"), 99999999999);
});

test("rejects zero, ambiguous formatting and amounts above server limit", () => {
  for (const value of ["0", "-1", "1,234", "1.234,56", "1e3", "1000000000,00", ""]) {
    assert.throws(() => parseCents(value));
  }
});

test("formats large integer cents in Brazilian notation and rejects unsafe values", () => {
  assert.equal(formatCents(123456789), "R$ 1.234.567,89");
  assert.equal(formatCents(1), "R$ 0,01");
  assert.throws(() => formatCents(Number.MAX_SAFE_INTEGER + 1));
  assert.throws(() => formatCents(-1));
});
