"use strict";
const test = require("node:test");
const assert = require("node:assert/strict");
const vm = require("node:vm");
const fs = require("node:fs");
const path = require("node:path");
const source = fs.readFileSync(path.join(__dirname, "../../main/resources/static/app.js"), "utf8");
const owner = "00000000-0000-4000-8000-000000000099";

function tab(channel, context, blocked = false, logoutResponse = () => ({ok:true, status:204}), overrides = {}) {
  const controls = new Map(), listeners = {}, writes = [], calls = [];
  function getElementById(id) {
    if (!controls.has(id)) controls.set(id, {
      value: "", hidden: false, listeners: {}, addEventListener(type, callback) { this.listeners[type] = callback; },
      button: {disabled: false}, replaceChildren() {}, querySelector() { return this.button; }, reset() {}, focus() {}, setAttribute() {}
    });
    return controls.get(id);
  }
  const window = {addEventListener(type, callback) { (listeners[type] ??= []).push(callback); }};
  const document = {getElementById, documentElement: {hidden: false}};
  const localStorage = {
    removeItem(key) { assert.equal(key, "clara-session-ended"); },
    getItem() { return null; },
    setItem(key, value) {
      if (blocked) throw Error();
      writes.push({key, newValue: value});
    }
  };
  const fetch = async (url, options) => {
    if (url === "/api/csrf") return {ok:true, json:async () => ({headerName:"X-CSRF", token:"test"})};
    if (url === "/logout") return logoutResponse();
    if (url === "/login") return overrides.signIn();
    if (url === "/api/transfers") return {status:412};
    if (url === "/api/ledger-operations/context") {
      calls.push(options);
      return context();
    }
    return new Promise(() => {});
  };
  const sandbox = vm.createContext({window, document, fetch, localStorage, AbortSignal, URLSearchParams, BroadcastChannel:channel,
    crypto: overrides.crypto || require("node:crypto").webcrypto});
  const api = vm.runInContext(source + `
    authenticated = true;
    ledgerOwnerToken = "${owner}";
    ({pending() { ledgerOwnerToken = null; }, expire: () => showLogin(), checkOwner: () => fetchLedger("/api/transfers", {}), owner: () => ledgerOwnerToken, version: () => sessionVersion, login: () => showLogin(false), again() { authenticated = true; ledgerOwnerToken = "${owner}"; }})`, sandbox);
  return {api, writes, calls, document, control: getElementById, logout:getElementById("logout").listeners.click,
    fire: (type, event = {persisted:true}) => Promise.all(listeners[type].map(callback => callback(event)))};
}

for (const channel of [undefined, class { constructor() { throw Error(); } }, class { postMessage() { throw Error(); } }]) {
  test("saída durante carga avisa outra aba sem dados nem eco", async () => {
    const first = tab(channel), other = tab();
    other.api.pending();
    first.api.pending();
    await first.logout();
    assert.equal(first.writes.length, 1);
    assert.match(first.writes[0].newValue, /^[a-f0-9-]{36}$/);
    await other.fire("storage", first.writes[0]);
    assert.equal(other.api.owner(), null);
    assert.equal(other.api.version(), 1);
    assert.equal(other.writes.length, 0);
  });
}

test("saída local com armazenamento bloqueado", async () => {
  const page = tab(undefined, null, true);
  await page.logout();
  assert.equal(page.api.owner(), null);
});

for (const result of [owner, "outro", null]) test("histórico protegido até confirmar contexto " + result, async () => {
  let finish;
  const page = tab(undefined, () => new Promise(resolve => { finish = resolve; }));
  await page.fire("pagehide");
  assert.equal(page.document.documentElement.hidden, true);
  const restore = page.fire("pageshow");
  assert.equal(page.calls[0].cache, "no-store");
  assert.equal(page.calls[0].headers["X-Ledger-Context"], owner);
  assert.equal(page.document.documentElement.hidden, true);
  finish({ok:!!result, json:async () => ({ownerToken:result})});
  await restore;
  assert.equal(page.api.owner(), result === owner ? owner : null);
  assert.equal(page.document.documentElement.hidden, false);
});

test("confirmação tardia não reabre painel após saída", async () => {
  let finish;
  const page = tab(undefined, () => new Promise(resolve => { finish = resolve; }));
  await page.fire("pagehide");
  const restore = page.fire("pageshow");
  await page.logout();
  finish({ok:true, json:async () => ({ownerToken:owner})});
  await restore;
  assert.equal(page.api.owner(), null);
  assert.equal(page.document.documentElement.hidden, false);
});

test("resposta de saída antiga não encerra outra sessão nem emite novo aviso", async () => {
  let finish;
  const page = tab(undefined, null, false, () => new Promise(resolve => { finish = resolve; }));
  const pending = page.logout();
  await new Promise(resolve => setImmediate(resolve));
  page.api.login();
  finish({ok:true, status:204});
  await pending;
  assert.equal(page.api.version(), 1);
  assert.equal(page.writes.length, 0);
});

test("canal ativo alcança receptora sem canal durante a carga", async () => {
  const first = tab(class { postMessage() {} }), other = tab();
  other.api.pending();
  await first.logout();
  assert.equal(first.writes.length, 1);
  await other.fire("storage", first.writes[0]);
  assert.equal(other.api.version(), 1);
  assert.equal(other.writes.length, 0);
});

for (const storageFirst of [false, true]) test("aviso duplicado após novo login não encerra a sessão, storage primeiro = " + storageFirst, async () => {
  const channels = [], messages = [];
  class Channel {
    constructor() { channels.push(this); }
    postMessage(data) { messages.push(data); }
  }
  const first = tab(Channel), other = tab(Channel);
  await first.logout();
  assert.equal(messages.length, 1);
  assert.match(messages[0], /^session-ended:[a-f0-9-]{36}$/);
  assert.equal(messages[0], "session-ended:" + first.writes[0].newValue);
  const deliveries = [() => channels[1].onmessage({data:messages[0]}), () => other.fire("storage", first.writes[0])];
  if (storageFirst) deliveries.reverse();
  await deliveries[0]();
  assert.equal(other.api.owner(), null);
  other.api.again();
  await deliveries[1]();
  assert.equal(other.api.owner(), owner);
  assert.equal(other.api.version(), 1);
  assert.equal(other.writes.length, 0);
});

test("a ausência de UUID aleatório não interrompe a limpeza local e uma aba anterior também recebe a saída", async () => {
  const messages = [];
  const page = tab(class { postMessage(data) { messages.push(data); } }, null, false, undefined, {crypto: {}});
  page.api.expire();
  assert.equal(page.api.owner(), null);
  assert.deepEqual(messages, ["session-ended"]);
  assert.deepEqual(page.writes, [{key: "clara-session-ended", newValue: "session-ended"}]);
});

test("trocar de titular fecha a aba antiga sem encerrar a sessão nova", async () => {
  const messages = [];
  const stale = tab(class { postMessage(data) { messages.push(data); } });
  await stale.api.checkOwner();
  assert.equal(stale.api.owner(), null);
  assert.match(stale.control("login-message").textContent, /sessão mudou/);
  assert.equal(stale.writes.length, 0);
  assert.deepEqual(messages, []);
});

test("uma aba anterior ainda pode avisar o encerramento sem eco", () => {
  let channel;
  const page = tab(class { constructor() { channel = this; } });
  channel.onmessage({data: "session-ended"});
  assert.equal(page.api.owner(), null);
  assert.equal(page.api.version(), 1);
  assert.equal(page.writes.length, 0);
});

test("o histórico interrompe login pendente e a falha tardia não altera a nova tentativa", async () => {
  const completions = [];
  const page = tab(undefined, null, false, undefined, {signIn: () => new Promise((resolve, reject) => completions.push({resolve, reject}))});
  page.api.login();
  const form = page.control("login-form");
  const login = () => form.listeners.submit({preventDefault() {}});
  const prior = login();
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(completions.length, 1);
  await page.fire("pagehide");
  assert.ok(page.document.documentElement.hidden);
  await page.fire("pageshow");
  assert.equal(page.document.documentElement.hidden, false);
  assert.equal(form.button.disabled, false);
  const next = login();
  await new Promise(resolve => setImmediate(resolve));
  completions[0].reject(Error("falha antiga"));
  await prior;
  assert.equal(form.button.disabled, true);
  assert.equal(page.control("login-message").textContent, "");
  completions[1].resolve({ok:false, status:401});
  await next;
  assert.equal(form.button.disabled, false);
  assert.equal(page.control("login-message").textContent, "Usuário ou senha inválidos.");
});

test("falha de rede ao restaurar descarta o painel sem emitir saída nas outras abas", async () => {
  const page = tab(undefined, () => { throw Error("offline"); });
  await page.fire("pagehide");
  await page.fire("pageshow");
  assert.equal(page.api.owner(), null);
  assert.equal(page.writes.length, 0);
  assert.equal(page.document.documentElement.hidden, false);
});
