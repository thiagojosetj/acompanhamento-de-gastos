const test = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const vm = require("node:vm");
const path = require("node:path");
const review = require("../../main/resources/static/ofx-review.js");
const source = fs.readFileSync(path.join(__dirname, "../../main/resources/static/app.js"), "utf8");

function panel() {
  const controls = new Map();
  let document;
  class Element {
    constructor() {
      this.children = []; this.handlers = {}; this.attrs = new Map();
      this.value = ""; this.textContent = ""; this.checked = this.disabled = this.hidden = false;
    }
    set id(value) { controls.set(value, this); }
    append(...nodes) { this.children.push(...nodes); }
    replaceChildren(...nodes) { this.children = nodes; }
    add(option) { this.append(option); }
    addEventListener(name, handler) { this.handlers[name] = handler; }
    setAttribute(name, value) { this.attrs.set(name, value); }
    removeAttribute(name) { this.attrs.delete(name); }
    focus() { document.activeElement = this; }
    scrollIntoView() {}
    dispatchEvent() {}
  }
  const byId = id => {
    if (!controls.has(id)) controls.set(id, new Element());
    return controls.get(id);
  };
  document = {createElement: () => new Element(), createTextNode: text => text};
  const context = vm.createContext({byId, document, ClaraOfxReview:review, clearSheet(){},
    ledgerHasPendingOperation:() => false, csvFileReading:false, csvPreviewVersion:0, window:{confirm:() => true},
    Option:class {}, Event:class {}});
  vm.runInContext('let ofxVersion = 0, sheetReviewValues = null;\n' + source.slice(
    source.indexOf("function clearOfx("), source.indexOf("const sheetErrors =")), context);
  const rows = Array.from({length:3}, (_, i) => ({id:"ofx_" + String(i).repeat(32),
    date:"2026-12-21", description:"Movimento fictício " + i, amountMinor:"-123", type:"DEBIT"}));
  function render(label, validate) {
    const version = vm.runInContext("ofxVersion", context);
    context.renderOfxReview(rows, false, () => vm.runInContext("ofxVersion", context) === version,
      byId("ofx-message"), byId("ofx-prepare"), label, validate);
  }
  function choose(index, value) {
    const field = byId("ofx-kind-" + index);
    field.focus(); field.value = value; field.handlers.change();
  }
  function filter(checked) {
    byId("ofx-pending-only").checked = checked;
    byId("ofx-pending-only").onchange();
  }
  return {byId, document, context, render, choose, filter, clear:() => context.clearOfx()};
}

test("filtro conserva a ordem e escolhas originais e permite conferir novamente", async () => {
  const {byId, document, render, choose, filter} = panel();
  render("BTG Pactual · Conta");
  const rows = byId("ofx-rows").children;
  assert.equal(byId("ofx-source").textContent, "BTG Pactual · Conta");
  assert.equal(byId("ofx-source").hidden, false);
  choose(1, "SKIP");
  filter(true);
  assert.deepEqual(rows.map(row => row.hidden), [false,true,false]);
  byId("ofx-next").onclick();
  assert.equal(document.activeElement, byId("ofx-kind-0"));
  choose(0, "EXPENSE");
  assert.equal(document.activeElement, byId("ofx-kind-2"));
  assert.equal(byId("ofx-prepare").disabled, true);
  choose(2, "OWN_TRANSFER");
  assert.equal(byId("ofx-empty").hidden, false);
  assert.equal(document.activeElement, byId("ofx-prepare"));
  assert.equal(byId("ofx-prepare").disabled, false);
  filter(false);
  assert.equal(byId("ofx-rows").children, rows);
  assert.deepEqual(rows.map(row => row.hidden), [false,false,false]);
  assert.equal(byId("ofx-kind-1").value, "SKIP");
  await byId("ofx-prepare").onclick();
  const csv = byId("csv-input").value.split("\n");
  assert.equal(csv.length, 3);
  assert.match(csv[1], /Movimento fictício 0.*EXPENSE$/);
  assert.match(csv[2], /Movimento fictício 2.*OWN_TRANSFER$/);
  assert.equal(document.activeElement, byId("csv-heading"));
});

test("limpar remove filtro, bloqueio e identificação e reabrir OFX não inventa origem", () => {
  const {byId, render, choose, filter, clear} = panel();
  render("Rico · Conta");
  choose(0, "SKIP"); filter(true);
  byId("ofx-actions").setAttribute("data-passport-locked", "");
  clear();
  assert.equal(byId("ofx-actions").hidden, true);
  assert.equal(byId("ofx-actions").attrs.has("data-passport-locked"), false);
  assert.equal(byId("ofx-pending-only").onchange, null);
  assert.equal(byId("ofx-source").textContent, "");
  render();
  assert.equal(byId("ofx-source").hidden, true);
  assert.equal(byId("ofx-pending-only").checked, false);
  assert.equal(byId("ofx-prepare").disabled, true);
});

test("preparação aguarda confirmação, evita chamada concorrente e recusa revisão invalidada", async () => {
  const {byId, render, choose, clear} = panel();
  const csv = byId("csv-input");
  csv.value = "CSV anterior";
  let reply, calls = 0;
  render("XP · Conta", () => { calls++; return new Promise(resolve => { reply = resolve; }); });
  choose(0, "EXPENSE"); choose(1, "SKIP"); choose(2, "SKIP");
  const prepare = byId("ofx-prepare").onclick;
  const first = prepare();
  await prepare();
  assert.equal(calls, 1);
  assert.equal(csv.value, "CSV anterior");
  reply(false); await first;
  assert.equal(csv.value, "CSV anterior");
  const second = prepare();
  choose(0, "");
  reply(true); await second;
  assert.equal(csv.value, "CSV anterior");
  choose(0, "EXPENSE");
  const third = prepare();
  clear(); reply(true); await third;
  assert.equal(csv.value, "CSV anterior");
});

test("confirmação positiva prepara somente os movimentos escolhidos; erros preservam a revisão", async () => {
  const {byId, render, choose, filter, document} = panel();
  let confirmed = false;
  render("XP · Conta", async () => {
    if (!confirmed) throw new Error("Conexão indisponível");
    return true;
  });
  filter(true);
  choose(0, "EXPENSE"); choose(1, "SKIP"); choose(2, "SKIP");
  await byId("ofx-prepare").onclick();
  assert.match(byId("ofx-message").textContent, /revisão foi mantida/);
  assert.equal(byId("ofx-actions").hidden, false);
  assert.equal(byId("csv-input").value, "");
  assert.equal(document.activeElement, byId("ofx-prepare"));
  confirmed = true;
  await byId("ofx-prepare").onclick();
  assert.match(byId("csv-input").value, /Movimento fictício 0.*EXPENSE$/);
  assert.equal(byId("csv-input").value.split("\n").length, 2);
});

test("substituição cancelada dispensa consulta e a autorização é conferida depois do diálogo", async () => {
  const {byId, context, render, choose} = panel();
  const csv = byId("csv-input"), calls = [];
  csv.value = "Rascunho";
  let active = true;
  render("Rico · Conta", async () => { calls.push("acesso"); return active; });
  choose(0, "EXPENSE"); choose(1, "SKIP"); choose(2, "SKIP");
  const prepare = byId("ofx-prepare").onclick;
  context.window.confirm = () => { calls.push("cancelar"); return false; };
  await prepare();
  assert.deepEqual(calls, ["cancelar"]);
  context.window.confirm = () => { calls.push("revogar"); active = false; return true; };
  await prepare();
  assert.deepEqual(calls, ["cancelar", "revogar", "acesso"]);
  assert.equal(csv.value, "Rascunho");
  context.window.confirm = () => { calls.push("aceitar"); active = true; return true; };
  await prepare();
  assert.deepEqual(calls.slice(-2), ["aceitar", "acesso"]);
  assert.match(csv.value, /Movimento fictício 0.*EXPENSE$/);
});

test("mudanças durante a verificação preservam o CSV e as escolhas atuais", async () => {
  const {byId, context, render, choose} = panel();
  const csv = byId("csv-input");
  let finish;
  render("Rico · Conta", () => new Promise(resolve => { finish = () => resolve(true); }));
  choose(0, "EXPENSE"); choose(1, "SKIP"); choose(2, "SKIP");
  const prepare = byId("ofx-prepare").onclick;
  for (const change of [
    () => { csv.value = "Edição posterior"; },
    () => { context.csvPreviewVersion++; },
    () => { choose(0, "OWN_TRANSFER"); },
    () => { context.csvFileReading = true; },
    () => { context.ledgerHasPendingOperation = () => true; }
  ]) {
    const pending = prepare();
    change();
    const expected = csv.value;
    finish(); await pending;
    assert.equal(csv.value, expected);
    assert.equal(byId("ofx-actions").hidden, false);
    context.csvFileReading = false;
  }
  assert.equal(byId("ofx-kind-0").value, "OWN_TRANSFER");
  context.ledgerHasPendingOperation = () => false;
  const retry = prepare();
  finish(); await retry;
  assert.match(csv.value, /Movimento fictício 0.*OWN_TRANSFER$/);
});
