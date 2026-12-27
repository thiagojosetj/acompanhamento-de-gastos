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
    fetchLedger:async () => ({ok:true, json:async () => ({active:true,mobile:false,sources:["rico"],expiresAt})}),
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
  assertAgendaCleared(node);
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
  assertAgendaCleared(node);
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
    resolve({ok:true,json:async () => ({active:true,mobile:false,sources:["rico"],expiresAt:new Date(Date.now()+60000).toISOString()})});
    await new Promise(r => setImmediate(r));
    assert.equal(reads, 0);
    assert.equal(node("passport-panel").hidden, true);
  } finally { global.document = previous; }
});

const minute = 60_000;
function available(bank) {
  return {bank, state:"OK", from:"2026-11-22", to:"2026-12-21", updatedAt:new Date().toISOString(), accounts:[]};
}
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
  const visibility = [], buttons = [];
  global.document = {
    hidden: false,
    addEventListener(name, cb) { visibility.push(cb); },
    createElement(tag) {
      const element = {isConnected:true, append(){}, setAttribute(){}};
      if (tag === "button") buttons.push(element);
      return element;
    },
    createDocumentFragment() { return {append(){}}; }
  };
  global.confirm = () => true;
  const expiresAt = new Date(Date.now() + 120 * minute).toISOString();
  const state = {ok:true, json:async () => ({active:true, mobile:false, expiresAt, sources:handler.banks ?? ["rico"]})};
  const report = {ok:true, json:async () => ({
    checkedAt:new Date().toISOString(), expiresAt, sources:[available("rico")]
  })};
  const panels = [];
  function panel(fetchStatus = handler.fetchStatus, sendRead = handler.sendRead) {
    const nodes = new Map();
    const node = id => {
      if (!nodes.has(id)) nodes.set(id, {
        hidden:true, addEventListener(name, cb) { this[name] = cb; }, replaceChildren(...children){ this.children = children; }, textContent:"",
        focus(){}, scrollIntoView(){}, toggleAttribute(){}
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
      }, clearOfx:handler.clearOfx ?? (() => {}), ofxVersion:handler.ofxVersion ?? (() => 0),
      hasReview:handler.hasReview ?? (() => false),
      loadReview:async () => {}, render:handler.render
    });
    panels.push(ui);
    return {ui, node, calls, identity};
  }
  t.after(() => {
    for (const ui of panels) ui.reset();
    global.document = previousDocument; global.BroadcastChannel = previousChannel; global.confirm = previousConfirm;
  });
  return {
    panel, messages, subscribers, expiresAt, buttons,
    async advance(ms) { t.mock.timers.tick(ms); await wait(); },
    async hide(hidden) { global.document.hidden = hidden; visibility.forEach(cb => cb()); await wait(); }
  };
}

const mobileStatus = state => ({ok:true, json:async () => ({...await state.json(), mobile:true})});
const agendaTime = value => new Date(value).toLocaleString("pt-BR", {dateStyle:"short", timeStyle:"short"});
const agendaFields = ["passport-last-attempt", "passport-last-check", "passport-next-attempt", "passport-grant-deadline"];
function assertAgendaCleared(node) {
  assert.equal(node("passport-agenda").hidden, true);
  for (const field of agendaFields) assert.equal(node(field).textContent, "");
}

for (const sources of [undefined, null, "rico", [], ["rico","rico"], ["outro"], ["xp","btg","rico","xp"]]) {
  test(`seleção inválida bloqueia a leitura antes do POST: ${JSON.stringify(sources)}`, async t => {
    const env = fixture(t, {fetchStatus: (n, state) => ({ok:true, json:async () => ({...await state.json(), sources})})});
    const {ui, node, calls} = env.panel();
    ui.start(); await wait();
    await env.advance(60 * minute);
    assert.deepEqual(calls, {status:1, read:0, revoke:0});
    assert.match(node("passport-message").textContent, /instituições selecionadas/);
    assertAgendaCleared(node);
  });
}

for (const banks of [["xp"], ["btg","xp"], ["rico","btg","xp"]]) {
  test(`confirma a seleção em qualquer ordem: ${banks.join(", ")}`, async t => {
    const env = fixture(t, {
      banks,
      fetchStatus(n, state) {
        return {ok:true, json:async () => ({...await state.json(), sources:n === 1 ? banks : [...banks].reverse()})};
      },
      sendRead(n, report) {
        return {ok:true, json:async () => ({...await report.json(), sources:[...banks].reverse().map(available)})};
      }
    });
    const {ui, node, calls} = env.panel();
    ui.start(); await wait();
    await node("passport-status").click();
    assert.match(node("passport-message").textContent, /Consulta da Clara em/);
    assert.deepEqual(calls, {status:2, read:1, revoke:0});
  });
}

for (const banks of [undefined, [], ["btg"], ["btg","btg"], ["btg","xp"], ["btg","desconhecida"], ["btg","rico","xp"], ["rico",null]]) {
  test(`descarta o resultado anterior quando o relatório diverge: ${JSON.stringify(banks)}`, async t => {
    const env = fixture(t, {
      banks:["btg","rico"],
      sendRead(n, report) {
        const selected = n === 1 ? ["btg","rico"] : banks;
        return {ok:true, json:async () => ({...await report.json(), sources:selected?.map(bank => bank && available(bank))})};
      }
    });
    const {ui, node, calls} = env.panel();
    ui.start(); await wait();
    assert.match(node("passport-message").textContent, /Consulta da Clara em/);
    assert.equal(node("passport-results").children.length, 1);
    await node("passport-read").click();
    assert.deepEqual(node("passport-results").children, []);
    assertAgendaCleared(node);
    assert.match(node("passport-message").textContent, /instituições selecionadas/);
    assert.equal(node("passport-read").disabled, true);
    await env.advance(60 * minute);
    assert.deepEqual(calls, {status:2, read:2, revoke:0});
    await node("passport-revoke").click();
    assert.equal(calls.revoke, 1);
    assert.match(node("passport-message").textContent, /encerrada/);
  });
}

test("troca de instituição no retorno do celular descarta a revisão e o resumo mesmo com o mesmo prazo", async t => {
  let version = 0, review = null;
  const env = fixture(t, {
    ofxVersion:() => version, clearOfx() { version++; review = null; },
    render(rows) { review = rows; },
    fetchStatus(n, state) {
      return {ok:true, json:async () => ({...await state.json(), mobile:true, sources:n >= 3 ? ["xp"] : ["rico"]})};
    },
    sendRead(n, report) {
      const account = {key:"account_" + "a".repeat(32), card:false, pending:0, movements:[row]};
      return {ok:true, json:async () => ({...await report.json(), sources:[{...available("rico"), accounts:[account]}]})};
    }
  });
  const {ui, node, calls} = env.panel();
  ui.start(); await wait();
  await env.buttons[0].onclick();
  assert.equal(review.length, 1);
  await env.hide(true); await env.hide(false);
  assert.equal(review, null);
  assert.deepEqual(node("passport-results").children, []);
  assertAgendaCleared(node);
  assert.match(node("passport-message").textContent, /instituições selecionadas/);
  await env.advance(60 * minute);
  assert.deepEqual(calls, {status:3, read:1, revoke:0});
});

test("agenda usa o horário da tentativa, o horário da consulta e o limite local", async t => {
  let finish;
  const env = fixture(t, {sendRead(n, report) {
    if (n === 1) return new Promise(resolve => { finish = () => resolve(report); });
    return report;
  }});
  const {ui, node, calls} = env.panel();
  const start = Date.now();
  ui.start(); await wait();
  assert.equal(node("passport-agenda").hidden, false);
  assert.equal(node("passport-last-attempt").textContent, agendaTime(start));
  assert.equal(node("passport-last-check").textContent, "Nenhuma ainda");
  assert.match(node("passport-next-attempt").textContent, /em andamento/);
  await env.advance(2 * minute);
  finish(); await wait();
  assert.equal(node("passport-last-attempt").textContent, agendaTime(start));
  assert.equal(node("passport-last-check").textContent, agendaTime(Date.now()));
  assert.equal(node("passport-next-attempt").textContent, "Leitura automática prevista para " + agendaTime(Date.now() + 60 * minute));
  assert.equal(node("passport-grant-deadline").textContent, agendaTime(env.expiresAt));
  await env.advance(minute);
  await node("passport-status").click();
  assert.equal(calls.read, 1);
  assert.equal(node("passport-last-attempt").textContent, agendaTime(start));
  assert.equal(node("passport-last-check").textContent, agendaTime(start + 2 * minute));
  assert.equal(node("passport-next-attempt").textContent, "Leitura automática prevista para " + agendaTime(start + 62 * minute));
  await node("passport-read").click();
  assert.equal(calls.read, 2);
  assert.equal(node("passport-last-attempt").textContent, agendaTime(Date.now()));
  assert.equal(node("passport-next-attempt").textContent, "Leitura automática prevista para " + agendaTime(Date.now() + 60 * minute));
});

test("agenda no celular mantém o horário ao voltar cedo e tenta uma leitura após mais de uma hora oculta", async t => {
  const env = fixture(t, {fetchStatus: (n, state) => mobileStatus(state)});
  const {ui, node, calls} = env.panel();
  const start = Date.now();
  ui.start(); await wait();
  await env.hide(true);
  assertAgendaCleared(node);
  await env.advance(5 * minute);
  await env.hide(false);
  assert.deepEqual(calls, {status:2, read:1, revoke:0});
  assert.equal(node("passport-last-check").textContent, agendaTime(start));
  assert.equal(node("passport-next-attempt").textContent, "Leitura automática prevista para " + agendaTime(start + 60 * minute));
  await env.hide(true);
  await env.advance(70 * minute);
  assertAgendaCleared(node);
  assert.deepEqual(calls, {status:2, read:1, revoke:0});
  await env.hide(false);
  await env.advance(0);
  assert.equal(calls.read, 2);
  assert.equal(node("passport-last-check").textContent, agendaTime(Date.now()));
  assert.equal(node("passport-next-attempt").textContent, "Sem tentativa prevista antes do fim da autorização");
  await env.advance(45 * minute);
  assertAgendaCleared(node);
  assert.equal(calls.read, 2);
});

test("preparo no celular aguarda a leitura sem perder as escolhas feitas durante a consulta", async t => {
  let finish, setReady, validate, version = 1;
  const env = fixture(t, {
    ofxVersion: () => version,
    fetchStatus: (n, state) => mobileStatus(state),
    sendRead(n, report) {
      if (n > 1) return new Promise(resolve => { finish = () => resolve(report); });
      return {ok:true, json:async () => ({...await report.json(), sources:[{
        bank:"rico", state:"OK", from:"2026-11-22", to:"2026-12-21", updatedAt:new Date().toISOString(),
        accounts:[{key:"account_" + "a".repeat(32), card:false, pending:0, movements:[row]}]
      }]})};
    },
    render(rows, card, current, message, button, source, check, updateReady) {
      validate = check; setReady = updateReady; setReady(true);
    }
  });
  const {ui, node, calls} = env.panel();
  ui.start(); await wait();
  await env.buttons[0].onclick();
  const prepare = node("ofx-prepare");
  assert.equal(prepare.disabled, false);
  await env.advance(60 * minute);
  assert.equal(prepare.disabled, true);
  assert.match(node("ofx-message").textContent, /Aguarde/);
  setReady(false); setReady(true);
  assert.equal(prepare.disabled, true);
  finish(); await wait();
  assert.equal(prepare.disabled, false);
  assert.doesNotMatch(node("ofx-message").textContent, /Aguarde/);
  assert.equal(await validate(), true);
  assert.equal(calls.read, 2);
  const refreshing = node("passport-read").click(); await wait();
  setReady(false);
  finish(); await refreshing;
  assert.equal(prepare.disabled, true);
  const replaced = node("passport-read").click(); await wait();
  version++;
  prepare.disabled = false;
  node("ofx-message").textContent = "Revisão de outro extrato";
  finish(); await replaced;
  assert.equal(prepare.disabled, false);
  assert.equal(node("ofx-message").textContent, "Revisão de outro extrato");
});

test("trocar de conta no celular preserva escolhas feitas depois da confirmação de descarte", async t => {
  let finish, version = 0, active = null, decisions = "", confirmations = 0;
  const env = fixture(t, {
    ofxVersion:() => version, hasReview:() => active !== null,
    clearOfx() { version++; active = null; decisions = ""; },
    fetchStatus(n, state) {
      if (n === 3) return new Promise(resolve => { finish = () => resolve(mobileStatus(state)); });
      return mobileStatus(state);
    },
    sendRead(n, report) {
      return {ok:true, json:async () => ({...await report.json(), sources:[{
        bank:"rico", state:"OK", from:"2026-11-22", to:"2026-12-21", updatedAt:new Date().toISOString(),
        accounts:["a", "b"].map(key => ({key:"account_" + key.repeat(32), card:false, pending:0,
          movements:[{...row, id:"ofx_" + key.repeat(32)}]}))
      }]})};
    },
    render(rows) { active = rows[0].id; }
  });
  global.confirm = () => { confirmations++; return true; };
  const {ui, node, calls} = env.panel();
  ui.start(); await wait();
  await env.buttons[0].onclick();
  const first = active;
  decisions = "EXPENSE";
  const switching = env.buttons[1].onclick(); await wait();
  assert.equal(confirmations, 1);
  decisions = "OWN_TRANSFER";
  node("ofx-rows").change?.();
  finish(); await switching;
  assert.equal(active, first);
  assert.equal(decisions, "OWN_TRANSFER");
  assert.match(node("passport-message").textContent, /escolhas mudaram/);
  await env.buttons[1].onclick();
  assert.equal(confirmations, 2);
  assert.equal(active, "ofx_" + "b".repeat(32));
  assert.equal(decisions, "");
  assert.equal(calls.read, 1);
});

for (const hasCard of [false, true]) {
  test(hasCard ? "cartão sem movimentos não é fonte sem produtos" : "todas as fontes disponíveis sem produtos", async t => {
    const env = fixture(t, {
      banks:["btg","xp"],
      sendRead(n, report) {
        const sources = [available("btg"), available("xp")];
        if (hasCard) sources[1].accounts.push({key:"account_" + "b".repeat(32), card:true, pending:1, movements:[]});
        return {ok:true, json:async () => ({...await report.json(), sources})};
      }
    });
    const {ui, node} = env.panel();
    ui.start(); await wait();
    const summary = node("passport-message").textContent;
    assert.match(summary, hasCard ? /Há instituição disponível/ : /Nenhuma conta ou cartão informado/);
    assert.match(summary, /Confira os produtos no Passport/);
    assert.doesNotMatch(summary, /indisponível|parcial|lote|permissão|Rico|XP|account_|R\$|gasto zero/);
    assert.equal(env.buttons.length, 0);
  });
}

for (const partial of [true, false]) {
  test(`retomar no celular mantém o resumo de ${partial ? "leitura parcial" : "indisponibilidade total"} sem repetir a leitura`, async t => {
    const env = fixture(t, {
      banks:["rico","btg"],
      fetchStatus(n, state) { return partial && n === 3 ? {status:401} : mobileStatus(state); },
      sendRead(n, report) {
        const btg = partial ? {bank:"btg", state:"OK", from:"2026-11-22", to:"2026-12-21",
          updatedAt:"2026-12-21T11:59:00Z", accounts:[]} : {bank:"btg", state:"UNAVAILABLE", accounts:[]};
        const rico = {bank:"rico", state:"UNAVAILABLE", nextStep:"CONSENT", accounts:[]};
        return {ok:true, json:async () => ({...await report.json(), sources:[btg, rico]})};
      }
    });
    const {ui, node, calls} = env.panel();
    const message = node("passport-message");
    ui.start(); await wait();
    assert.match(message.textContent, partial ? /Leitura parcial/ : /Nenhuma instituição disponível/);
    const summary = message.textContent;
    if (partial) assert.match(summary, /Há instituição disponível sem conta ou cartão informado/);
    else assert.doesNotMatch(summary, /produtos|conta ou cartão/);
    assert.doesNotMatch(summary, /lote/);
    await env.hide(true);
    assert.equal(message.textContent, "Aguardando verificação da conexão.");
    await env.advance(minute);
    await env.hide(false);
    assert.equal(message.textContent, summary);
    assert.deepEqual(calls, {status:2, read:1, revoke:0});

    await env.hide(true);
    if (partial) await env.hide(false);
    else { await env.advance(119 * minute); await env.hide(false); }
    assertAgendaCleared(node);
    assert.equal(message.textContent.includes(summary), false);
    assert.deepEqual(calls, {status:partial ? 3 : 2, read:1, revoke:0});
  });
}

test("o resumo anterior fica protegido enquanto o celular aguarda a nova verificação", async t => {
  let finish;
  const env = fixture(t, {fetchStatus(n, state) {
    if (n >= 2) return new Promise(resolve => { finish = () => resolve(mobileStatus(state)); });
    return mobileStatus(state);
  }});
  const {ui, node, calls} = env.panel();
  ui.start(); await wait();
  assert.match(node("passport-message").textContent, /Consulta da Clara em/);
  await env.hide(true);
  assert.doesNotMatch(node("passport-message").textContent, /Consulta da Clara|Confira cada conta|\d/);
  await env.hide(false);
  assert.equal(node("passport-last-check").textContent, "Aguardando verificação");
  assert.equal(node("passport-message").textContent, "Verificando conexão…");
  finish(); await wait();
  assert.match(node("passport-message").textContent, /Consulta da Clara em/);
  assert.equal(node("passport-last-check").textContent, agendaTime(Date.now()));
  const check = node("passport-status").click();
  assert.equal(node("passport-message").textContent, "Verificando conexão…");
  for (const field of agendaFields) assert.doesNotMatch(node(field).textContent, /\d/);
  finish(); await check;
  assert.equal(node("passport-last-check").textContent, agendaTime(Date.now()));
  assert.equal(calls.read, 1);
});

test("falha no status ao voltar ao celular protege horários e preserva a próxima tentativa", async t => {
  const env = fixture(t, {fetchStatus(n, state) {
    if (n === 2) throw Error("offline");
    return mobileStatus(state);
  }});
  const {ui, node, calls} = env.panel();
  const start = Date.now(), next = agendaTime(start + 60 * minute);
  ui.start(); await wait();
  await env.hide(true);
  await env.advance(minute);
  await env.hide(false);
  assert.equal(node("passport-last-check").textContent, "Aguardando verificação");
  assert.equal(node("passport-grant-deadline").textContent, "Aguardando verificação");
  assert.equal(node("passport-next-attempt").textContent, "Nova tentativa de acesso prevista para " + next);
  assert.equal(calls.read, 1);
  assert.equal(await node("passport-status").click(), true);
  assert.equal(node("passport-last-check").textContent, agendaTime(start));
  assert.equal(node("passport-next-attempt").textContent, "Leitura automática prevista para " + next);
});

test("agenda distingue a repetição curta por consulta ocupada e a indisponibilidade", async t => {
  const env = fixture(t, {
    fetchStatus(n, state) { if (n === 3) throw Error("offline"); return state; },
    sendRead(n, report) { return n === 2 || n === 3 ? {status:409} : report; }
  });
  const {ui, node} = env.panel(), start = Date.now();
  ui.start(); await wait();
  await env.advance(minute);
  await node("passport-read").click();
  assert.equal(node("passport-last-check").textContent, agendaTime(start));
  assert.equal(node("passport-next-attempt").textContent, "Repetição por consulta ocupada prevista para " + agendaTime(Date.now() + minute));
  await node("passport-status").click();
  assert.equal(node("passport-next-attempt").textContent, "Nova tentativa de acesso prevista para " + agendaTime(Date.now() + minute));
  assert.match(node("passport-grant-deadline").textContent, /último prazo confirmado/);
  await env.advance(minute);
  assert.equal(node("passport-last-attempt").textContent, agendaTime(Date.now()));
  assert.equal(node("passport-last-check").textContent, agendaTime(start));
  assert.equal(node("passport-next-attempt").textContent, "Leitura automática prevista para " + agendaTime(Date.now() + 60 * minute));
});

test("falha de leitura conserva a última consulta e sessão recusada limpa a agenda", async t => {
  const env = fixture(t, {
    fetchStatus(n, state) { return n === 3 ? {status:401} : state; },
    sendRead(n, report) { return n === 2 ? {status:503} : report; }
  });
  const {ui, node, calls} = env.panel(), start = Date.now();
  ui.start(); await wait();
  await env.advance(minute);
  await node("passport-read").click();
  assert.equal(node("passport-last-attempt").textContent, agendaTime(Date.now()));
  assert.equal(node("passport-last-check").textContent, agendaTime(start));
  assert.equal(node("passport-next-attempt").textContent, "Nova tentativa após indisponibilidade prevista para " + agendaTime(Date.now() + 60 * minute));
  await env.advance(60 * minute);
  assertAgendaCleared(node);
  assert.deepEqual(calls, {status:3, read:2, revoke:0});
});

test("troca de sessão descarta respostas, horários e timers da sessão anterior", async t => {
  let finish;
  const env = fixture(t, {sendRead(n, report) {
    if (n === 2) return new Promise(resolve => { finish = () => resolve(report); });
    if (n === 3) return {status:409};
    return report;
  }});
  const {ui, node, calls, identity} = env.panel();
  ui.start(); await wait();
  const reading = node("passport-read").click(); await wait();
  await env.advance(minute);
  identity.session++;
  ui.start(); await wait();
  assert.equal(node("passport-last-check").textContent, "Nenhuma ainda");
  assert.equal(node("passport-last-attempt").textContent, agendaTime(Date.now()));
  finish(); await reading;
  assert.equal(node("passport-last-check").textContent, "Nenhuma ainda");
  identity.authenticated = false;
  await env.advance(minute);
  assertAgendaCleared(node);
  assert.equal(calls.read, 3);
});

test("retomar o celular verifica a permissão sem repetir a leitura e descarta revogação em outro aparelho", async t => {
  const env = fixture(t, {fetchStatus(n, state) {
    if (n === 3) return {ok:true, json:async () => ({active:false, expiresAt:null, sources:[], mobile:false})};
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
    if (n === 4) return {ok:true, json:async () => ({active:true, mobile:true, sources:["rico"],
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
  assert.equal(node("passport-message").textContent, "Verificando conexão…");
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
  await env.advance(60 * minute);
  assertAgendaCleared(node);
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
  const inactive = env.panel(() => ({ok:true, json:async () => ({active:false, expiresAt:null, sources:[], mobile:false})}));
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
  const signedOut = env.panel();
  signedOut.ui.start(); await wait();
  signedOut.ui.reset(); signedOut.identity.authenticated = false;
  assertAgendaCleared(signedOut.node);
  await env.advance(119 * minute);
  assert.match(active.node("passport-message").textContent, /encerrada/);
  assertAgendaCleared(active.node);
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
  assertAgendaCleared(first.node);
  assertAgendaCleared(second.node);
  complete(); await wait();
  assert.match(second.node("passport-message").textContent, /encerrada/);
  assertAgendaCleared(second.node);
  await env.advance(minute);
  assert.equal(second.calls.read, 1);
  second.ui.reset(); second.identity.session++;
  second.ui.start(); await wait();
  oldChannel.onmessage({data:"revoked"});
  assert.equal(second.calls.read, 2);
  complete(); await wait();
  assert.match(second.node("passport-message").textContent, /Consulta da Clara em/);
});
