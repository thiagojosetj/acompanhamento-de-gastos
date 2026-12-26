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
  byId("sheet-encoding").value = "utf-8";
  byId("sheet-skip-lines").value = "0";
  const start = source.indexOf("function readSheetOptions()");
  const end = source.indexOf("function renderOfxReview(", start);
  const handlers = source.slice(source.indexOf("const sheetErrors ="), source.indexOf('byId("ofx-clear").addEventListener'));
  const context = vm.createContext({byId, sessionVersion:1, ledgerOwnerToken:"synthetic",
    window:{confirm:() => assert.fail("Confirmação inesperada")}});
  vm.runInContext("let sheetVersion=0, sheetTable=null, sheetReviewValues=null, sheetReadOptions=null, ofxVersion=0;\n" + source.slice(start, end) + handlers, context);
  return {byId, context};
}
test("limpar a leitura invalida versões e remove mapeamento", () => {
  const {byId, context} = panel();
  byId("sheet-encoding").value = "windows-1252";
  byId("sheet-skip-lines").value = "2";
  byId("sheet-advanced").open = true;
  vm.runInContext('sheetTable={headers:["data"]}; sheetReadOptions=readSheetOptions();', context);
  vm.runInContext("clearOfx()", context);
  assert.equal(vm.runInContext("sheetTable", context), null);
  assert.equal(vm.runInContext("sheetVersion", context), 1);
  assert.equal(byId("sheet-mapping").hidden, true);
  assert.equal(vm.runInContext("sheetReadOptions", context), null);
  assert.equal(byId("sheet-encoding").value, "utf-8");
  assert.equal(byId("sheet-skip-lines").value, "0");
  assert.equal(byId("sheet-advanced").open, false);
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
  vm.runInContext('sheetTable={headers:["data"]}; sheetReadOptions=readSheetOptions();', context);
  await byId("sheet-review").handlers.click();
  assert.match(byId("sheet-status").textContent, /Escolha/);
  assert.equal(vm.runInContext("ofxVersion", context), 0);
});

test("alterar opções após ler, antes da revisão, descarta a tabela sem pedir confirmação", () => {
  const {byId, context} = panel();
  vm.runInContext('sheetTable={headers:["data"]}; sheetReadOptions=readSheetOptions();', context);
  byId("sheet-skip-lines").value = "2";
  byId("sheet-skip-lines").handlers.change();
  assert.equal(vm.runInContext("sheetTable", context), null);
  assert.equal(vm.runInContext("sheetReviewValues", context), null);
  assert.equal(vm.runInContext("sheetVersion", context), 1);
  assert.equal(vm.runInContext("ofxVersion", context), 1);
  assert.equal(byId("sheet-mapping").hidden, true);
  assert.equal(byId("ofx-actions").hidden, true);
  assert.equal(byId("sheet-skip-lines").value, "2");
  assert.match(byId("sheet-read-options").textContent, /2 linhas iniciais/);
  assert.match(byId("sheet-status").textContent, /Escolha o arquivo novamente/);
});

test("alterar a codificação durante a leitura invalida a operação pendente", () => {
  const {byId, context} = panel();
  vm.runInContext("sheetReadOptions=readSheetOptions();", context);
  byId("sheet-encoding").value = "windows-1252";
  byId("sheet-encoding").handlers.input();
  assert.equal(vm.runInContext("sheetReadOptions", context), null);
  assert.equal(vm.runInContext("sheetVersion", context), 1);
  assert.equal(byId("sheet-encoding").value, "windows-1252");
  assert.match(byId("sheet-read-options").textContent, /Windows-1252/);
});

test("opções divergentes bloqueiam revisão mesmo sem evento de alteração", async () => {
  const {byId, context} = panel();
  vm.runInContext('sheetTable={headers:["data"]}; sheetReadOptions=readSheetOptions();', context);
  byId("sheet-skip-lines").value = "1";
  await byId("sheet-review").handlers.click();
  assert.equal(vm.runInContext("sheetTable", context), null);
  assert.equal(vm.runInContext("sheetReadOptions", context), null);
  assert.match(byId("sheet-status").textContent, /Escolha o arquivo novamente/);
  assert.match(byId("sheet-read-options").textContent, /1 linha inicial será ignorada/);
});

test("preparar opções para arquivo novo não descarta revisão OFX existente", () => {
  const {byId, context} = panel();
  byId("sheet-skip-lines").value = "3";
  byId("sheet-skip-lines").handlers.change();
  assert.equal(vm.runInContext("sheetVersion", context), 0);
  assert.equal(vm.runInContext("ofxVersion", context), 0);
  assert.equal(byId("ofx-actions").hidden, false);
  assert.match(byId("sheet-read-options").textContent, /3 linhas iniciais/);
});

function reviewedSheet(encoding = "windows-1252", skip = "2") {
  const {byId, context} = panel();
  byId("sheet-encoding").value = encoding;
  byId("sheet-skip-lines").value = skip;
  byId("sheet-bank").value = "btg";
  byId("sheet-alias").value = "conta-teste";
  byId("sheet-status").textContent = "Revise os movimentos.";
  byId("ofx-kind-0").value = "EXPENSE";
  byId("csv-input").value = "Lote anterior";
  vm.runInContext(`
    sheetTable = {headers:["data"]};
    sheetReadOptions = readSheetOptions();
    sheetReviewValues = Object.fromEntries(sheetFields.map(field => [field, byId(field).value]));
    updateSheetOptionsNotice();
  `, context);
  return {byId, context};
}

const optionChanges = [
  ["sheet-encoding", "utf-8", "windows-1252"],
  ["sheet-encoding", "windows-1252", "utf-8"],
  ...Array.from({length:11}, (_, n) => ["sheet-skip-lines", String((n + 1) % 11), String(n)])
];

for (const accept of [false, true]) {
  test(`${accept ? "confirmar" : "recusar"} mudança de cada opção pede o descarte uma única vez`, () => {
    for (const [id, previous, next] of optionChanges) {
      const {byId, context} = id === "sheet-encoding" ? reviewedSheet(previous) : reviewedSheet("windows-1252", previous);
      const field = byId(id), notice = byId("sheet-read-options").textContent;
      let prompts = 0;
      context.window.confirm = question => {
        prompts++;
        assert.match(question, /descartar .*escolhas da revisão/);
        return accept;
      };
      field.handlers.change();
      assert.equal(prompts, 0);
      field.value = next;
      field.handlers.input();
      field.handlers.change();
      assert.equal(prompts, 1, id + " " + next);
      assert.equal(field.value, accept ? next : previous);
      assert.equal(byId("csv-input").value, "Lote anterior");
      assert.equal(byId("sheet-mapping").hidden, accept);
      assert.equal(byId("ofx-actions").hidden, accept);
      assert.equal(vm.runInContext("sheetVersion", context), Number(accept));
      assert.equal(vm.runInContext("ofxVersion", context), Number(accept));
      if (accept) {
        assert.ok(vm.runInContext("!sheetTable && !sheetReviewValues && !sheetReadOptions", context));
        assert.notEqual(byId("sheet-read-options").textContent, notice);
        assert.match(byId("sheet-status").textContent, /Escolha o arquivo novamente/);
      } else {
        assert.ok(vm.runInContext("sheetTable && sheetReviewValues && sameSheetOptions(sheetReadOptions)", context));
        assert.equal(byId("sheet-read-options").textContent, notice);
        assert.equal(byId("sheet-status").textContent, "Revise os movimentos.");
        assert.equal(byId("sheet-alias").value, "conta-teste");
        assert.equal(byId("ofx-kind-0").value, "EXPENSE");
      }
    }
  });
}

test("reabrir com opções divergentes também permite manter a revisão e restaurar os dois campos", async () => {
  const {byId, context} = reviewedSheet();
  const notice = byId("sheet-read-options").textContent;
  let prompts = 0;
  context.window.confirm = () => { prompts++; return false; };
  byId("sheet-encoding").value = "utf-8";
  byId("sheet-skip-lines").value = "0";
  await byId("sheet-review").handlers.click();
  assert.equal(prompts, 1);
  assert.equal(byId("sheet-encoding").value, "windows-1252");
  assert.equal(byId("sheet-skip-lines").value, "2");
  assert.equal(byId("sheet-read-options").textContent, notice);
  assert.equal(vm.runInContext("ofxVersion", context), 0);
  assert.equal(byId("ofx-actions").hidden, false);
});
