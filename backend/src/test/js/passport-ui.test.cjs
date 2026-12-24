const test = require("node:test");
const wait = () => new Promise(resolve => setImmediate(resolve));
const assert = require("node:assert/strict");
const {validMovement, reviewRows, create} = require("../../main/resources/static/passport-ui.js");
const row = {id:"ofx_" + "a".repeat(32), date:"2026-12-21", description:"Movimento fictício", amountMinor:"-123", type:"DEBIT"};
test("aceita somente movimentos representáveis sem inferir tipo", () => {
  assert.equal(validMovement(row, false), true);
  for (const change of [{date:"2026-02-30"}, {amountMinor:"123"}, {type:"UNKNOWN"}, {description:"a,b"}, {id:"externo"}])
    assert.equal(validMovement({...row,...change}, false), false);
  assert.equal(validMovement({...row,id:"ofx_card_" + "b".repeat(32)}, true), true);
});
test("recusa duplicatas e lotes maiores que a revisão", () => {
  assert.equal(reviewRows({card:false,movements:[row,row]}), null);
  assert.equal(reviewRows({card:false,movements:Array(201).fill(row)}), null);
  assert.deepEqual(reviewRows({card:false,movements:[row]}), [row]);
});
test("falha ao encerrar suspende novas consultas mesmo ao voltar para a aba e permite nova revogação", async t => {
  const nodes = new Map();
  const node = id => {
    if (!nodes.has(id)) nodes.set(id, {hidden:true, addEventListener(name, cb) { this[name] = cb; }, replaceChildren(){}});
    return nodes.get(id);
  };
  const previous = global.document, confirm = global.confirm;
  global.document = {hidden:true, addEventListener(name, cb) { this[name] = cb; }};
  global.confirm = () => true;
  t.after(() => { global.document = previous; global.confirm = confirm; });
  let reads = 0, revokes = 0, complete;
  const expiresAt = new Date(Date.now()+7200000).toISOString();
  const ui = create({byId:node, identity:() => ({owner:"owner", session:1, authenticated:true}),
    fetchLedger:async () => ({ok:true, json:async () => ({active:true,expiresAt})}),
    send:async url => {
      if (url.endsWith("/read")) { reads++; return new Promise(resolve => { complete=resolve; }); }
      if (++revokes === 1) throw new Error("offline");
      return {status:204};
    }, clearOfx(){}, ofxVersion:() => 0, hasReview:() => false, render(){}});
  t.after(() => ui.reset());
  ui.start();
  await wait();
  assert.equal(reads, 0);
  global.document.hidden = false;
  global.document.visibilitychange();
  await wait();
  assert.equal(reads, 1);
  await node("passport-revoke").click();
  complete({status:410});
  await wait();
  ui.start();
  global.document.visibilitychange();
  await node("passport-read").click();
  assert.equal(reads, 1);
  assert.equal(node("passport-read").disabled, true);
  assert.equal(node("passport-revoke").disabled, false);
  assert.match(node("passport-message").textContent, /suspensas/);
  await node("passport-revoke").click();
  assert.equal(revokes, 2);
  assert.match(node("passport-message").textContent, /encerrada/);
});
test("resposta após reset não reaparece nem consulta dados", async () => {
  const nodes = new Map();
  const node = id => {
    if (!nodes.has(id)) nodes.set(id, {hidden:true, textContent:"", addEventListener(){}, replaceChildren(){}});
    return nodes.get(id);
  };
  const previous = global.document;
  global.document = {hidden:false, addEventListener(){}};
  let resolve, reads = 0;
  try {
    const ui = create({byId:node, identity:() => ({owner:"owner", session:1, authenticated:true}),
      fetchLedger:() => new Promise(r => { resolve=r; }), send:() => { reads++; },
      clearOfx(){}, ofxVersion:() => 0, hasReview:() => false, render(){}});
    ui.start(); ui.reset();
    resolve({ok:true,json:async () => ({active:true,expiresAt:new Date(Date.now()+60000).toISOString()})});
    await new Promise(r => setImmediate(r));
    assert.equal(reads, 0);
    assert.equal(node("passport-panel").hidden, true);
  } finally { global.document = previous; }
});

const minute = 60_000;
function fixture(t, handler = {}) {
  const previousDocument = global.document, previousChannel = global.BroadcastChannel, previousConfirm = global.confirm;
  t.mock.timers.enable({apis:["Date", "setTimeout"], now:Date.parse("2026-12-21T12:00:00Z")});
  const subscribers = new Set(), messages = [];
  global.BroadcastChannel = class {
    constructor() { subscribers.add(this); }
    close() { subscribers.delete(this); }
    postMessage(data) {
      messages.push(data);
      for (const subscriber of subscribers) {
        if (subscriber !== this) subscriber.onmessage({data});
      }
    }
  };
  const visibility = [];
  global.document = {
    hidden: false,
    addEventListener(name, cb) { visibility.push(cb); },
    createDocumentFragment() { return {append(){}}; }
  };
  global.confirm = () => true;
  const expiresAt = new Date(Date.now() + 120 * minute).toISOString();
  const state = {ok:true, json:async () => ({active:true, expiresAt})};
  const report = {ok:true, json:async () => ({checkedAt:new Date().toISOString(), expiresAt, sources:[]})};
  const panels = [];
  function panel(fetchStatus = handler.fetchStatus, sendRead = handler.sendRead) {
    const nodes = new Map();
    const node = id => {
      if (!nodes.has(id)) nodes.set(id, {
        hidden:true, addEventListener(name, cb) { this[name] = cb; }, replaceChildren(){}, textContent:""
      });
      return nodes.get(id);
    };
    const calls = {status:0, read:0, revoke:0};
    const identity = {owner:"owner", session:1, authenticated:true};
    const ui = create({
      byId:node, identity:() => identity,
      fetchLedger:async () => { calls.status++; return fetchStatus ? fetchStatus(calls.status, state) : state; },
      send:async url => {
        if (url.endsWith("/read")) { calls.read++; return sendRead ? sendRead(calls.read, report) : report; }
        calls.revoke++;
        return {status:204};
      }, clearOfx(){}, ofxVersion:() => 0, hasReview:() => false, render(){}
    });
    panels.push(ui);
    return {ui, node, calls, identity};
  }
  t.after(() => {
    for (const ui of panels) ui.reset();
    global.document = previousDocument; global.BroadcastChannel = previousChannel; global.confirm = previousConfirm;
  });
  return {
    panel, messages, subscribers,
    async advance(ms) { t.mock.timers.tick(ms); await wait(); },
    async hide(hidden) { global.document.hidden = hidden; visibility.forEach(cb => cb()); await wait(); }
  };
}

const mobileStatus = state => ({ok:true, json:async () => ({...await state.json(), mobile:true})});

test("retomar o celular verifica a permissão sem repetir a leitura e descarta revogação em outro aparelho", async t => {
  const env = fixture(t, {fetchStatus(n, state) {
    if (n === 3) return {ok:true, json:async () => ({active:false})};
    return mobileStatus(state);
  }});
  const {ui, node, calls} = env.panel();
  ui.start(); await wait();
  await env.hide(true);
  assert.equal(node("passport-results").hidden, true);
  await env.hide(false);
  assert.equal(node("passport-results").hidden, false);
  assert.deepEqual(calls, {status:2, read:1, revoke:0});
  await env.hide(true); await env.hide(false);
  assert.match(node("passport-message").textContent, /encerrada/);
  await env.advance(61 * minute);
  assert.deepEqual(calls, {status:3, read:1, revoke:0});
});

test("sem rede mantém o painel protegido e uma nova autorização não reabre a leitura antiga", async t => {
  const env = fixture(t, {fetchStatus(n, state) {
    if (n === 2) throw Error("offline");
    if (n === 4) return {ok:true, json:async () => ({active:true, mobile:true,
      expiresAt:new Date(Date.now()+90*minute).toISOString()})};
    return mobileStatus(state);
  }});
  const {ui, node, calls} = env.panel();
  ui.start(); await wait();
  await env.hide(true); await env.hide(false);
  assert.equal(node("passport-results").hidden, true);
  assert.match(node("passport-message").textContent, /Verificar conexão/);
  assert.equal(await node("passport-status").click(), true);
  assert.equal(node("passport-results").hidden, false);
  await env.hide(true); await env.hide(false);
  assert.match(node("passport-message").textContent, /encerrada/);
  assert.equal(calls.read, 1);
});

test("retorno durante leitura ou verificação exige uma confirmação posterior à última pausa", async t => {
  let read, confirm;
  const env = fixture(t, {
    sendRead(n, report) { return new Promise(resolve => { read = () => resolve(report); }); },
    fetchStatus(n, state) {
      if (n === 2) return new Promise(resolve => { confirm = () => resolve(mobileStatus(state)); });
      return mobileStatus(state);
    }
  });
  const {ui, node, calls} = env.panel();
  ui.start(); await wait();
  await env.hide(true); await env.hide(false);
  read(); await wait();
  assert.equal(calls.status, 2);
  assert.equal(node("passport-results").hidden, true);
  await env.hide(true); await env.hide(false);
  confirm(); await wait();
  assert.equal(node("passport-results").hidden, false);
  assert.deepEqual(calls, {status:3, read:1, revoke:0});
});

test("a volta durante verificação não recupera dados depois de encerrar a conexão", async t => {
  let finish;
  const env = fixture(t, {fetchStatus(n, state) {
    if (n === 2) return new Promise(resolve => { finish = () => resolve(mobileStatus(state)); });
    return mobileStatus(state);
  }});
  const {ui, node, calls} = env.panel();
  ui.start(); await wait();
  await env.hide(true); await env.hide(false);
  await node("passport-revoke").click();
  finish(); await wait();
  assert.match(node("passport-message").textContent, /encerrada/);
  assert.deepEqual(calls, {status:2, read:1, revoke:1});
});

test("falha inicial recupera após um minuto e retorna ao intervalo de uma hora", async t => {
  const env = fixture(t, {fetchStatus(n, state) { if (n === 1) throw Error("offline"); return state; }});
  const {ui, node, calls} = env.panel();
  ui.start(); await wait();
  assert.deepEqual(calls, {status:1, read:0, revoke:0});
  assert.equal(node("passport-panel").hidden, true);
  await env.advance(minute - 1);
  assert.equal(calls.status, 1);
  await env.advance(1);
  assert.equal(calls.read, 1);
  await env.advance(60 * minute - 1);
  assert.equal(calls.status, 2);
  await env.advance(1);
  assert.equal(calls.read, 2);
});
test("sem autorização não consulta novamente e falha persistente não faz sondagem contínua", async t => {
  const env = fixture(t);
  const inactive = env.panel(() => ({ok:true, json:async () => ({active:false})}));
  inactive.ui.start(); await wait();
  const offline = env.panel(() => { throw Error("offline"); });
  offline.ui.start(); await wait();
  await env.advance(minute);
  await env.advance(60 * minute);
  await env.hide(true); await env.hide(false);
  inactive.ui.start(); await wait();
  assert.equal(inactive.calls.status, 1);
  assert.equal(inactive.calls.read, 0);
  assert.equal(offline.calls.status, 2);
  assert.equal(offline.calls.read, 0);
});
test("concluir status com aba oculta adia a leitura somente até voltar à aba", async t => {
  let complete;
  const env = fixture(t, {fetchStatus(n, state) {
    return n === 1 ? new Promise(resolve => { complete = () => resolve(state); }) : state;
  }});
  const {ui, calls} = env.panel();
  ui.start(); await wait();
  await env.hide(true);
  complete(); await wait();
  assert.equal(calls.read, 0);
  await env.hide(false);
  assert.equal(calls.read, 1);
});
test("409 tem uma tentativa automática após um minuto, sem repetição contínua", async t => {
  const env = fixture(t, {sendRead(n, report) { return n <= 2 ? {status:409} : report; }});
  const {ui, calls} = env.panel();
  ui.start(); await wait();
  await env.advance(minute - 1);
  assert.equal(calls.read, 1);
  await env.advance(1);
  assert.equal(calls.read, 2);
  await env.advance(60 * minute - 1);
  assert.equal(calls.read, 2);
  await env.advance(1);
  assert.equal(calls.read, 3);
});
test("logout invalida tentativas agendadas e o prazo local cancela consultas posteriores", async t => {
  const env = fixture(t);
  const offline = env.panel(() => { throw Error("offline"); });
  offline.ui.start(); await wait();
  offline.ui.reset(); offline.identity.authenticated = false;
  await env.advance(minute);
  await env.hide(true); await env.hide(false);
  assert.equal(offline.calls.status, 1);
  const active = env.panel();
  active.ui.start(); await wait();
  await env.advance(119 * minute);
  assert.match(active.node("passport-message").textContent, /encerrada/);
  active.ui.start(); await wait();
  assert.equal(active.calls.read, 1);
});
test("revogação confirmada cancela a leitura de outra aba e não atravessa a nova sessão", async t => {
  let complete;
  const env = fixture(t);
  const first = env.panel();
  const second = env.panel(undefined, (n, report) => new Promise(resolve => { complete = () => resolve(report); }));
  first.ui.start(); second.ui.start(); await wait();
  const oldChannel = [...env.subscribers][1];
  await first.node("passport-revoke").click();
  assert.deepEqual(env.messages, ["revoked"]);
  assert.match(second.node("passport-message").textContent, /encerrada/);
  complete(); await wait();
  assert.match(second.node("passport-message").textContent, /encerrada/);
  await env.advance(minute);
  assert.equal(second.calls.read, 1);
  second.ui.reset(); second.identity.session++;
  second.ui.start(); await wait();
  oldChannel.onmessage({data:"revoked"});
  assert.equal(second.calls.read, 2);
  complete(); await wait();
  assert.match(second.node("passport-message").textContent, /Consulta da Clara em/);
});
