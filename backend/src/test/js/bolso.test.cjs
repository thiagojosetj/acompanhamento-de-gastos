const test = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const vm = require("node:vm");
const path = require("node:path");
const source = fs.readFileSync(path.join(__dirname, "../../main/resources/static/bolso.js"), "utf8");
const pocket = require("../../main/resources/static/bolso.js");
const row = {id:"pocket_123e4567-e89b-42d3-a456-426614174000", date:"2024-02-29",
  description:"Café", amountMinor:123, kind:"EXPENSE"};

test("datas civis e centavos exatos", () => {
  for (const d of ["0001-01-01", "9998-12-31", "2024-02-29"]) assert.ok(pocket.validDate(d));
  for (const d of ["0000-01-01", "9999-01-01", "2025-02-29", "1900-02-29", "2026-04-31"]) assert.ok(!pocket.validDate(d));
  assert.equal(pocket.cents("999999999,99"), 99999999999);
  assert.equal(pocket.cents("0,01"), 1);
  assert.equal(pocket.cents("12.3"), 1230);
  for (const n of ["0", "-1", "1,001", "1.000,00", "1000000000", "1e3", " 1"]) assert.equal(pocket.cents(n), null);
  assert.equal(pocket.money(123456), "R$ 1.234,56");
});
test("valida descrição, tipo, unicidade e limite", () => {
  assert.ok(pocket.validRow(row));
  assert.ok(pocket.validDescription("Copo d'água 🥤"));
  for (const description of ["", " início", "fim ", "a,b", 'a"b', "a\nb", "a\u2028b", "a\u2029b", "a\ud800b", "x".repeat(121)])
    assert.ok(!pocket.validRow({...row, description}));
  assert.ok(!pocket.validRow({...row, kind:"OTHER"}));
  assert.ok(!pocket.validRow({...row, amountMinor:1.2}));
  assert.ok(!pocket.validRows([row, row]));
  assert.ok(!pocket.validRows(Array(101).fill(row)));
});
function browser(store) {
  const elements = new Map(), events = {};
  function element() {
    return {value:"", hidden:false, disabled:false, textContent:"", handlers:{},
      addEventListener(name, fn) { this.handlers[name] = fn; },
      replaceChildren(...children) { this.children = children; },
      append(...children) { (this.children ||= []).push(...children); },
      reset() {}, focus() {}};
  }
  const get = id => { if (!elements.has(id)) elements.set(id, element()); return elements.get(id); };
  const document = {hidden:false, getElementById:get, createElement:element,
    addEventListener(name, fn) { events[name] = fn; }};
  const window = {addEventListener(name, fn) { events[name] = fn; }, confirm:() => true};
  vm.runInNewContext(source, {document, window, ClaraPocket:store, setTimeout:() => 1, clearTimeout() {},
    crypto:{randomUUID:() => "123e4567-e89b-42d3-a456-426614174001"}});
  return {get, document, events};
}
test("desbloqueio atrasado é fechado após ocultação e limpa a senha", async () => {
  let resolve, closed = 0;
  const ui = browser({exists:() => true, unlock:() => new Promise(r => { resolve = r; })});
  ui.get("pocket-password").value = "senha sintetica";
  const pending = ui.get("pocket-login-form").handlers.submit({preventDefault() {}});
  assert.equal(ui.get("pocket-password").value, "");
  ui.document.hidden = true; ui.events.visibilitychange();
  resolve({entries:() => [row], close:() => closed++});
  await pending;
  assert.equal(closed, 1);
  assert.equal(ui.get("pocket-workspace").hidden, true);
});
test("bloqueio durante gravação impede renderização tardia", async () => {
  let finish, closed = 0, saved;
  const session = {entries:() => [row], close:() => closed++,
    save:rows => { saved = rows; return new Promise(r => { finish = r; }); }};
  const ui = browser({exists:() => true, unlock:async () => session});
  ui.get("pocket-password").value = "senha sintetica";
  await ui.get("pocket-login-form").handlers.submit({preventDefault() {}});
  ui.get("pocket-date").value = "2026-01-01";
  ui.get("pocket-description").value = "Outro";
  ui.get("pocket-amount").value = "1,00";
  ui.get("pocket-kind").value = "EXPENSE";
  ui.get("pocket-entry-form").handlers.submit({preventDefault() {}});
  assert.equal(saved.length, 2);
  for (const name of ["date", "description", "amount", "kind"]) assert.equal(ui.get("pocket-" + name).disabled, true);
  ui.get("pocket-lock").handlers.click();
  finish();
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(closed, 1);
  assert.equal(ui.get("pocket-workspace").hidden, true);
});
