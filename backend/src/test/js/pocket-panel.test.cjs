"use strict";
const test = require("node:test");
const assert = require("node:assert/strict");
const vm = require("node:vm");
const {readFileSync} = require("node:fs");
const {join} = require("node:path");
const src = readFileSync(join(__dirname, "../../main/resources/static/pocket-panel.js"), "utf8");

async function panel({owner = true, valid = true, confirm = true, foreign = false, changed = false} = {}) {
  const nodes = {}, calls = [], origin = "https://example.invalid";
  const get = id => nodes[id] ||= {id};
  const registration = {scope: origin + "/", active: {
    scriptURL: origin + (foreign ? "/other.js" : "/clara-worker.js"), state: "activated"
  }};
  const entries = ["one", "two", "three"].map(id => ({id, date: "2026-08-12", amountMinor: 100, kind: "INCOME", description: "Teste"}));
  const session = {
    belongsTo: () => owner, entries: () => { calls.push("entries"); return entries; },
    save: async list => calls.push(list.map(item => item.id).join(",")), close: () => calls.push("close")
  };
  const sandbox = {
    TextEncoder, URL, location: {origin}, isSecureContext: true, crypto: {subtle: {}}, confirm: () => confirm,
    navigator: {locks: {}, serviceWorker: {getRegistration: async () => registration, register: async () => registration}},
    caches: {has: async () => true, open: async () => ({
      match: async path => ({status: 200, url: origin + path, arrayBuffer: async () => new ArrayBuffer(10)})
    })},
    ClaraPocket: {exists: () => true, unlock: async () => session},
    document: {getElementById: get}
  };
  vm.runInNewContext(src, sandbox);
  let current = true;
  await sandbox.ClaraPocketPanel.start({
    current: () => current, busy: () => false, staged: () => "", stage: () => calls.push("stage"),
    fetchLedger: async path => {
      if (path.endsWith("/preview")) {
        calls.push("preview");
        if (changed) current = false;
        return {ok: true, json: async () => ["NEW", "REPEATED", "CONFLICT"].map(state => ({state}))};
      }
      return {ok: true};
    },
    csrf: async () => ({}), matchesCsvPreview: () => valid
  });
  return async name => {
    get("pocket-key").value = "senha de exemplo";
    await get("pocket-" + name).onclick();
    assert.equal(get("pocket-key").value, "");
    return calls;
  };
}

test("não lê nem envia itens de outro diário", async () => {
  for (const action of ["import", "clean", "remove"]) {
    const run = await panel({owner: false});
    assert.deepEqual(await run(action), ["close"]);
  }
});
test("preserva itens novos e conflitantes mesmo após confirmação", async () => {
  const run = await panel();
  assert.deepEqual(await run("clean"), ["entries", "preview", "one,three", "close"]);
});
test("cancelamento, retorno inválido ou troca de sessão preservam todo o cofre", async () => {
  for (const options of [{confirm: false}, {valid: false}, {changed: true}]) {
    const run = await panel(options);
    assert.deepEqual(await run("clean"), ["entries", "preview", "close"]);
  }
});
test("não substitui um worker de outro aplicativo", async () => {
  await assert.rejects(panel({foreign: true}));
});
