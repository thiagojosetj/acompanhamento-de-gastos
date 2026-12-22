const test = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const vm = require("node:vm");
const path = require("node:path");
const source = fs.readFileSync(path.join(__dirname, "../../main/resources/static/app.js"), "utf8");
function panel() {
  const controls = new Map();
  const byId = id => {
    if (!controls.has(id)) controls.set(id, {value:"", hidden:false, textContent:"", handlers:{},
      addEventListener(name, fn) { this.handlers[name] = fn; }, replaceChildren() {}, focus() {}});
    return controls.get(id);
  };
  const start = source.indexOf("function clearSheet()");
  const end = source.indexOf("function renderOfxReview(", start);
  const handlers = source.slice(source.indexOf("const sheetErrors ="), source.indexOf('byId("ofx-clear").addEventListener'));
  const context = vm.createContext({byId, sessionVersion:1, ledgerOwnerToken:"synthetic", window:{confirm:() => true}});
  vm.runInContext("let sheetVersion=0, sheetTable=null, sheetReviewValues=null, ofxVersion=0;\n" + source.slice(start, end) + handlers, context);
  return {byId, context};
}
test("limpar a leitura invalida versões e remove mapeamento", () => {
  const {byId, context} = panel();
  vm.runInContext('sheetTable={headers:["data"]};', context);
  vm.runInContext("clearOfx()", context);
  assert.equal(vm.runInContext("sheetTable", context), null);
  assert.equal(vm.runInContext("sheetVersion", context), 1);
  assert.equal(byId("sheet-mapping").hidden, true);
});
test("alterar mapeamento invalida revisão sem apagar a tabela", () => {
  const {byId, context} = panel();
  vm.runInContext('sheetTable={headers:["data"]};', context);
  byId("sheet-bank").handlers.change();
  assert.equal(vm.runInContext("sheetVersion", context), 1);
  assert.equal(vm.runInContext("ofxVersion", context), 1);
  assert.ok(vm.runInContext("sheetTable", context));
  assert.match(byId("sheet-status").textContent, /alterado/);
});
test("mapeamento incompleto não abre revisão", async () => {
  const {byId, context} = panel();
  vm.runInContext('sheetTable={headers:["data"]};', context);
  await byId("sheet-review").handlers.click();
  assert.match(byId("sheet-status").textContent, /Escolha/);
  assert.equal(vm.runInContext("ofxVersion", context), 0);
});
