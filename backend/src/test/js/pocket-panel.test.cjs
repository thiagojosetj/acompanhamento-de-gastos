"use strict";
const test = require("node:test");
const assert = require("node:assert/strict");
const vm = require("node:vm");
const {readFileSync} = require("node:fs");
const {join} = require("node:path");
const src = readFileSync(join(__dirname, "../../main/resources/static/pocket-panel.js"), "utf8");
const identical = {state: "REPEATED", matchesCurrent: true};
const edited = {state: "REPEATED", matchesCurrent: false};
const fresh = {state: "NEW"}, conflict = {state: "CONFLICT"};

async function panel({owner = true, valid = true, confirm = true, foreign = false, changed = false,
  incomplete = false, events = [], repairOk = true, sessionOk = true, waiting = false,
  version = "clara-bolso-v3", swap = false, rows = [fresh, identical, conflict], recheck = rows, pendingChange} = {}) {
  const nodes = {}, calls = [], origin = "https://example.invalid";
  const get = id => nodes[id] ||= {id};
  const registration = {scope: origin + "/", active: {
    scriptURL: origin + (foreign ? "/other.js" : "/clara-worker.js"), state: "activated",
    postMessage(data, ports) {
      if (data.type === "CLARA_CHECK_VERSION") {
        ports[0].peer.onmessage({data: {type:version, ok:true}});
        return;
      }
      events.push("repair");
      assert.equal(data.type, "CLARA_REPAIR_V1");
      ports[0].peer.onmessage({data: {type:"CLARA_REPAIRED_V1", ok:repairOk}});
      if (repairOk) incomplete = false;
    }
  }};
  if (waiting) registration.waiting = {scriptURL: registration.active.scriptURL, state:"installed"};
  const entries = ["one", "two", "three"].map(id => ({id, date: "2026-08-12", amountMinor: 100, kind: "INCOME", description: "Teste"}));
  const session = {
    belongsTo: () => owner, entries: () => { calls.push("entries"); return entries; },
    saveChecked: async (list, validate, recheck) => {
      events.push("locked");
      if (!await recheck()) return false;
      if (pendingChange === "session") current = false;
      if (pendingChange === "busy") busy = true;
      if (validate && validate() !== true) throw new Error("stale");
      calls.push(list.map(item => item.id).join(","));
      return true;
    }, close: () => calls.push("close")
  };
  class MessageChannel {
    constructor() { this.port1 = {close() {}}; this.port2 = {peer:this.port1}; }
  }
  const sandbox = {
    MessageChannel, setTimeout, clearTimeout, AbortSignal,
    TextEncoder, TextDecoder, URL, location: {origin}, isSecureContext: true, crypto: {subtle: {}},
    confirm: message => { calls.push("confirm"); events.push(message); return confirm; },
    navigator: {locks: {request: (_name, _options, action) => action()},
      serviceWorker: {getRegistration: async () => registration, register: async () => registration}},
    caches: {has: async () => true, open: async () => ({
      keys: async () => incomplete ? [1, 2, 3] : [1, 2, 3, 4],
      match: async path => ({status: 200, url: origin + path, headers: {get: () =>
        path.endsWith(".html") ? "text/html" : path.endsWith(".css") ? "text/css" : "text/javascript"},
        arrayBuffer: async () => new ArrayBuffer(10)})
    })},
    ClaraPocket: {exists: () => !swap, unlock: async () => session, backupLimit: 262400,
      restore: async () => { calls.push("restore"); return session; }},
    document: {getElementById: get}
  };
  vm.runInNewContext(src, sandbox);
  let current = true, busy = false, previews = 0;
  await sandbox.ClaraPocketPanel.start({
    loadStore: async () => { events.push("store"); },
    current: () => current, busy: () => busy, staged: () => "", stage: () => calls.push("stage"),
    fetchLedger: async (path, options) => {
      if (swap && get("pocket-file").files) get("pocket-file").files = [{size:1, arrayBuffer:async () => new ArrayBuffer(1)}];
      if (path === "/api/csrf") { events.push("verify"); if (!sessionOk) return {ok:false}; }
      if (path.endsWith("/preview")) {
        events.push("preview " + options.headers["X-Clara-Pocket"] + (options.signal instanceof AbortSignal ? " bounded" : ""));
        calls.push("preview");
        if (changed) current = false;
        const response = previews++ === 0 ? rows : recheck;
        return {ok: !!response, json: async () => response};
      }
      return {ok: true};
    },
    csrf: async () => ({}), matchesCsvPreview: () => valid
  });
  return async name => {
    get("pocket-key").value = "senha de exemplo";
    if (name === "restore") {
      get("pocket-restore-key").value = "senha de exemplo";
      get("pocket-file").files = [{size:1, arrayBuffer:async () => new ArrayBuffer(1)}];
    }
    await get("pocket-" + name).onclick();
    assert.equal(get("pocket-key").value, "");
    return calls;
  };
}

test("aguarda atualização e exige a versão ativa, mesmo com um cache novo completo", async () => {
  await assert.rejects(panel({waiting:true}));
  await assert.rejects(panel({version:"clara-bolso-v1"}));
  await assert.rejects(panel({version:"clara-bolso-v2"}));
});
test("não restaura arquivo trocado durante a confirmação de sessão", async () => {
  const run = await panel({swap:true});
  assert.deepEqual(await run("restore"), []);
});
test("não lê nem envia itens de outro diário", async () => {
  for (const action of ["import", "clean", "remove"]) {
    const run = await panel({owner: false});
    assert.deepEqual(await run(action), ["close"]);
  }
});
test("a segunda consulta ocorre com a trava, prazo e versão do painel", async () => {
  const events = [];
  const run = await panel({events});
  await run("clean");
  assert.deepEqual(events.filter(item => /^(locked|preview)/.test(item)),
    ["preview 3 bounded", "locked", "preview 3 bounded"]);
});

test("preserva itens novos e conflitantes mesmo após confirmação", async () => {
  const run = await panel();
  assert.deepEqual(await run("clean"), ["entries", "preview", "confirm", "preview", "one,three", "close"]);
});
test("só oferece a cópia ainda idêntica e conserva lançamentos editados e excluídos", async () => {
  const events = [];
  const run = await panel({rows: [edited, conflict, identical], events});
  assert.deepEqual(await run("clean"), ["entries", "preview", "confirm", "preview", "one,two", "close"]);
  assert.match(events.find(message => message.startsWith("Remover")), /1 item.*2 ficarão/);
});
test("cancelar a remoção de itens idênticos mantém todas as cópias", async () => {
  const run = await panel({confirm: false});
  assert.deepEqual(await run("clean"), ["entries", "preview", "confirm", "close"]);
});
test("não oferece remoção sem igualdade explícita com o diário atual", async () => {
  for (const row of [edited, fresh, conflict, {state: "REPEATED"}, {state: "REPEATED", matchesCurrent: "true"}]) {
    const run = await panel({rows: [row, fresh, conflict]});
    assert.deepEqual(await run("clean"), ["entries", "preview", "close"]);
  }
});
test("preserva o cofre se a releitura falhar ou mudar os itens enquanto se confirma", async () => {
  for (const recheck of [null, [fresh, edited, conflict], [fresh, conflict, conflict], [identical, fresh, conflict]]) {
    const run = await panel({recheck});
    assert.deepEqual(await run("clean"), ["entries", "preview", "confirm", "preview", "close"]);
  }
});
test("retorno inválido ou troca de sessão preservam todo o cofre", async () => {
  for (const options of [{valid: false}, {changed: true}]) {
    const run = await panel(options);
    assert.deepEqual(await run("clean"), ["entries", "preview", "close"]);
  }
});
test("uma troca de sessão ou nova operação após a segunda consulta cancela a limpeza pendente", async () => {
  for (const pendingChange of ["session", "busy"]) {
    const run = await panel({pendingChange});
    assert.deepEqual(await run("clean"), ["entries", "preview", "confirm", "preview", "close"]);
  }
});
test("não substitui um worker de outro aplicativo", async () => {
  await assert.rejects(panel({foreign: true}));
});

test("repara somente após verificar sessão e carrega cofre após conferir cache", async () => {
  const events = [];
  await panel({incomplete:true, events});
  assert.deepEqual(events, ["verify", "repair", "store"]);
  const denied = [];
  await assert.rejects(panel({incomplete:true, events:denied, sessionOk:false}));
  assert.deepEqual(denied, ["verify"]);
  const failed = [];
  await assert.rejects(panel({incomplete:true, events:failed, repairOk:false}));
  assert.deepEqual(failed, ["verify", "repair"]);
});
