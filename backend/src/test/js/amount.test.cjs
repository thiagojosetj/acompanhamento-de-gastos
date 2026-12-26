"use strict";
const test = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const vm = require("node:vm");
const {webcrypto, createHmac} = require("node:crypto");
const testOwnerToken = "00000000-0000-4000-8000-000000000099";
function testContext(values) {
  if (values.fetch && !values.customAccountCommitment) {
    const originalFetch = values.fetch;
    values.fetch = async (url, options = {}) => {
      if (typeof url === "string" && (url.includes("/account-commitment?") || url.includes("/refund-commitment?") || url.includes("/goal-commitment?") || url.includes("/budget-commitment?") || url.includes("/category-commitment?"))) {
        const digest = createHmac("sha256", "synthetic-test-key").update(url.split("-commitment?")[0]).update(options.body || "").digest("hex");
        return {ok: true, json: async () => ({commitment: "0".repeat(32) + digest})};
      }
      return originalFetch(url, options);
    };
  }
  if (!values.localStorage) { const data = new Map(); values.localStorage = {getItem: (key) => data.get(key) || null, setItem: (key, value) => data.set(key, value), removeItem: (key) => data.delete(key)}; }
  if (!values.navigator) values.navigator = {locks: {request: async (_name, options, callback) => (callback || options)({})}};
  if (!values.TextEncoder) values.TextEncoder = TextEncoder;
  if (!values.crypto) values.crypto = {randomUUID: () => "00000000-0000-4000-8000-000000000001", subtle: webcrypto.subtle};
  else if (!values.crypto.subtle) values.crypto.subtle = webcrypto.subtle;
  return vm.createContext(values);
}

const elements = new Map();
const document = {
  getElementById(id) {
    if (!elements.has(id)) elements.set(id, {value: "", hidden: false, listeners: {}, addEventListener(type, handler) { this.listeners[type] = handler; }, replaceChildren() {}, querySelector() { return {disabled: false}; }});
    return elements.get(id);
  }
};
const source = fs.readFileSync(path.join(__dirname, "../../main/resources/static/app.js"), "utf8");
async function waitForTestCallback(ready) {
  const deadline = Date.now() + 5000;
  while (!ready() && Date.now() < deadline) await new Promise((resolve) => setImmediate(resolve));
  assert.ok(ready(), "The expected asynchronous request was never made");
}

function sourceWithLedger(owner) {
  // These panel tests start after the first month has supplied an owner context.
  return source + "\n;ledgerOwnerToken = " + JSON.stringify(owner) + ";";
}
const context = testContext({document, fetch: () => new Promise(() => {}), console, URLSearchParams});
const {parseCents, formatCents} = vm.runInContext(source + "\n;({parseCents, formatCents})", context);
const {parseBalance, formatBalance, balanceInput, validBalanceDate} = vm.runInContext("({parseBalance, formatBalance, balanceInput, validBalanceDate})", context);

test("sandbox keeps zero, missing currency and large minor amounts distinct", () => {
  const amount = vm.runInContext("bankAmount", context);
  assert.equal(amount("0", "BRL"), "R$ 0,00");
  assert.equal(amount("-4750", "BRL"), "−R$ 47,50");
  assert.equal(amount("9007199254740993", "BRL"), "R$ 90.071.992.547.409,93");
  for (const pair of [[null, "BRL"], ["0", null], ["23", "USD"], ["0.01", "BRL"]]) {
    assert.equal(amount(...pair), "não informado");
  }
});

test("sandbox discards a delayed response after the session has been reset", async () => {
  let finish;
  const pending = new Promise(resolve => { finish = resolve; });
  const isolated = testContext({document, console, URLSearchParams,
    fetch: (url) => url === "/api/sandbox/status" ? pending : new Promise(() => {})});
  const api = vm.runInContext(sourceWithLedger(testOwnerToken) + "({bankAction, resetSandbox})", isolated);
  const call = api.bankAction("status");
  api.resetSandbox();
  finish({ok: true, json: async () => ({available: true, mode: "DEMO", consentExpiresAt: null})});
  await call;
  assert.equal(document.getElementById("sandbox-consent").hidden, true);
  assert.equal(document.getElementById("sandbox-mode").textContent, "");
});

for (const action of ["CATEGORY", "ACCOUNT"]) test(`lost ${action} assignment hides a newer stale monthly read`, async () => {
  const controls = new Map(), storage = new Map(), sent = [];
  function element() { return {value: "", hidden: false, listeners: {}, children: [], textContent: "", addEventListener(type, handler) { this.listeners[type] = handler; }, replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); }, setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}}; }
  const document = {getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); }, createElement() { return element(); }};
  const localStorage = {getItem: (k) => storage.get(k) || null, setItem: (k, v) => storage.set(k, v), removeItem: (k) => storage.delete(k)};
  const owner = "00000000-0000-4000-8000-000000000002", id = "00000000-0000-4000-8000-000000000001";
  const fetch = async (url, options = {}) => {
    if (url === "/api/csrf") return {ok: true, json: async () => ({headerName: "X-CSRF", token: "synthetic"})};
    if (options.method === "PUT") { sent.push({url, body: JSON.parse(options.body)}); throw new Error("lost"); }
    if (url.startsWith("/api/ledger-operations/")) return {ok: false, status: 404};
    if (url.startsWith("/api/transactions?")) return {ok: true, json: async () => ({month: document.getElementById("month").value, currency: "BRL", ownerToken: owner, expensesMinor: 0, incomeMinor: 0, transactions: [], expensesByCategory: [], budgets: []})};
    return new Promise(() => {});
  };
  const isolated = testContext({document, URLSearchParams, TextEncoder, localStorage, fetch, crypto: {randomUUID: () => id, subtle: webcrypto.subtle}});
  const app = vm.runInContext(source + `\n;ledgerOwnerToken = '${owner}'; ({write: writeLedgerOperation, load: loadMonth})`, isolated);
  const payload = {action, targetId: "synthetic", revision: 0, value: null};
  await app.write(action, payload); await app.load();
  assert.deepEqual(sent[0].body, payload); assert.match(sent[0].url, /\/assignment$/);
  assert.equal(document.getElementById("expenses").textContent, "—");
  assert.match(document.getElementById("form-message").textContent, /não confirmada/);
});

test("logout during assignment CSRF leaves a durable pending key and does not send", async () => {
  const controls = new Map(), storage = new Map(); let finishCsrf, writes = 0;
  function element() { return {value: "", hidden: false, listeners: {}, children: [], textContent: "", addEventListener(type, handler) { this.listeners[type] = handler; }, replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); }, setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}}; }
  const document = {getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); }, createElement() { return element(); }};
  const localStorage = {getItem: (k) => storage.get(k) || null, setItem: (k, v) => storage.set(k, v), removeItem: (k) => storage.delete(k)};
  const owner = "00000000-0000-4000-8000-000000000002", id = "00000000-0000-4000-8000-000000000001";
  const fetch = async (url, options = {}) => {
    if (url === "/api/csrf") return new Promise((resolve) => { finishCsrf = resolve; });
    if (options.method === "PUT") writes++;
    return new Promise(() => {});
  };
  const isolated = testContext({document, URLSearchParams, TextEncoder, localStorage, fetch, crypto: {randomUUID: () => id, subtle: webcrypto.subtle}});
  const app = vm.runInContext(source + `\n;ledgerOwnerToken = '${owner}'; ({write: writeLedgerOperation, logout: showLogin})`, isolated);
  const pending = app.write("CATEGORY", {action: "CATEGORY", targetId: "synthetic", revision: 0, value: null});
  await waitForTestCallback(() => finishCsrf);
  app.logout(); finishCsrf({ok: true, json: async () => ({headerName: "X-CSRF", token: "synthetic"})}); await pending;
  assert.equal(writes, 0); assert.match([...storage.values()][0], /^CATEGORY:/);
});

test("lost ledger creation survives reload and rejects a changed payload", async () => {
  const storage = new Map(), sent = []; let first = true;
  function element() { return {value: "", hidden: false, listeners: {}, children: [], textContent: "", addEventListener(type, handler) { this.listeners[type] = handler; }, replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); }, setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}}; }
  const localStorage = {getItem: (k) => storage.get(k) || null, setItem: (k, v) => storage.set(k, v), removeItem: (k) => storage.delete(k)};
  const navigator = {locks: {request: async (_name, options, callback) => (callback || options)({})}};
  const id = "00000000-0000-4000-8000-000000000001", owner = "00000000-0000-4000-8000-000000000002";
  const fetch = async (url, options = {}) => {
    if (url === "/api/csrf") return {ok: true, json: async () => ({headerName: "X-CSRF", token: "synthetic"})};
    if (options.method === "POST") { sent.push(options.headers["Idempotency-Key"]); if (first) { first = false; throw new Error("lost"); } return {ok: true, status: 201}; }
    return new Promise(() => {});
  };
  function make() {
    const controls = new Map(), document = {getElementById(key) { if (!controls.has(key)) controls.set(key, element()); return controls.get(key); }, createElement() { return element(); }};
    const app = vm.runInContext(source + `\n;ledgerOwnerToken = '${owner}'; ({write: writeLedgerOperation})`, testContext({document, URLSearchParams, TextEncoder, localStorage, navigator, fetch, crypto: {randomUUID: () => id, subtle: webcrypto.subtle}}));
    return {app, document};
  }
  const payload = {date: "2024-01-01", description: "synthetic", amountMinor: 100, kind: "EXPENSE"};
  let {app} = make(); await app.write("CREATE", payload);
  assert.match([...storage.values()][0], new RegExp(`^CREATE:${id}:[0-9a-f]{64}$`));
  ({app} = make()); await assert.rejects(app.write("CREATE", {...payload, amountMinor: 200}), /mesmos dados/);
  assert.equal(sent.length, 1);
  await app.write("CREATE", payload);
  assert.deepEqual(sent, [id, id]); assert.equal(storage.size, 0);
});

test("late ledger success after logout leaves receipt pending for the owner", async () => {
  const controls = new Map(), storage = new Map(); let finish;
  function element() { return {value: "", hidden: false, listeners: {}, children: [], textContent: "", addEventListener(type, handler) { this.listeners[type] = handler; }, replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); }, setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}}; }
  const document = {getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); }, createElement() { return element(); }};
  const localStorage = {getItem: (k) => storage.get(k) || null, setItem: (k, v) => storage.set(k, v), removeItem: (k) => storage.delete(k)};
  const owner = "00000000-0000-4000-8000-000000000002", id = "00000000-0000-4000-8000-000000000001";
  const fetch = async (url, options = {}) => {
    if (url === "/api/csrf") return {ok: true, json: async () => ({headerName: "X-CSRF", token: "synthetic"})};
    if (options.method === "PUT") return new Promise((resolve) => { finish = resolve; });
    return new Promise(() => {});
  };
  const isolated = testContext({document, URLSearchParams, TextEncoder, localStorage, fetch, crypto: {randomUUID: () => id, subtle: webcrypto.subtle}});
  const app = vm.runInContext(source + `\n;ledgerOwnerToken = '${owner}'; ({write: writeLedgerOperation, logout: showLogin})`, isolated);
  const pending = app.write("DELETE", {action: "DELETE", targetId: "target", revision: 0});
  await waitForTestCallback(() => finish);
  app.logout(); document.getElementById("form-message").textContent = "new session";
  finish({ok: true, status: 204}); await pending;
  assert.match([...storage.values()][0], new RegExp(`^DELETE:${id}:[0-9a-f]{64}$`));
  assert.equal(document.getElementById("form-message").textContent, "new session");
});

test("logout during ledger digest prevents sending under the next session", async () => {
  const controls = new Map(), storage = new Map(); let release, posts = 0;
  function element() { return {value: "", hidden: false, listeners: {}, children: [], textContent: "", addEventListener(type, handler) { this.listeners[type] = handler; }, replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); }, setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}}; }
  const document = {getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); }, createElement() { return element(); }};
  const localStorage = {getItem: (k) => storage.get(k) || null, setItem: (k, v) => storage.set(k, v), removeItem: (k) => storage.delete(k)};
  const owner = "00000000-0000-4000-8000-000000000002", id = "00000000-0000-4000-8000-000000000001";
  const fetch = async (_url, options = {}) => { if (options.method === "POST") posts++; return new Promise(() => {}); };
  const crypto = {randomUUID: () => id, subtle: {digest: async () => new Promise((resolve) => { release = resolve; })}};
  const isolated = testContext({document, URLSearchParams, TextEncoder, localStorage, fetch, crypto});
  const app = vm.runInContext(source + `\n;ledgerOwnerToken = '${owner}'; ({write: writeLedgerOperation, logout: showLogin})`, isolated);
  const pending = app.write("CREATE", {date: "2024-01-01", description: "synthetic", amountMinor: 100, kind: "EXPENSE"});
  await waitForTestCallback(() => release);
  app.logout(); release(new Uint8Array(32).buffer); await pending;
  assert.equal(posts, 0); assert.equal(storage.size, 0);
});

test("logout while obtaining CSRF prevents a ledger write in the next session", async () => {
  const controls = new Map(), storage = new Map(); let csrfDone, posts = 0;
  function element() { return {value: "", hidden: false, listeners: {}, children: [], textContent: "", addEventListener(type, handler) { this.listeners[type] = handler; }, replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); }, setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}}; }
  const document = {getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); }, createElement() { return element(); }};
  const localStorage = {getItem: (k) => storage.get(k) || null, setItem: (k, v) => storage.set(k, v), removeItem: (k) => storage.delete(k)};
  const owner = "00000000-0000-4000-8000-000000000002", id = "00000000-0000-4000-8000-000000000001";
  const fetch = async (url, options = {}) => {
    if (url === "/api/csrf") return new Promise((resolve) => { csrfDone = resolve; });
    if (options.method === "POST") posts++;
    return new Promise(() => {});
  };
  const isolated = testContext({document, URLSearchParams, TextEncoder, localStorage, fetch, crypto: {randomUUID: () => id, subtle: webcrypto.subtle}});
  const app = vm.runInContext(source + `\n;ledgerOwnerToken = '${owner}'; ({write: writeLedgerOperation, logout: showLogin})`, isolated);
  const pending = app.write("CREATE", {date: "2024-01-01", description: "synthetic", amountMinor: 100, kind: "EXPENSE"});
  await waitForTestCallback(() => csrfDone);
  app.logout(); csrfDone({ok: true, json: async () => ({headerName: "X-CSRF", token: "synthetic"})}); await pending;
  assert.equal(posts, 0); assert.equal(storage.size, 1);
});

test("two tabs cannot create different ledger entries under one pending request", async () => {
  const storage = new Map(); let locked = false, fail, posts = 0;
  function element() { return {value: "", hidden: false, listeners: {}, children: [], textContent: "", addEventListener(type, handler) { this.listeners[type] = handler; }, replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); }, setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}}; }
  const localStorage = {getItem: (k) => storage.get(k) || null, setItem: (k, v) => storage.set(k, v), removeItem: (k) => storage.delete(k)};
  const navigator = {locks: {request: async (_name, options, callback) => { if (locked) return (callback || options)(null); locked = true; try { return await (callback || options)({}); } finally { locked = false; } }}};
  const owner = "00000000-0000-4000-8000-000000000002", id = "00000000-0000-4000-8000-000000000001";
  const fetch = async (url, options = {}) => {
    if (url === "/api/csrf") return {ok: true, json: async () => ({headerName: "X-CSRF", token: "synthetic"})};
    if (options.method === "POST") { posts++; return new Promise((_resolve, reject) => { fail = reject; }); }
    return new Promise(() => {});
  };
  function make() { const controls = new Map(), document = {getElementById(key) { if (!controls.has(key)) controls.set(key, element()); return controls.get(key); }, createElement() { return element(); }};
    return vm.runInContext(source + `\n;ledgerOwnerToken = '${owner}'; writeLedgerOperation`, testContext({document, URLSearchParams, TextEncoder, localStorage, navigator, fetch, crypto: {randomUUID: () => id, subtle: webcrypto.subtle}})); }
  const one = make(), two = make(), payload = {date: "2024-01-01", description: "synthetic", amountMinor: 100, kind: "EXPENSE"};
  const pending = one("CREATE", payload); await waitForTestCallback(() => fail);
  await assert.rejects(two("CREATE", {...payload, amountMinor: 200}), /Outra aba/); assert.equal(posts, 1);
  fail(new Error("lost")); await pending;
  await assert.rejects(two("CREATE", {...payload, amountMinor: 200}), /mesmos dados/); assert.equal(posts, 1);
});

test("receipt cleared by another tab prevents resubmission until the original form is reconciled", async () => {
  const controls = new Map(), listeners = {}, owner = "00000000-0000-4000-8000-000000000002", id = "00000000-0000-4000-8000-000000000001";
  function element() { return {value: "", hidden: false, listeners: {}, children: [], textContent: "", addEventListener(type, handler) { this.listeners[type] = handler; }, replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); }, setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}}; }
  const document = {getElementById(key) { if (!controls.has(key)) controls.set(key, element()); return controls.get(key); }, createElement() { return element(); }};
  const localStorage = {getItem: () => null, setItem() {}, removeItem() {}};
  const window = {addEventListener(type, callback) { listeners[type] ||= []; listeners[type].push(callback); }};
  const fetch = async (url) => {
    if (url.startsWith("/api/ledger-operations/")) return {ok: true, json: async () => ({status: "APPLIED", action: "CREATE"})};
    if (url.startsWith("/api/transactions?")) return {ok: true, json: async () => ({month: document.getElementById("month").value, currency: "BRL", ownerToken: owner, expensesMinor: 0, incomeMinor: 0, transactions: [], expensesByCategory: [], budgets: []})};
    return new Promise(() => {});
  };
  const isolated = testContext({document, URLSearchParams, TextEncoder, localStorage, window, fetch});
  const app = vm.runInContext(source + `\n;ledgerOwnerToken = '${owner}'; ({write: writeLedgerOperation, load: loadMonth, commitment: ledgerCommitment})`, isolated);
  await new Promise((resolve) => setImmediate(resolve));
  const payload = {date: "2024-01-01", description: "synthetic", amountMinor: 100, kind: "EXPENSE"};
  document.getElementById("description").value = "synthetic"; document.getElementById("date").value = "2024-01-01"; document.getElementById("amount").value = "1,00"; document.getElementById("kind").value = "EXPENSE";
  document.getElementById("transaction-form").reset = () => { document.getElementById("description").value = ""; };
  const hash = await app.commitment(id, payload);
  for (const callback of listeners.storage || []) callback({key: `gastos-ledger-operation:${owner}`, oldValue: `CREATE:${id}:${hash}`, newValue: null});
  await assert.rejects(app.write("CREATE", payload), /Atualize o mês/);
  await app.load();
  assert.equal(document.getElementById("description").value, "");
});

test("a rejection creates a durable cancellation before another tab sees the key removed", async () => {
  const storage = new Map(), callbacks = []; let removedValue, canceled = false;
  const owner = "00000000-0000-4000-8000-000000000002", id = "00000000-0000-4000-8000-000000000001";
  function element() { return {value: "", hidden: false, listeners: {}, children: [], textContent: "", addEventListener(type, handler) { this.listeners[type] = handler; }, replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); }, setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}}; }
  const localStorage = {getItem: (k) => storage.get(k) || null, setItem: (k, v) => storage.set(k, v), removeItem: (k) => { removedValue = storage.get(k); storage.delete(k); }};
  const navigator = {locks: {request: async (_name, options, callback) => (callback || options)({})}};
  const fetch = async (url, options = {}) => {
    if (url === "/api/csrf") return {ok: true, json: async () => ({headerName: "X-CSRF", token: "synthetic"})};
    if (url === "/api/transactions" && options.method === "POST") return {ok: false, status: 400};
    if (url.endsWith("/cancel") && options.method === "PUT") { canceled = true; return {ok: true, status: 204}; }
    if (url.startsWith("/api/ledger-operations/")) return canceled ? {ok: true, json: async () => ({status: "CANCELED", action: null})} : {ok: false, status: 404};
    if (url.startsWith("/api/transactions?")) return {ok: true, json: async () => ({month: new URLSearchParams(url.split("?")[1]).get("month"), currency: "BRL", ownerToken: owner, expensesMinor: 0, incomeMinor: 0, transactions: [], expensesByCategory: [], budgets: []})};
    return new Promise(() => {});
  };
  function make() {
    const controls = new Map(), document = {getElementById(key) { if (!controls.has(key)) controls.set(key, element()); return controls.get(key); }, createElement() { return element(); }};
    const window = {addEventListener(type, callback) { if (type === "storage") callbacks.push(callback); }};
    const app = vm.runInContext(source + `\n;ledgerOwnerToken = '${owner}'; ({write: writeLedgerOperation, load: loadMonth})`, testContext({document, window, URLSearchParams, TextEncoder, localStorage, navigator, fetch, crypto: {randomUUID: () => id, subtle: webcrypto.subtle}}));
    document.getElementById("month").value = "2024-01"; return {app, document};
  }
  const a = make(), b = make(); await new Promise((resolve) => setImmediate(resolve));
  await a.app.write("CREATE", {date: "2024-01-01", description: "synthetic", amountMinor: 100, kind: "EXPENSE"});
  assert.equal(canceled, true); assert.ok(removedValue); assert.equal(storage.size, 0);
  for (const callback of callbacks) callback({key: `gastos-ledger-operation:${owner}`, oldValue: removedValue, newValue: null});
  await b.app.load();
  assert.notEqual(b.document.getElementById("expenses").textContent, "—");
});

for (const changed of [false, true]) test(`confirmed ledger creation ${changed ? "preserves changed form" : "clears unchanged form"}`, async () => {
  const controls = new Map(), storage = new Map(); let committed = false;
  function element() { return {value: "", hidden: false, listeners: {}, children: [], textContent: "", addEventListener(type, handler) { this.listeners[type] = handler; }, replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); }, setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}}; }
  const document = {getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); }, createElement() { return element(); }};
  const localStorage = {getItem: (k) => storage.get(k) || null, setItem: (k, v) => storage.set(k, v), removeItem: (k) => storage.delete(k)};
  const navigator = {locks: {request: async (_name, options, callback) => (callback || options)({})}};
  const owner = "00000000-0000-4000-8000-000000000002", id = "00000000-0000-4000-8000-000000000001";
  const fetch = async (url, options = {}) => {
    if (url === "/api/csrf") return {ok: true, json: async () => ({headerName: "X-CSRF", token: "synthetic"})};
    if (options.method === "POST") { committed = true; throw new Error("lost"); }
    if (url.startsWith("/api/ledger-operations/")) return {ok: true, json: async () => ({status: "APPLIED", action: "CREATE"})};
    if (url.startsWith("/api/transactions?")) return {ok: true, json: async () => ({month: document.getElementById("month").value, currency: "BRL", ownerToken: owner, expensesMinor: 0, incomeMinor: 0, transactions: [], expensesByCategory: [], budgets: []})};
    return new Promise(() => {});
  };
  const isolated = testContext({document, URLSearchParams, TextEncoder, localStorage, navigator, fetch, crypto: {randomUUID: () => id, subtle: webcrypto.subtle}});
  const app = vm.runInContext(source + `\n;ledgerOwnerToken = '${owner}'; ({write: writeLedgerOperation, load: loadMonth})`, isolated);
  document.getElementById("description").value = "synthetic"; document.getElementById("date").value = "2024-01-01";
  document.getElementById("amount").value = "1,00"; document.getElementById("kind").value = "EXPENSE";
  document.getElementById("transaction-form").reset = () => { document.getElementById("description").value = ""; };
  await app.write("CREATE", {date: "2024-01-01", description: "synthetic", amountMinor: 100, kind: "EXPENSE"});
  assert.equal(committed, true);
  if (changed) document.getElementById("description").value = "new text";
  await app.load();
  assert.equal(document.getElementById("description").value, changed ? "new text" : "");
  assert.equal(storage.size, 0);
});

test("a fresh month read cannot clear uncertainty after a lost ledger write", async () => {
  for (const action of ["CREATE", "EDIT", "DELETE"]) {
    const controls = new Map(), storage = new Map();
    function element() { return {value: "", hidden: false, listeners: {}, children: [], textContent: "", addEventListener(type, handler) { this.listeners[type] = handler; }, replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); }, setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}}; }
    const document = {getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); }, createElement() { return element(); }};
    const localStorage = {getItem: (k) => storage.get(k) || null, setItem: (k, v) => storage.set(k, v), removeItem: (k) => storage.delete(k)};
    const navigator = {locks: {request: async (_name, options, callback) => (callback || options)({})}};
    const owner = "00000000-0000-4000-8000-000000000002", id = "00000000-0000-4000-8000-000000000001";
    const fetch = async (url, options = {}) => {
      if (url === "/api/csrf") return {ok: true, json: async () => ({headerName: "X-CSRF", token: "synthetic"})};
      if (options.method === "POST" || options.method === "PUT") throw new Error("lost");
      if (url.startsWith("/api/ledger-operations/")) return {ok: false, status: 404};
      if (url.startsWith("/api/transactions?")) return {ok: true, json: async () => ({month: document.getElementById("month").value, currency: "BRL", ownerToken: owner, expensesMinor: 0, incomeMinor: 0, transactions: [], expensesByCategory: [], budgets: []})};
      return new Promise(() => {});
    };
    const isolated = testContext({document, URLSearchParams, TextEncoder, localStorage, navigator, fetch, crypto: {randomUUID: () => id, subtle: webcrypto.subtle}});
    const app = vm.runInContext(source + `\n;ledgerOwnerToken = '${owner}'; ({write: writeLedgerOperation, load: loadMonth})`, isolated);
    const payload = action === "CREATE" ? {date: "2024-01-01", description: "synthetic", amountMinor: 100, kind: "EXPENSE"}
      : action === "EDIT" ? {action, targetId: "target", revision: 0, date: "2024-01-01", description: "synthetic", amountMinor: 100, kind: "EXPENSE"}
        : {action, targetId: "target", revision: 0};
    await app.write(action, payload);
    assert.equal(storage.size, 1, action);
    await app.load();
    assert.equal(document.getElementById("expenses").textContent, "—", action);
    assert.match(document.getElementById("form-message").textContent, /não confirmada/, action);
  }
});

test("due report sums known values with explicit coverage and preserves unknown and zero", async () => {
  const controls = new Map();
  function element() { return {value: "", hidden: false, listeners: {}, children: [], textContent: "", addEventListener(type, handler) { this.listeners[type] = handler; }, replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); }, setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}}; }
  const document = {getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); }, createElement() { return element(); }};
  const invoice = {id: "id", cardName: "Synthetic", periodStart: "2024-01-01", periodEnd: "2024-01-31", dueDate: "2024-02-10", totalMinor: null};
  let invoices = [invoice, {...invoice, id: "two", totalMinor: 0, dueDate: "2024-02-04"}];
  const fetch = async (url) => url.startsWith("/api/manual-invoice-due?") ? {ok: true, json: async () => ({month: "2024-02", currency: "BRL", ownerToken: testOwnerToken, invoices})} : new Promise(() => {});
  const isolated = testContext({document, URLSearchParams, localStorage: {getItem: () => null}, fetch});
  const load = vm.runInContext(sourceWithLedger(testOwnerToken) + "\n;invoiceOwnerToken = 'owner'; loadInvoiceDue", isolated);
  await load("2024-02");
  const rows = document.getElementById("invoice-due-list").children;
  assert.equal(rows.length, 2);
  assert.match(rows[0].children[0].textContent, /valor desconhecido/);
  assert.match(rows[1].children[0].textContent, /valor informado R\$ 0,00/);
  const count = document.getElementById("due-count");
  const detail = document.getElementById("due-detail");
  const summary = document.getElementById("invoice-due-summary");
  assert.equal(count.textContent, "2 faturas");
  assert.match(detail.textContent, /04\/02\/2024.*1 sem valor informado/);
  assert.equal(summary.textContent, "Soma dos valores informados: R$ 0,00 · 1 de 2 faturas com valor · soma parcial");
  invoices.push({...invoice, id: "three", totalMinor: 3500});
  await load("2024-02");
  assert.equal(summary.textContent, "Soma dos valores informados: R$ 35,00 · 2 de 3 faturas com valor · soma parcial");
  invoices = [invoice, invoice];
  await load("2024-02");
  assert.equal(count.textContent, "Indisponível");
  assert.doesNotMatch(detail.textContent, /04\/02/);
  assert.equal(summary.textContent, "");
  invoices = [{...invoice, dueDate:"2024-02-30"}];
  await load("2024-02");
  assert.equal(count.textContent, "Indisponível");
  invoices = [{...invoice, totalMinor:0}];
  await load("2024-02");
  assert.equal(count.textContent, "1 fatura");
  assert.match(detail.textContent, /10\/02\/2024/);
  assert.doesNotMatch(detail.textContent, /sem valor/);
  assert.equal(summary.textContent, "Soma dos valores informados: R$ 0,00 · 1 de 1 fatura com valor");
  invoices = [{...invoice, totalMinor: 925}, {...invoice, id: "two", totalMinor: 2575}];
  await load("2024-02");
  assert.equal(summary.textContent, "Soma dos valores informados: R$ 35,00 · 2 de 2 faturas com valor");
  invoices = [invoice];
  await load("2024-02");
  assert.equal(summary.textContent, "Soma indisponível · 0 de 1 fatura com valor");
  invoices = [];
  await load("2024-02");
  assert.equal(summary.textContent, "Sem faturas registradas para somar.");
});

test("due report sums beyond the safe integer range without losing centavos", () => {
  const {document} = ledgerSessionApp(async () => new Promise(() => {}));
  const render = vm.runInContext(source + "\n;renderDueSummary", testContext({document}));
  const invoice = {dueDate: "2024-02-01", totalMinor: 99999999999};
  render(Array(90073).fill(invoice));
  assert.equal(document.getElementById("invoice-due-summary").textContent,
    "Soma dos valores informados: R$ 90.072.999.999.099,27 · 90073 de 90073 faturas com valor");
});

for (const action of ["month", "refresh"]) test("due report discards obsolete parsed response after " + action, async () => {
  let finish, started;
  const parsing = new Promise(resolve => { started = resolve; });
  const {app, document} = ledgerSessionApp(async url => {
    if (url === "/api/manual-invoices") return {ok:true, json:async () => ({
      ownerToken:testOwnerToken, currency:"BRL", cards:[], invoices:[]
    })};
    if (url.startsWith("/api/manual-invoice-due?")) return {ok:true, json:() => new Promise(resolve => {
      finish = resolve;
      started();
    })};
    return new Promise(() => {});
  });
  const get = id => document.getElementById(id);
  await app.invoices();
  await parsing;
  const resolveFirst = finish;
  if (action === "month") {
    get("month").value = "2027-01";
    get("month").listeners.input();
  } else {
    get("invoice-refresh").listeners.click();
  }
  resolveFirst({month:"2026-12", currency:"BRL", invoices:[{id:"old", cardName:"Teste", periodStart:"2026-11-01",
    periodEnd:"2026-11-30", dueDate:"2026-12-20", totalMinor:300}]});
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(get("invoice-due-list").children.length, 0);
  assert.doesNotMatch(get("due-detail").textContent, /20\/12\/2026/);
  assert.equal(get("invoice-due-summary").textContent, "");
});

test("a failed card write during a month change never leaves the due card loading", async () => {
  let reply, signal;
  const writing = new Promise(resolve => { signal = resolve; });
  const {app, document} = ledgerSessionApp(async (url, options) => {
    if (options.method === "PUT") return new Promise(resolve => { reply = resolve; signal(); });
    return new Promise(() => {});
  });
  app.session(testOwnerToken);
  const attempt = app.finance("CARD", null, {name:"Teste"});
  await writing;
  document.getElementById("month").value = "2027-01";
  await app.month();
  reply({ok:false, status:409});
  await attempt;
  assert.equal(document.getElementById("due-count").textContent, "A confirmar");
  assert.match(document.getElementById("invoice-due-status").textContent, /atualize a lista/);
  assert.equal(document.getElementById("invoice-due-summary").textContent, "");
});

test("lost invoice creation invalidates an earlier due report response", async () => {
  const controls = new Map(), storage = new Map(); let finishDue;
  function element() { return {value: "", hidden: false, listeners: {}, children: [], textContent: "", addEventListener(type, handler) { this.listeners[type] = handler; }, replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); }, setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}}; }
  const document = {getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); }, createElement() { return element(); }};
  const localStorage = {getItem: (k) => storage.get(k) || null, setItem: (k, v) => storage.set(k, v), removeItem: (k) => storage.delete(k)};
  const navigator = {locks: {request: async (_name, options, callback) => (callback || options)({})}};
  const owner = "00000000-0000-4000-8000-000000000002", key = "00000000-0000-4000-8000-000000000001";
  const fetch = async (url, options = {}) => {
    if (url === "/api/csrf") return {ok: true, json: async () => ({headerName: "X-CSRF", token: "synthetic"})};
    if (options.method === "PUT") throw new Error("lost");
    if (url.startsWith("/api/manual-invoice-due?")) return new Promise((resolve) => { finishDue = resolve; });
    return new Promise(() => {});
  };
  const isolated = testContext({document, URLSearchParams, TextEncoder, localStorage, navigator, fetch, crypto: {randomUUID: () => key, subtle: webcrypto.subtle}});
  const {load, write} = vm.runInContext(sourceWithLedger(owner) + `\n;invoiceOwnerToken = '${owner}'; ({load: loadInvoiceDue, write: writeFinance})`, isolated);
  const pending = load("2024-02");
  await new Promise((resolve) => setImmediate(resolve));
  await write("CARD", null, {name: "synthetic"});
  finishDue({ok: true, json: async () => ({month: "2024-02", currency: "BRL", ownerToken: testOwnerToken, invoices: []})}); await pending;
  assert.equal(document.getElementById("invoice-due-list").children.length, 0);
  assert.match(document.getElementById("invoice-due-status").textContent, /não confirmadas/);
  assert.equal(document.getElementById("due-count").textContent, "A confirmar");
  assert.equal(document.getElementById("invoice-due-summary").textContent, "");
});

test("due report response after logout cannot alter the new session", async () => {
  const controls = new Map(); let finish;
  function element() { return {value: "", hidden: false, listeners: {}, children: [], textContent: "", addEventListener(type, handler) { this.listeners[type] = handler; }, replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); }, setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}}; }
  const document = {getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); }, createElement() { return element(); }};
  const fetch = async (url) => url.startsWith("/api/manual-invoice-due?") ? new Promise((resolve) => { finish = resolve; }) : new Promise(() => {});
  const isolated = testContext({document, URLSearchParams, localStorage: {getItem: () => null}, fetch});
  const app = vm.runInContext(sourceWithLedger(testOwnerToken) + "\n;invoiceOwnerToken = 'owner'; ({load: loadInvoiceDue, logout: showLogin})", isolated);
  const pending = app.load("2024-02"); await new Promise((resolve) => setImmediate(resolve));
  app.logout(); document.getElementById("invoice-due-status").textContent = "new session";
  finish({ok: true, json: async () => ({month: "2024-02", currency: "BRL", ownerToken: testOwnerToken, invoices: []})}); await pending;
  assert.equal(document.getElementById("invoice-due-status").textContent, "new session");
  assert.equal(document.getElementById("due-count").textContent, "—");
  assert.equal(document.getElementById("invoice-due-summary").textContent, "");
});

test("late due report cannot replace a newer month", async () => {
  const controls = new Map(), resolvers = new Map();
  function element() { return {value: "", hidden: false, listeners: {}, children: [], textContent: "", addEventListener(type, handler) { this.listeners[type] = handler; }, replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); }, setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}}; }
  const document = {getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); }, createElement() { return element(); }};
  const fetch = async (url) => url.startsWith("/api/manual-invoice-due?") ? new Promise((resolve) => { resolvers.set(url, resolve); }) : new Promise(() => {});
  const isolated = testContext({document, URLSearchParams, localStorage: {getItem: () => null}, fetch});
  const load = vm.runInContext(sourceWithLedger(testOwnerToken) + "\n;invoiceOwnerToken = 'owner'; loadInvoiceDue", isolated);
  const old = load("2024-02"), current = load("2024-03");
  await new Promise((resolve) => setImmediate(resolve));
  resolvers.get("/api/manual-invoice-due?month=2024-03")({ok: true, json: async () => ({month: "2024-03", currency: "BRL", ownerToken: testOwnerToken, invoices: []})}); await current;
  document.getElementById("invoice-due-status").textContent = "March ready";
  resolvers.get("/api/manual-invoice-due?month=2024-02")({ok: true, json: async () => ({month: "2024-02", currency: "BRL", ownerToken: testOwnerToken, invoices: []})}); await old;
  assert.equal(document.getElementById("invoice-due-status").textContent, "March ready");
  assert.equal(document.getElementById("due-count").textContent, "Nenhuma");
  assert.match(document.getElementById("due-detail").textContent, /registrada/);
  assert.equal(document.getElementById("invoice-due-summary").textContent, "Sem faturas registradas para somar.");
});

test("late payment response after logout preserves the pending receipt", async () => {
  const controls = new Map(), storage = new Map(); let finish;
  function element() { return {value: "", hidden: false, listeners: {}, children: [], textContent: "", addEventListener(type, handler) { this.listeners[type] = handler; }, replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); }, setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}}; }
  const document = {getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); }, createElement() { return element(); }};
  const localStorage = {getItem: (k) => storage.get(k) || null, setItem: (k, v) => storage.set(k, v), removeItem: (k) => storage.delete(k)};
  const navigator = {locks: {request: async (_name, options, callback) => (callback || options)({})}};
  const key = "00000000-0000-4000-8000-000000000001", owner = "00000000-0000-4000-8000-000000000002";
  const fetch = async (url, options = {}) => {
    if (url === "/api/csrf") return {ok: true, json: async () => ({headerName: "X-CSRF", token: "synthetic"})};
    if (options.method === "PUT") return new Promise((resolve) => { finish = resolve; });
    if (url === "/api/manual-invoices") return {ok: true, json: async () => ({currency: "BRL", ownerToken: owner, cards: [], invoices: []})};
    return new Promise(() => {});
  };
  const app = vm.runInContext(sourceWithLedger(owner) + "\n;({write: writeFinance, load: loadInvoices, logout: showLogin})", testContext({document, URLSearchParams, TextEncoder, localStorage, navigator, fetch, crypto: {randomUUID: () => key, subtle: webcrypto.subtle}}));
  await app.load();
  const pending = app.write("PAYMENT", null, {invoiceId: "invoice", transactionId: "transaction", transactionRevision: 0});
  await waitForTestCallback(() => finish);
  app.logout();
  document.getElementById("invoice-message").textContent = "new session";
  finish({ok: true, status: 204}); await pending;
  assert.match([...storage.values()][0], new RegExp(`^PAYMENT:${key}:[0-9a-f]{64}$`));
  assert.equal(document.getElementById("invoice-message").textContent, "new session");
});

test("lost payment unlink survives reload and retries the same immutable link", async () => {
  const storage = new Map(), sent = []; let first = true;
  function element() { return {value: "", hidden: false, listeners: {}, children: [], textContent: "", addEventListener(type, handler) { this.listeners[type] = handler; }, replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); }, setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}}; }
  const localStorage = {getItem: (k) => storage.get(k) || null, setItem: (k, v) => storage.set(k, v), removeItem: (k) => storage.delete(k)};
  const navigator = {locks: {request: async (_name, options, callback) => (callback || options)({})}};
  const key = "00000000-0000-4000-8000-000000000001", owner = "00000000-0000-4000-8000-000000000002";
  const fetch = async (url, options = {}) => {
    if (url === "/api/csrf") return {ok: true, json: async () => ({headerName: "X-CSRF", token: "synthetic"})};
    if (options.method === "DELETE") { sent.push(url); if (first) { first = false; throw new Error("lost"); } return {ok: true, status: 204}; }
    if (url === "/api/manual-invoices") return {ok: true, json: async () => ({currency: "BRL", ownerToken: owner, cards: [], invoices: []})};
    return new Promise(() => {});
  };
  function make() {
    const controls = new Map(), document = {getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); }, createElement() { return element(); }};
    return vm.runInContext(sourceWithLedger(owner) + "\n;({write: writeFinance, load: loadInvoices})", testContext({document, URLSearchParams, localStorage, navigator, fetch}));
  }
  let app = make(); await app.load(); await app.write("UNPAY", key);
  assert.deepEqual([...storage.values()], [`UNPAY:${key}`]);
  app = make(); await app.load(); await app.write("UNPAY", key);
  assert.deepEqual(sent, [`/api/manual-invoice-payments/${key}`, `/api/manual-invoice-payments/${key}`]);
  assert.equal(storage.size, 0);
});

test("lost payment link rejects a different transaction after reload", async () => {
  const storage = new Map(), sent = []; let first = true;
  function element() { return {value: "", hidden: false, listeners: {}, children: [], textContent: "", addEventListener(type, handler) { this.listeners[type] = handler; }, replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); }, setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}}; }
  const localStorage = {getItem: (k) => storage.get(k) || null, setItem: (k, v) => storage.set(k, v), removeItem: (k) => storage.delete(k)};
  const navigator = {locks: {request: async (_name, options, callback) => (callback || options)({})}};
  const key = "00000000-0000-4000-8000-000000000001", owner = "00000000-0000-4000-8000-000000000002";
  const fetch = async (url, options = {}) => {
    if (url === "/api/csrf") return {ok: true, json: async () => ({headerName: "X-CSRF", token: "synthetic"})};
    if (options.method === "PUT") { sent.push(url); if (first) { first = false; throw new Error("lost"); } return {ok: true, status: 204}; }
    if (url.startsWith("/api/manual-finance-operations/")) return {ok: false, status: 404};
    if (url === "/api/manual-invoices") return {ok: true, json: async () => ({currency: "BRL", ownerToken: owner, cards: [], invoices: []})};
    return new Promise(() => {});
  };
  function make() {
    const controls = new Map(), document = {getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); }, createElement() { return element(); }};
    return vm.runInContext(sourceWithLedger(owner) + "\n;({write: writeFinance, load: loadInvoices})", testContext({document, URLSearchParams, TextEncoder, localStorage, navigator, fetch, crypto: {randomUUID: () => key, subtle: webcrypto.subtle}}));
  }
  const body = {invoiceId: "synthetic-invoice", transactionId: "synthetic-payment", transactionRevision: 0};
  let app = make(); await app.load(); await app.write("PAYMENT", null, body);
  app = make(); await app.load(); await app.write("PAYMENT", null, {...body, transactionId: "other"});
  assert.equal(sent.length, 1);
  await app.write("PAYMENT", null, body);
  assert.deepEqual(sent, [`/api/manual-invoice-payments/${key}`, `/api/manual-invoice-payments/${key}`]);
});

test("card write preserves text changed while the digest is pending", async () => {
  const controls = new Map(), storage = new Map(); let release;
  function element() { return {value: "", hidden: false, listeners: {}, children: [], textContent: "", addEventListener(type, handler) { this.listeners[type] = handler; }, replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); }, setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}}; }
  const document = {getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); }, createElement() { return element(); }};
  document.getElementById("card-name").value = "Synthetic";
  document.getElementById("card-form").reset = () => { document.getElementById("card-name").value = ""; };
  const localStorage = {getItem: (k) => storage.get(k) || null, setItem: (k, v) => storage.set(k, v), removeItem: (k) => storage.delete(k)};
  const navigator = {locks: {request: async (_name, options, callback) => (callback || options)({})}};
  const key = "00000000-0000-4000-8000-000000000001", owner = "00000000-0000-4000-8000-000000000002";
  const fetch = async (url, options = {}) => {
    if (url === "/api/csrf") return {ok: true, json: async () => ({headerName: "X-CSRF", token: "synthetic"})};
    if (options.method === "PUT") return {ok: true, status: 204};
    if (url === "/api/manual-invoices") return {ok: true, json: async () => ({currency: "BRL", ownerToken: owner, cards: [], invoices: []})};
    return new Promise(() => {});
  };
  const crypto = {randomUUID: () => key, subtle: {digest: async () => new Promise((resolve) => { release = resolve; })}};
  const app = vm.runInContext(sourceWithLedger(owner) + "\n;({write: writeFinance, load: loadInvoices})", testContext({document, URLSearchParams, TextEncoder, localStorage, navigator, fetch, crypto}));
  await app.load();
  const pending = app.write("CARD", null, {name: "Synthetic"});
  await new Promise((resolve) => setImmediate(resolve));
  document.getElementById("card-name").value = "New text";
  release(new Uint8Array(32).buffer); await pending;
  assert.equal(document.getElementById("card-name").value, "New text");
});

test("invoice display distinguishes unknown total and informed zero without assuming coverage", async () => {
  const controls = new Map();
  function element() { return {value: "", hidden: false, listeners: {}, children: [], textContent: "", addEventListener(type, handler) { this.listeners[type] = handler; }, replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); }, setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}}; }
  const document = {getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); }, createElement() { return element(); }};
  const invoice = {id: "id", cardName: "Synthetic", periodStart: "2024-01-01", periodEnd: "2024-01-31", dueDate: "2024-02-10", totalMinor: null, items: [], payments: []};
  const fetch = async (url) => url === "/api/manual-invoices" ? {ok: true, json: async () => ({currency: "BRL", ownerToken: "00000000-0000-4000-8000-000000000002", cards: [], invoices: [invoice, {...invoice, id: "id2", totalMinor: 0}]})} : new Promise(() => {});
  const localStorage = {getItem: () => null};
  const load = vm.runInContext(sourceWithLedger("00000000-0000-4000-8000-000000000002") + "\n;loadInvoices", testContext({document, URLSearchParams, localStorage, fetch}));
  await load();
  const rows = document.getElementById("invoice-list").children;
  assert.match(rows[0].children[0].textContent, /valor desconhecido.*cobertura e quitação desconhecidas/);
  assert.match(rows[1].children[0].textContent, /valor informado R\$ 0,00.*cobertura e quitação desconhecidas/);
});

test("multiple invoice payments stay individually visible without claiming settlement", async () => {
  const controls = new Map();
  function element() { return {value: "", hidden: false, listeners: {}, children: [], textContent: "", addEventListener(type, handler) { this.listeners[type] = handler; }, replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); }, setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}}; }
  const document = {getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); }, createElement() { return element(); }};
  const payments = [{id: "one", description: "Partial one", date: "2024-02-10", amountMinor: 30}, {id: "two", description: "Partial two", date: "2024-02-11", amountMinor: 70}];
  const invoice = {id: "id", cardName: "Synthetic", periodStart: "2024-01-01", periodEnd: "2024-01-31", dueDate: "2024-02-10", totalMinor: 100, items: [], payments};
  const fetch = async (url) => url === "/api/manual-invoices" ? {ok: true, json: async () => ({currency: "BRL", ownerToken: "00000000-0000-4000-8000-000000000002", cards: [], invoices: [invoice]})} : new Promise(() => {});
  const load = vm.runInContext(sourceWithLedger("00000000-0000-4000-8000-000000000002") + "\n;loadInvoices", testContext({document, URLSearchParams, localStorage: {getItem: () => null}, fetch}));
  await load();
  const children = document.getElementById("invoice-list").children[0].children;
  assert.match(children[0].textContent, /quitação desconhecidas/);
  assert.match(children[1].textContent, /Partial one.*R\$ 0,30/);
  assert.match(children[3].textContent, /Partial two.*R\$ 0,70/);
});

for (const changed of [false, true]) test(`confirmed card creation ${changed ? "preserves changed form" : "clears unchanged form"}`, async () => {
  const controls = new Map(), storage = new Map(); let created = false;
  function element() { return {value: "", hidden: false, listeners: {}, children: [], textContent: "", addEventListener(type, handler) { this.listeners[type] = handler; }, replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); }, setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}}; }
  const document = {getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); }, createElement() { return element(); }};
  document.getElementById("card-name").value = "Synthetic card";
  document.getElementById("card-form").reset = () => { document.getElementById("card-name").value = ""; };
  const localStorage = {getItem: (k) => storage.get(k) || null, setItem: (k, v) => storage.set(k, v), removeItem: (k) => storage.delete(k)};
  const navigator = {locks: {request: async (_name, options, callback) => (callback || options)({})}};
  const key = "00000000-0000-4000-8000-000000000001", owner = "00000000-0000-4000-8000-000000000002";
  const fetch = async (url, options = {}) => {
    if (url === "/api/csrf") return {ok: true, json: async () => ({headerName: "X-CSRF", token: "synthetic"})};
    if (options.method === "PUT") { created = true; throw new Error("lost"); }
    if (url.startsWith("/api/manual-finance-operations/")) return {ok: true, status: 200, json: async () => ({status: "CARD"})};
    if (url === "/api/manual-invoices") return {ok: true, json: async () => ({currency: "BRL", ownerToken: owner, cards: created ? [{id: key, name: "Synthetic card"}] : [], invoices: []})};
    return new Promise(() => {});
  };
  const app = vm.runInContext(sourceWithLedger(owner) + "\n;({write: writeFinance, load: loadInvoices})", testContext({document, URLSearchParams, TextEncoder, localStorage, navigator, fetch, crypto: {randomUUID: () => key, subtle: webcrypto.subtle}}));
  await app.load(); await app.write("CARD", null, {name: "Synthetic card"});
  if (changed) document.getElementById("card-name").value = "New card";
  await app.load();
  assert.equal(document.getElementById("card-name").value, changed ? "New card" : "");
  assert.match(document.getElementById("invoice-message").textContent, /Cartão anterior confirmado/);
});

test("invoice operation survives reload and rejects different payload", async () => {
  const storage = new Map(), sent = []; let first = true;
  function element() { return {value: "", hidden: false, listeners: {}, children: [], textContent: "", addEventListener(type, handler) { this.listeners[type] = handler; }, replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); }, setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}}; }
  const localStorage = {getItem: (k) => storage.get(k) || null, setItem: (k, v) => storage.set(k, v), removeItem: (k) => storage.delete(k)};
  const navigator = {locks: {request: async (_name, options, callback) => (callback || options)({})}};
  const key = "00000000-0000-4000-8000-000000000001", owner = "00000000-0000-4000-8000-000000000002";
  const fetch = async (url, options = {}) => {
    if (url === "/api/csrf") return {ok: true, json: async () => ({headerName: "X-CSRF", token: "synthetic"})};
    if (options.method === "PUT") { sent.push(url); if (first) { first = false; throw new Error("lost"); } return {ok: true, status: 204}; }
    if (url.startsWith("/api/manual-finance-operations/")) return {ok: false, status: 404};
    if (url === "/api/manual-invoices") return {ok: true, json: async () => ({currency: "BRL", ownerToken: owner, cards: [], invoices: []})};
    return new Promise(() => {});
  };
  function make() {
    const controls = new Map(), document = {getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); }, createElement() { return element(); }};
    return vm.runInContext(sourceWithLedger(owner) + "\n;({write: writeFinance, load: loadInvoices})", testContext({document, URLSearchParams, TextEncoder, localStorage, navigator, fetch, crypto: {randomUUID: () => key, subtle: webcrypto.subtle}}));
  }
  const body = {cardId: "synthetic-card", periodStart: "2024-01-01", periodEnd: "2024-01-31", dueDate: "2024-02-10", totalMinor: 0};
  let app = make(); await app.load(); await app.write("INVOICE", null, body);
  assert.match([...storage.values()][0], new RegExp(`^INVOICE:${key}:[0-9a-f]{64}$`));
  app = make(); await app.load(); await app.write("INVOICE", null, {...body, totalMinor: 1});
  assert.equal(sent.length, 1);
  app = make(); await app.load(); await app.write("INVOICE", null, body);
  assert.deepEqual(sent, [`/api/manual-invoices/${key}`, `/api/manual-invoices/${key}`]);
  assert.equal(storage.size, 0);
});

async function financeDraftPanel(kind, {lost = false, rejected = false, foreign = false} = {}) {
  const plan = kind === "installment";
  const cards = ["Principal", "Outro"].map((name, i) => ({id:"card-" + i, name}));
  const formValues = {
    card: {"card-name":"Cartão fictício"},
    invoice: {"invoice-card":cards[0].id, "invoice-start":"2026-10-01", "invoice-end":"2026-10-31",
      "invoice-due":"2026-11-08", "invoice-total":"1,00"},
    installment: {"installment-name":"Plano fictício", "installment-total":"1,00",
      "installment-count":"1", "installment-date":"2026-10-01"}
  }[kind];
  let release, requestId, resets = 0;
  const ids = [];
  const writes = [];
  const navigator = {locks:{request:async (_name, options, callback) => {
    if (callback) await new Promise(resolve => { release = resolve; });
    return (callback || options)({});
  }}};
  const {app, document, storage} = ledgerSessionApp(async (url, options) => {
    if (options.method === "POST" || options.method === "PUT") {
      writes.push(JSON.parse(options.body));
      requestId = plan ? options.headers["Idempotency-Key"] : url.split("/").at(-1);
      ids.push(requestId);
      if (lost && writes.length === 1) throw new Error("lost response");
      return rejected ? {ok:false, status:400} : {ok:true, status:204};
    }
    const ok = body => ({ok:true, json:async () => body});
    if (url === "/api/installment-plans") {
      const firstDate = formValues["installment-date"];
      const saved = {id:"plan", requestId, name:"Plano fictício", count:1, totalMinor:100, active:true, revision:0,
        firstDate, parts:[{number:1, amountMinor:100, referenceDate:firstDate, transactionId:null, linkId:null}]};
      return ok({ownerToken:testOwnerToken, currency:"BRL", plans:requestId && !rejected ? [saved] : []});
    }
    if (url === "/api/manual-invoices") return ok({ownerToken:testOwnerToken, currency:"BRL", cards, invoices:[]});
    if (url === "/api/manual-finance-operations/" + requestId) return ok({status:kind.toUpperCase()});
    return {ok:false, status:404};
  }, new Map(), {navigator});
  const get = id => document.getElementById(id);
  const form = get(kind + "-form");
  form.reset = () => {
    for (const id of Object.keys(formValues)) get(id).value = "";
    resets++;
  };
  const refresh = plan ? app.installments : app.invoices;
  await refresh();
  for (const [id, value] of Object.entries(formValues)) get(id).value = value;
  if (foreign) {
    storage.set("gastos-installment-pending:" + testOwnerToken, "00000000-0000-4000-8000-000000000059");
    get("installment-name").value = "Outro plano";
  }
  const submit = () => form.listeners.submit({preventDefault() {}});
  const done = submit();
  await waitForTestCallback(() => release);
  const finish = async (reload = true) => {
    release();
    await done;
    if (lost && writes.length) {
      assert.equal(storage.size, 1);
      assert.doesNotMatch([...storage.values()].join(""), /fictício|2026-|1,00|card-0/);
      if (reload) await refresh();
    }
  };
  const retry = async () => {
    release = null;
    const again = submit();
    await waitForTestCallback(() => release);
    release();
    await again;
  };
  return {get, storage, writes, ids, finish, retry, refresh, resets:() => resets, logout:app.logout};
}

for (const [kind, field, intermediate] of [
  ["card", "card-name", ""], ["invoice", "invoice-card", "card-1"],
  ["invoice", "invoice-total", "1,0"], ["installment", "installment-total", "1,0"]
]) {
  for (const step of ["confirmation", "receipt", "retry"]) {
    test("finance draft preserves a retyped " + field + " on " + step, async () => {
      const panel = await financeDraftPanel(kind, {lost:step !== "confirmation"});
      if (step !== "confirmation") await panel.finish(false);
      const input = panel.get(field);
      const original = input.value;
      assert.equal(input.disabled, false);
      for (const value of [intermediate, original]) {
        input.value = value;
        panel.get(kind + "-form").listeners.input?.({target:input});
      }
      if (step === "confirmation") await panel.finish();
      else if (step === "receipt") await panel.refresh();
      else await panel.retry();
      assert.equal(input.value, original);
      assert.equal(panel.resets(), 0);
      assert.equal(panel.storage.size, 0);
      assert.equal(panel.writes.length, step === "retry" ? 2 : 1);
      assert.equal(new Set(panel.ids).size, 1);
    });
  }
}

test("a different finance form's input and a blur do not keep an unchanged draft", async () => {
  const panel = await financeDraftPanel("invoice", {lost:true});
  await panel.finish(false);
  panel.get("card-name").value = "Outro cartão";
  panel.get("card-form").listeners.input?.({target:panel.get("card-name")});
  panel.get("invoice-form").listeners.change?.({target:panel.get("invoice-total")});
  await panel.refresh();
  assert.equal(panel.resets(), 1);
  assert.equal(panel.get("card-name").value, "Outro cartão");
  assert.equal(panel.storage.size, 0);
});

test("finance draft cannot be cleared by the plan from a different tab with the same pending key", async () => {
  const panel = await financeDraftPanel("installment", {lost:true, foreign:true});
  await panel.finish();
  assert.equal(panel.storage.size, 0);
  assert.equal(panel.writes.length, 1);
  assert.equal(panel.writes[0].name, "Outro plano");
  assert.equal(panel.get("installment-name").value, "Outro plano");
  assert.equal(panel.resets(), 0);
});

for (const [field, value, outcome = "lost"] of [
  ["name", "Outro plano"], ["totalMinor", 101], ["count", 2], ["firstDate", "2026-10-02"],
  ["name", "Outro plano", "confirmed"], ["name", "Outro plano", "replaced"], ["name", "Outro plano", "conflict"]
]) {
  test("installment receipt keeps the originating draft when the other tab changed " + field + " · " + outcome, async () => {
    const storage = new Map(), posts = [];
    let saved;
    const tab = () => ledgerSessionApp(async (url, options) => {
      if (url !== "/api/installment-plans") return {ok:false, status:404};
      if (options.method !== "POST") return {ok:true, json:async () => ({
        ownerToken:testOwnerToken, currency:"BRL", plans:saved ? [saved] : []
      })};
      const requestId = options.headers["Idempotency-Key"];
      posts.push(requestId);
      if (posts.length === 1 || (posts.length === 3 && outcome === "replaced")) throw new Error("never reached server");
      if (posts.length === 3) return {ok:false, status:409};
      const plan = JSON.parse(options.body);
      saved = {...plan, id:"plan", requestId, active:true, revision:0,
        parts:Array.from({length:plan.count}, (_, i) => ({number:i + 1, amountMinor:plan.totalMinor / plan.count,
          referenceDate:i ? "2026-11-01" : plan.firstDate}))};
      if (outcome === "confirmed" || outcome === "replaced") return {ok:true, status:201};
      throw new Error("lost reply");
    }, storage, {crypto:webcrypto});
    const a = tab(), b = tab();
    const get = name => a.document.getElementById("installment-" + name);
    const x = {name:"Plano original", totalMinor:100, count:1, firstDate:"2026-10-01"};
    const fields = {name:x.name, total:"1,00", count:"1", date:x.firstDate};
    for (const [name, value] of Object.entries(fields)) get(name).value = value;
    get("form").reset = () => { for (const name of Object.keys(fields)) get(name).value = ""; };
    await a.app.installments();
    await get("form").listeners.submit({preventDefault() {}});
    await b.app.installments();
    await b.app.purchase({...x, [field]:value});
    assert.equal(posts.length, 2);
    assert.equal(posts[0], posts[1]);
    const confirmed = outcome === "confirmed" || outcome === "replaced";
    assert.deepEqual([...storage.values()], confirmed ? [] : [posts[0]]);
    if (outcome === "replaced") {
      await b.app.purchase({...x, name:"Compra seguinte"});
      assert.notEqual(posts[2], posts[0]);
      assert.deepEqual([...storage.values()], [posts[2]]);
    }
    if (outcome === "conflict") {
      await get("form").listeners.submit({preventDefault() {}});
      assert.equal(posts[2], posts[0]);
      assert.match(get("message").textContent, /não correspondem/);
      assert.deepEqual([...storage.values()], [posts[0]]);
    }
    const count = posts.length;
    await a.app.installments();
    assert.deepEqual([...storage.values()], outcome === "replaced" ? [posts[2]] : []);
    for (const [name, value] of Object.entries(fields)) assert.equal(get(name).value, value);
    assert.match(get("message").textContent, /diferente|diverg/);
    if (outcome === "replaced") assert.match(get("message").textContent, /outra compra pendente/);
    assert.equal(posts.length, count);
  });
}

for (const [kind, original, changed] of [
  ["CARD", {name:"Principal"}, {name:"Outro"}],
  ["INVOICE", {cardId:"cartao", periodStart:"2026-10-01", periodEnd:"2026-10-31", dueDate:"2026-11-10", totalMinor:100}, {totalMinor:101}]
]) test("another tab cannot submit different data under the same reservation for " + kind, async () => {
  const storage = new Map(), puts = [];
  const tab = () => ledgerSessionApp(async (url, options) => {
    if (options.method === "PUT") { puts.push(url); throw new Error("never reached server"); }
    return {ok:false, status:404};
  }, storage);
  const a = tab(), b = tab();
  for (const panel of [a, b]) panel.app.session(testOwnerToken);
  await a.app.finance(kind, null, original);
  const first = [...storage];
  await b.app.finance(kind, null, {...original, ...changed});
  assert.equal(puts.length, 1);
  assert.equal(first.length, 1);
  assert.deepEqual([...storage], first);
  assert.match(b.document.getElementById("invoice-message").textContent, /mesmos dados/);
});

for (const [kind, field, value] of [["card", "card-name", "Cartão fictício "],
    ["invoice", "invoice-total", "1,0"], ["installment", "installment-total", "1,0"]]) {
  test("finance draft preserves raw " + field + " when repeating the original operation", async () => {
    const panel = await financeDraftPanel(kind, {lost:true});
    await panel.finish(false);
    panel.get(field).value = value;
    await panel.retry();
    assert.equal(panel.writes.length, 2);
    assert.deepEqual(panel.writes[0], panel.writes[1]);
    assert.equal(panel.ids[0], panel.ids[1]);
    assert.equal(panel.storage.size, 0);
    assert.equal(panel.get(field).value, value);
    assert.equal(panel.resets(), 0);
  });
}

for (const lost of [false, true]) {
  for (const [kind, field, value] of [
    ["card", "card-name", "Cartão fictício "], ["invoice", "invoice-total", "1,0"],
    ["invoice", "invoice-card", "card-1"], ["invoice", "invoice-due", ""],
    ["installment", "installment-name", "Plano fictício "], ["installment", "installment-total", "1,0"],
    ["installment", "installment-date", ""], ["installment", "installment-count", "2"]
  ]) {
    test("finance draft keeps " + field + " on " + (lost ? "recovery" : "confirmation"), async () => {
      const panel = await financeDraftPanel(kind, {lost});
      assert.equal(panel.get(field).disabled, false);
      panel.get(field).value = value;
      await panel.finish();
      assert.equal(panel.writes.length, 1);
      assert.equal(panel.storage.size, 0);
      assert.equal(panel.resets(), 0);
      assert.equal(panel.get(field).value, value);
    });
  }

  for (const kind of ["card", "invoice", "installment"]) {
    test("finance draft clears only unchanged " + kind + " on " + (lost ? "recovery" : "confirmation"), async () => {
      const panel = await financeDraftPanel(kind, {lost});
      await panel.finish();
      assert.equal(panel.resets(), 1);
      assert.equal(panel.storage.size, 0);
      assert.equal(panel.writes.length, 1);
    });
  }
}

for (const kind of ["card", "invoice", "installment"]) {
  test("finance draft keeps the form after a rejected " + kind, async () => {
    const panel = await financeDraftPanel(kind, {rejected:true});
    await panel.finish();
    assert.equal(panel.writes.length, 1);
    assert.equal(panel.storage.size, 0);
    assert.equal(panel.resets(), 0);
  });

  test("finance draft never sends " + kind + " after leaving the session", async () => {
    const panel = await financeDraftPanel(kind);
    panel.logout();
    await panel.finish();
    assert.equal(panel.writes.length, 0);
    assert.equal(panel.storage.size, 0);
  });
}

async function installmentSelection({samePlan = false, free = true, missingId = false, storage = new Map(), lost = false} = {}) {
  const purchase = {id:"00000000-0000-4000-8000-000000000051", amountMinor:100, date:"2026-12-01",
    description:"Compra fictícia", kind:"CARD_PURCHASE", status:"CONFIRMED", revision:1};
  const available = {...purchase, id:"00000000-0000-4000-8000-000000000052", revision:19};
  const transactions = [purchase, {...purchase, id:"outra", amountMinor:101}, {...purchase, id:"direta", kind:"EXPENSE"}];
  if (free) transactions.push(available);
  const part = {number:1, amountMinor:100, referenceDate:purchase.date, linkId:null, transactionId:null};
  const linked = {...part, number:samePlan ? 2 : 1, linkId:"00000000-0000-4000-8000-000000000053",
    transactionId:missingId ? null : purchase.id, transactionDescription:purchase.description, transactionDate:purchase.date};
  const plan = {id:"plano", requestId:"pedido", name:"Primeiro", count:samePlan ? 2 : 1, totalMinor:samePlan ? 200 : 100,
    firstDate:part.referenceDate, active:true, revision:0, parts:samePlan ? [part, linked] : [part]};
  const plans = samePlan ? [plan] : [plan, {...plan, id:"posterior", requestId:"outro", name:"Segundo", parts:[linked]}];
  const writes = [];
  const {app, document} = ledgerSessionApp(async (url, options) => {
    if (url === "/api/installment-plans") return {ok:true, json:async () => ({ownerToken:testOwnerToken, currency:"BRL", plans})};
    if (url.startsWith("/api/installment-links/") && options.method === "PUT") {
      writes.push({url, body:JSON.parse(options.body)});
      if (lost) throw new Error("lost");
      return {ok:true, status:204};
    }
    if (url === "/api/installment-links/" + linked.linkId && options.method === "DELETE") {
      linked.linkId = linked.transactionId = null;
      return {ok:true, status:204};
    }
    return {ok:false, status:404};
  }, storage, {monthResponse:async () => ({ok:true, json:async () => ({
    month:"2026-12", currency:"BRL", ownerToken:testOwnerToken, expensesMinor:free ? 401 : 301, incomeMinor:0,
    transactions, refunds:[], expensesByCategory:[], budgets:[]
  })})});
  const get = name => document.getElementById("installment-" + name);
  await app.month();
  await app.installments();
  const row = (index = 0) => get("list").children[index].children;
  const options = () => row()[1].children.map(option => option.value);
  return {get, row, options, writes, storage, purchase, available};
}

for (const samePlan of [false, true]) {
  test("installment excludes a purchase linked later in " + (samePlan ? "the same plan" : "another plan"), async () => {
    const panel = await installmentSelection({samePlan});
    assert.deepEqual(panel.options(), ["", panel.available.id]);
    const [, select, link] = panel.row();
    assert.equal(select.disabled, false);
    assert.equal(link.disabled, false);
    select.value = panel.available.id;
    link.listeners.click();
    await waitForTestCallback(() => panel.writes.length === 1);
    assert.deepEqual(panel.writes[0].body, {planId:"plano", partNumber:1,
      transactionId:panel.available.id, transactionRevision:19});
  });
}

test("installment disables an empty choice and offers the purchase after unlinking", async () => {
  const panel = await installmentSelection({free:false});
  const [, select, link] = panel.row();
  assert.deepEqual(panel.options(), [""]);
  assert.match(select.children[0].textContent, /nenhuma compra livre/i);
  assert.equal(select.disabled, true);
  assert.equal(link.disabled, true);
  await panel.row(1)[1].listeners.click();
  assert.deepEqual(panel.options(), ["", panel.purchase.id]);
  assert.equal(panel.row()[1].disabled, false);
  assert.equal(panel.row()[2].disabled, false);
  assert.equal(panel.storage.size, 0);
});

test("installment rejects an occupied part with no transaction identity", async () => {
  const panel = await installmentSelection({missingId:true});
  assert.equal(panel.get("list").children.length, 0);
  assert.match(panel.get("status").textContent, /indisponíveis/);
});

test("installment retry still offers the free purchase with the original key", async () => {
  const first = await installmentSelection({lost:true});
  first.row()[1].value = first.available.id;
  first.row()[2].listeners.click();
  await waitForTestCallback(() => first.get("message").textContent.includes("não confirmado"));
  assert.equal(first.storage.size, 1);
  const retry = await installmentSelection({storage:first.storage});
  assert.match(retry.row()[0].textContent, /estado não confirmado/);
  assert.equal(retry.get("abort").hidden, false);
  assert.deepEqual(retry.options(), ["", retry.available.id]);
  retry.row()[1].value = retry.available.id;
  retry.row()[2].listeners.click();
  await waitForTestCallback(() => retry.writes.length === 1 && retry.storage.size === 0);
  assert.deepEqual(retry.writes[0], first.writes[0]);
});

test("lost installment link reuses opaque operation after reload", async () => {
  const storage = new Map(), paths = []; let first = true;
  function element() { return {value: "", hidden: false, listeners: {}, children: [], textContent: "", addEventListener(type, handler) { this.listeners[type] = handler; }, replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); }, setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}}; }
  const localStorage = {getItem: (k) => storage.get(k) || null, setItem: (k, v) => storage.set(k, v), removeItem: (k) => storage.delete(k)};
  const navigator = {locks: {request: async (_name, options, callback) => (callback || options)({})}};
  const key = "00000000-0000-4000-8000-000000000001", owner = "00000000-0000-4000-8000-000000000002";
  const fetch = async (url, options = {}) => {
    if (url === "/api/csrf") return {ok: true, json: async () => ({headerName: "X-CSRF", token: "synthetic"})};
    if (options.method === "PUT") { paths.push(url); if (first) { first = false; throw new Error("lost"); } return {ok: true, status: 204}; }
    if (url.startsWith("/api/installment-links/")) return {ok: false, status: 404};
    if (url === "/api/installment-plans") return {ok: true, json: async () => ({currency: "BRL", ownerToken: owner, plans: []})};
    return new Promise(() => {});
  };
  function make() {
    const controls = new Map(); const document = {getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); }, createElement() { return element(); }};
    return vm.runInContext(sourceWithLedger(owner) + "\n;({write: writeInstallmentLink, load: loadInstallments})", testContext({document, URLSearchParams, TextEncoder, localStorage, navigator, fetch, crypto: {randomUUID: () => key, subtle: webcrypto.subtle}}));
  }
  const body = {planId: "synthetic-plan", partNumber: 1, transactionId: "synthetic-transaction", transactionRevision: 0};
  let app = make(); await app.load(); await app.write("PUT", null, body);
  assert.match([...storage.values()][0], new RegExp(`^PUT:${key}:[0-9a-f]{64}$`));
  app = make(); await app.load(); await app.write("PUT", null, {...body, transactionId: "different-transaction"});
  assert.equal(paths.length, 1);
  app = make(); await app.load(); await app.write("PUT", null, body);
  assert.deepEqual(paths, [`/api/installment-links/${key}`, `/api/installment-links/${key}`]);
  assert.equal(storage.size, 0);
});

test("a pending link is not displayed as a confirmed or projected state", async () => {
  const controls = new Map(), owner = "00000000-0000-4000-8000-000000000002", key = "00000000-0000-4000-8000-000000000001";
  const storage = new Map([[`gastos-installment-link:${owner}`, `PUT:${key}:${"a".repeat(64)}`]]);
  function element() { return {value: "", hidden: false, listeners: {}, children: [], textContent: "", addEventListener(type, handler) { this.listeners[type] = handler; }, replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); }, setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}}; }
  const document = {getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); }, createElement() { return element(); }};
  const localStorage = {getItem: (k) => storage.get(k) || null, setItem: (k, v) => storage.set(k, v), removeItem: (k) => storage.delete(k)};
  const plan = {id: "id", requestId: "req", name: "Synthetic", totalMinor: 100, count: 1, firstDate: "2024-01-31", active: true, revision: 0, parts: [{number: 1, amountMinor: 100, referenceDate: "2024-01-31", linkId: null}]};
  const fetch = async (url) => {
    if (url === "/api/installment-plans") return {ok: true, json: async () => ({currency: "BRL", ownerToken: owner, plans: [plan]})};
    if (url.startsWith("/api/installment-links/")) return {ok: false, status: 404};
    return new Promise(() => {});
  };
  const load = vm.runInContext(sourceWithLedger(owner) + "\n;loadInstallments", testContext({document, URLSearchParams, localStorage, fetch}));
  await load();
  assert.match(document.getElementById("installment-list").children[0].children[0].textContent, /estado não confirmado/);
});

test("a canceled pending link is resolved by its durable receipt", async () => {
  const controls = new Map(), owner = "00000000-0000-4000-8000-000000000002", key = "00000000-0000-4000-8000-000000000001";
  const storage = new Map([[`gastos-installment-link:${owner}`, `PUT:${key}:${"a".repeat(64)}`]]);
  function element() { return {value: "", hidden: false, listeners: {}, children: [], textContent: "", addEventListener(type, handler) { this.listeners[type] = handler; }, replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); }, setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}}; }
  const document = {getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); }, createElement() { return element(); }};
  const localStorage = {getItem: (k) => storage.get(k) || null, setItem: (k, v) => storage.set(k, v), removeItem: (k) => storage.delete(k)};
  const navigator = {locks: {request: async (_name, options, callback) => (callback || options)({})}};
  const fetch = async (url) => {
    if (url === "/api/installment-plans") return {ok: true, json: async () => ({currency: "BRL", ownerToken: owner, plans: []})};
    if (url.startsWith("/api/installment-links/")) return {ok: true, status: 200, json: async () => ({active: false, canceled: true})};
    return new Promise(() => {});
  };
  const load = vm.runInContext(sourceWithLedger(owner) + "\n;loadInstallments", testContext({document, URLSearchParams, localStorage, navigator, fetch}));
  await load();
  assert.equal(storage.size, 0);
  assert.equal(document.getElementById("installment-abort").hidden, true);
});

for (const changed of [false, true]) test(`lost installment creation ${changed ? "preserves new input" : "clears confirmed input"}`, async () => {
  const controls = new Map();
  function element() {
    return {value: "", hidden: false, listeners: {}, children: [], textContent: "", addEventListener(type, handler) { this.listeners[type] = handler; },
      replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); },
      setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}};
  }
  const fakeDocument = {getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); }, createElement() { return element(); }};
  const fields = {"installment-name": "Compra", "installment-total": "1,00", "installment-count": "3", "installment-date": "2024-01-31"};
  for (const [id, value] of Object.entries(fields)) fakeDocument.getElementById(id).value = value;
  fakeDocument.getElementById("installment-form").reset = () => { for (const id of Object.keys(fields)) fakeDocument.getElementById(id).value = ""; };
  const key = "00000000-0000-4000-8000-000000000001", owner = "00000000-0000-4000-8000-000000000002";
  let created = false;
  const storage = new Map();
  const localStorage = {getItem: (k) => storage.get(k) || null, setItem: (k, v) => storage.set(k, v), removeItem: (k) => storage.delete(k)};
  const plan = {id: "id", requestId: key, name: "Compra", totalMinor: 100, count: 3, firstDate: "2024-01-31", active: true, revision: 0,
    parts: [{number: 1, amountMinor: 34, referenceDate: "2024-01-31"}, {number: 2, amountMinor: 33, referenceDate: "2024-02-29"}, {number: 3, amountMinor: 33, referenceDate: "2024-03-31"}]};
  const fakeFetch = async (url, options = {}) => {
    if (url === "/api/csrf") return {ok: true, json: async () => ({headerName: "X-CSRF", token: "synthetic"})};
    if (options.method === "POST") { created = true; throw new Error("synthetic lost response"); }
    if (url === "/api/installment-plans") return {ok: true, json: async () => ({currency: "BRL", ownerToken: owner, plans: created ? [plan] : []})};
    return new Promise(() => {});
  };
  const navigator = {locks: {request: async (_name, options, callback) => (callback || options)({})}};
  const isolated = testContext({document: fakeDocument, URLSearchParams, localStorage, navigator, fetch: fakeFetch, crypto: {randomUUID: () => key}});
  const {write, load} = vm.runInContext(sourceWithLedger(owner) + "\n;({write: writeInstallment, load: loadInstallments})", isolated);
  await load();
  await write({name: "Compra", totalMinor: 100, count: 3, firstDate: "2024-01-31"});
  if (changed) fakeDocument.getElementById("installment-name").value = "Outro nome";
  await load();
  assert.equal(fakeDocument.getElementById("installment-name").value, changed ? "Outro nome" : "");
  assert.match(fakeDocument.getElementById("installment-list").children[0].children[0].textContent, /2\/3: R\$ 0,33 em 29\/02\/2024/);
});

test("installment creation reuses its opaque key after reload without storing financial data", async () => {
  const controls = new Map(), storage = new Map(), sentKeys = [];
  function element() { return {value: "", hidden: false, listeners: {}, children: [], textContent: "", addEventListener(type, handler) { this.listeners[type] = handler; }, replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); }, setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}}; }
  const fakeDocument = {getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); }, createElement() { return element(); }};
  const owner = "00000000-0000-4000-8000-000000000002", key = "00000000-0000-4000-8000-000000000001";
  const localStorage = {getItem: (k) => storage.get(k) || null, setItem: (k, v) => storage.set(k, v), removeItem: (k) => storage.delete(k)};
  const fakeFetch = async (url, options = {}) => {
    if (url === "/api/csrf") return {ok: true, json: async () => ({headerName: "X-CSRF", token: "synthetic"})};
    if (options.method === "POST") { sentKeys.push(options.headers["Idempotency-Key"]); throw new Error("lost"); }
    if (url === "/api/installment-plans") return {ok: true, json: async () => ({currency: "BRL", ownerToken: owner, plans: []})};
    return new Promise(() => {});
  };
  const navigator = {locks: {request: async (_name, options, callback) => (callback || options)({})}};
  const make = () => vm.runInContext(sourceWithLedger(owner) + "\n;({write: writeInstallment, load: loadInstallments})", testContext({document: fakeDocument, URLSearchParams, localStorage, navigator, fetch: fakeFetch, crypto: {randomUUID: () => key}}));
  let app = make(); await app.load();
  const payload = {name: "Synthetic purchase", totalMinor: 123, count: 3, firstDate: "2024-01-31"};
  await app.write(payload);
  assert.deepEqual([...storage.values()], [key]);
  app = make(); await app.load(); await app.write(payload);
  assert.deepEqual(sentKeys, [key, key]);
});

test("two tabs cannot send installment creations at the same time", async () => {
  const storage = new Map(); let locked = false, rejectWrite, posts = 0;
  function element() { return {value: "", hidden: false, listeners: {}, children: [], textContent: "", addEventListener(type, handler) { this.listeners[type] = handler; }, replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); }, setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}}; }
  const localStorage = {getItem: (k) => storage.get(k) || null, setItem: (k, v) => storage.set(k, v), removeItem: (k) => storage.delete(k)};
  const navigator = {locks: {request: async (_name, options, callback) => {
    callback ||= options;
    if (locked) return callback(null);
    locked = true; try { return await callback({}); } finally { locked = false; }
  }}};
  const fakeFetch = async (url, options = {}) => {
    if (url === "/api/csrf") return {ok: true, json: async () => ({headerName: "X-CSRF", token: "synthetic"})};
    if (options.method === "POST") { posts++; return new Promise((_resolve, reject) => { rejectWrite = reject; }); }
    if (url === "/api/installment-plans") return {ok: true, json: async () => ({currency: "BRL", ownerToken: "00000000-0000-4000-8000-000000000002", plans: []})};
    return new Promise(() => {});
  };
  function make() {
    const controls = new Map();
    const document = {getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); }, createElement() { return element(); }};
    return vm.runInContext(sourceWithLedger("00000000-0000-4000-8000-000000000002") + "\n;({write: writeInstallment, load: loadInstallments})", testContext({document, URLSearchParams, localStorage, navigator, fetch: fakeFetch, crypto: {randomUUID: () => "00000000-0000-4000-8000-000000000001"}}));
  }
  const one = make(), two = make(); await one.load(); await two.load();
  const payload = {name: "Synthetic", totalMinor: 100, count: 2, firstDate: "2024-01-31"};
  const pending = one.write(payload); await new Promise((resolve) => setImmediate(resolve));
  await two.write(payload); assert.equal(posts, 1);
  rejectWrite(new Error("lost")); await pending;
});

test("a stale confirmation cannot remove another tab's newer pending key", async () => {
  const controls = new Map(), storage = new Map(); let swapOnConfirmation = false;
  function element() { return {value: "", hidden: false, listeners: {}, children: [], textContent: "", addEventListener(type, handler) { this.listeners[type] = handler; }, replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); }, setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}}; }
  const document = {getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); }, createElement() { return element(); }};
  const owner = "00000000-0000-4000-8000-000000000002", oldKey = "00000000-0000-4000-8000-000000000001", newKey = "00000000-0000-4000-8000-000000000003", storageKey = `gastos-installment-pending:${owner}`;
  const localStorage = {getItem: (k) => storage.get(k) || null, setItem: (k, v) => storage.set(k, v), removeItem: (k) => storage.delete(k)};
  const navigator = {locks: {request: async (_name, options, callback) => {
    if (!callback && swapOnConfirmation) storage.set(storageKey, newKey);
    return (callback || options)({});
  }}};
  const plan = {id: "id", requestId: oldKey, name: "Synthetic", totalMinor: 100, count: 1, firstDate: "2024-01-31", active: true, revision: 0, parts: [{number: 1, amountMinor: 100, referenceDate: "2024-01-31"}]};
  const fetch = async (url, options = {}) => {
    if (url === "/api/csrf") return {ok: true, json: async () => ({headerName: "X-CSRF", token: "synthetic"})};
    if (options.method === "POST") throw new Error("lost");
    if (url === "/api/installment-plans") return {ok: true, json: async () => ({currency: "BRL", ownerToken: owner, plans: swapOnConfirmation ? [plan] : []})};
    return new Promise(() => {});
  };
  const app = vm.runInContext(sourceWithLedger(owner) + "\n;({write: writeInstallment, load: loadInstallments})", testContext({document, URLSearchParams, localStorage, navigator, fetch, crypto: {randomUUID: () => oldKey}}));
  await app.load(); await app.write({name: "Synthetic", totalMinor: 100, count: 1, firstDate: "2024-01-31"});
  swapOnConfirmation = true; await app.load();
  assert.equal(storage.get(storageKey), newKey);
});

test("a pending key removed by another tab is not reused for a new creation", async () => {
  const controls = new Map(), storage = new Map(), keys = [];
  function element() { return {value: "", hidden: false, listeners: {}, children: [], textContent: "", addEventListener(type, handler) { this.listeners[type] = handler; }, replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); }, setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}}; }
  const document = {getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); }, createElement() { return element(); }};
  const owner = "00000000-0000-4000-8000-000000000002", ids = ["00000000-0000-4000-8000-000000000001", "00000000-0000-4000-8000-000000000003"];
  const localStorage = {getItem: (k) => storage.get(k) || null, setItem: (k, v) => storage.set(k, v), removeItem: (k) => storage.delete(k)};
  const navigator = {locks: {request: async (_name, options, callback) => (callback || options)({})}};
  const fetch = async (url, options = {}) => {
    if (url === "/api/csrf") return {ok: true, json: async () => ({headerName: "X-CSRF", token: "synthetic"})};
    if (options.method === "POST") { keys.push(options.headers["Idempotency-Key"]); throw new Error("lost"); }
    if (url === "/api/installment-plans") return {ok: true, json: async () => ({currency: "BRL", ownerToken: owner, plans: []})};
    return new Promise(() => {});
  };
  const app = vm.runInContext(sourceWithLedger(owner) + "\n;({write: writeInstallment, load: loadInstallments})", testContext({document, URLSearchParams, localStorage, navigator, fetch, crypto: {randomUUID: () => ids.shift()}}));
  await app.load(); await app.write({name: "First", totalMinor: 100, count: 1, firstDate: "2024-01-31"});
  storage.delete(`gastos-installment-pending:${owner}`);
  await app.write({name: "Second", totalMinor: 200, count: 1, firstDate: "2024-01-31"});
  assert.deepEqual(keys, ["00000000-0000-4000-8000-000000000001", "00000000-0000-4000-8000-000000000003"]);
});

test("a definitely rejected new installment creation permits correction", async () => {
  const controls = new Map(), storage = new Map(); let posts = 0;
  function element() { return {value: "", hidden: false, listeners: {}, children: [], textContent: "", addEventListener(type, handler) { this.listeners[type] = handler; }, replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); }, setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}}; }
  const document = {getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); }, createElement() { return element(); }};
  const localStorage = {getItem: (k) => storage.get(k) || null, setItem: (k, v) => storage.set(k, v), removeItem: (k) => storage.delete(k)};
  const navigator = {locks: {request: async (_name, options, callback) => (callback || options)({})}};
  const fetch = async (url, options = {}) => {
    if (url === "/api/csrf") return {ok: true, json: async () => ({headerName: "X-CSRF", token: "synthetic"})};
    if (options.method === "POST") { posts++; return {ok: false, status: 400}; }
    if (url === "/api/installment-plans") return {ok: true, json: async () => ({currency: "BRL", ownerToken: "00000000-0000-4000-8000-000000000002", plans: []})};
    return new Promise(() => {});
  };
  const app = vm.runInContext(sourceWithLedger("00000000-0000-4000-8000-000000000002") + "\n;({write: writeInstallment, load: loadInstallments, payload: installmentPayload})", testContext({document, URLSearchParams, localStorage, navigator, fetch, crypto: {randomUUID: () => "00000000-0000-4000-8000-000000000001"}}));
  await app.load();
  document.getElementById("installment-name").value = "Synthetic"; document.getElementById("installment-total").value = "1,00";
  document.getElementById("installment-count").value = "2"; document.getElementById("installment-date").value = "9998-12-31";
  assert.throws(() => app.payload(), /última parcela/);
  assert.equal(posts, 0);
  await app.write({name: "Synthetic", totalMinor: 100, count: 2, firstDate: "2024-01-31"});
  assert.equal(storage.size, 0);
  await app.write({name: "Corrected", totalMinor: 100, count: 2, firstDate: "2024-01-31"});
  assert.equal(posts, 2);
});

async function recurrencePanel(active = true, save = () => ({ok: true, status: 204})) {
  const writes = [];
  const rule = {id: "rent", requestId: "rent-key", name: "Aluguel", kind: "EXPENSE", amountMinor: 1000,
    day: 31, startMonth: "2024-01", endMonth: null, active, revision: 7, forecastDate: active ? "2026-12-31" : null};
  const {app, document} = ledgerSessionApp(async (url, options) => {
    if (url.startsWith("/api/recurrences?")) {
      return {ok: true, json: async () => ({month: "2026-12", currency: "BRL", rules: [rule]})};
    }
    if (url.startsWith("/api/recurrences")) {
      writes.push({url, method: options.method, body: JSON.parse(options.body)});
      return save();
    }
    return {ok: false, status: 503};
  });
  const get = name => document.getElementById("recurrence-" + name);
  const initial = {name: "", kind: "EXPENSE", amount: "", day: "", start: "", end: ""};
  const set = values => {
    for (const [name, value] of Object.entries(values)) get(name).value = value;
  };
  get("form").reset = () => set(initial);
  get("form").reset();
  get("cancel").hidden = true;
  const read = () => Object.fromEntries(Object.keys(initial).map(name => [name, get(name).value]));
  const refresh = () => get("refresh").listeners.click();
  await refresh();
  const action = index => get("list").children[0].children[index].listeners.click();
  return {get, set, read, initial, writes, refresh, edit: () => action(1), toggle: () => action(2),
    submit: () => get("form").listeners.submit({preventDefault() {}}), logout: app.logout};
}

const recurrenceDraft = {name: "Novo rascunho", kind: "INCOME", amount: "12,34", day: "8", start: "2026-10", end: "2027-02"};

for (const [field, value] of Object.entries(recurrenceDraft)) {
  test("editing another rule preserves the recurrence draft field " + field, async () => {
    const panel = await recurrencePanel();
    panel.set({[field]: value});
    panel.edit();
    assert.deepEqual(panel.read(), {...panel.initial, [field]: value});
    assert.match(panel.get("message").textContent, /rascunho/i);
    assert.equal(panel.get("cancel").hidden, false);
    assert.equal(panel.get("cancel").textContent, "Descartar rascunho");
    assert.deepEqual(panel.writes, []);
  });
}

for (const active of [true, false]) {
  test("toggling a rule preserves the entire creation draft, initially active=" + active, async () => {
    const panel = await recurrencePanel(active);
    panel.set(recurrenceDraft);
    await panel.toggle();
    assert.deepEqual(panel.read(), recurrenceDraft);
    assert.deepEqual(panel.writes, [{url: "/api/recurrences/rent", method: "PUT", body: {
      name: "Aluguel", kind: "EXPENSE", amountMinor: 1000, day: 31, startMonth: "2024-01",
      endMonth: null, active: !active, revision: 7
    }}]);
    assert.equal(panel.get("cancel").hidden, false);
  });
}

test("discard is explicit and the form can still edit, cancel and submit a new recurrence", async () => {
  const panel = await recurrencePanel();
  panel.set(recurrenceDraft);
  panel.get("form").listeners.input();
  assert.equal(panel.get("cancel").hidden, false);
  panel.get("cancel").listeners.click();
  assert.deepEqual(panel.read(), panel.initial);
  assert.equal(panel.get("cancel").hidden, true);
  panel.edit();
  assert.equal(panel.get("name").value, "Aluguel");
  assert.equal(panel.get("cancel").textContent, "Cancelar edição");
  panel.get("cancel").listeners.click();
  panel.set(recurrenceDraft);
  await panel.submit();
  assert.deepEqual(panel.read(), panel.initial);
  assert.equal(panel.writes.length, 1);
  assert.equal(panel.writes[0].method, "POST");
  assert.equal(panel.writes[0].body.name, recurrenceDraft.name);
  assert.equal(panel.get("cancel").hidden, true);
});

test("a failed toggle keeps the draft, and logout clears it", async () => {
  const panel = await recurrencePanel(true, () => { throw new Error("synthetic lost reply"); });
  panel.set(recurrenceDraft);
  await panel.toggle();
  assert.deepEqual(panel.read(), recurrenceDraft);
  assert.match(panel.get("message").textContent, /confirmar/);
  panel.logout();
  assert.deepEqual(panel.read(), panel.initial);
  assert.equal(panel.get("cancel").hidden, true);
});

test("a pending recurrence submission cannot be discarded or silently turned into another edit", async () => {
  const panel = await recurrencePanel(true, () => { throw new Error("synthetic lost reply"); });
  panel.set(recurrenceDraft);
  await panel.submit();
  await panel.refresh();
  panel.edit();
  panel.get("cancel").listeners.click();
  assert.deepEqual(panel.read(), recurrenceDraft);
  assert.equal(panel.get("cancel").hidden, true);
  assert.match(panel.get("message").textContent, /confirmar|confira/i);
  assert.equal(panel.writes.length, 1);
});

test("an incomplete numeric field is protected even when the browser exposes an empty value", async () => {
  const panel = await recurrencePanel();
  panel.get("day").validity = {badInput: true};
  panel.edit();
  assert.equal(panel.get("name").value, "");
  assert.match(panel.get("message").textContent, /rascunho/i);
});

test("recurrence toggle preserves an unfinished edit", async () => {
  const controls = new Map();
  function element() {
    return {value: "", hidden: false, listeners: {}, children: [], textContent: "", addEventListener(type, handler) { this.listeners[type] = handler; },
      replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); },
      setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}};
  }
  const fakeDocument = {getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); }, createElement() { return element(); }};
  const rule = {id: "synthetic", requestId: "synthetic-request", name: "Aluguel", kind: "EXPENSE", amountMinor: 1000,
    day: 31, startMonth: "2024-01", endMonth: null, active: true, revision: 0, forecastDate: "2024-02-29"};
  const isolated = testContext({document: fakeDocument, URLSearchParams,
    fetch: async (url) => url.startsWith("/api/recurrences?")
      ? ({ok: true, json: async () => ({month: "2024-02", currency: "BRL", ownerToken: testOwnerToken, rules: [rule]})})
      : new Promise(() => {})});
  const load = vm.runInContext(sourceWithLedger(testOwnerToken) + "\n;loadRecurrences", isolated);
  await load("2024-02");
  const row = fakeDocument.getElementById("recurrence-list").children[0];
  row.children[1].listeners.click();
  fakeDocument.getElementById("recurrence-name").value = "Texto ainda não salvo";
  await row.children[2].listeners.click();
  assert.equal(fakeDocument.getElementById("recurrence-name").value, "Texto ainda não salvo");
  assert.match(fakeDocument.getElementById("recurrence-message").textContent, /Salve ou cancele/);
});

for (const change of ["unchanged", "new name", "incomplete end month", "partial cents", "space after name"]) test(`confirming an uncertain recurrence creation with ${change}`, async () => {
  const controls = new Map();
  function element() {
    return {value: "", hidden: false, listeners: {}, children: [], textContent: "", addEventListener(type, handler) { this.listeners[type] = handler; },
      replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); },
      setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}};
  }
  const fakeDocument = {getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); }, createElement() { return element(); }};
  const fieldValues = {"recurrence-name": "Aluguel", "recurrence-kind": "EXPENSE", "recurrence-amount": "10,00",
    "recurrence-day": "31", "recurrence-start": "2024-01", "recurrence-end": ""};
  for (const [id, value] of Object.entries(fieldValues)) fakeDocument.getElementById(id).value = value;
  let resetCount = 0;
  fakeDocument.getElementById("recurrence-form").reset = () => {
    resetCount++;
    for (const id of Object.keys(fieldValues)) fakeDocument.getElementById(id).value = "";
  };
  const rule = {id: "synthetic", requestId: "synthetic-key", name: "Aluguel", kind: "EXPENSE", amountMinor: 1000,
    day: 31, startMonth: "2024-01", endMonth: null, active: true, revision: 0, forecastDate: "2024-02-29"};
  const fakeFetch = async (url, options = {}) => {
    if (url === "/api/csrf") return {ok: true, json: async () => ({headerName: "X-CSRF", token: "synthetic"})};
    if (options.method === "POST") throw new Error("synthetic lost response");
    if (url.startsWith("/api/recurrences?")) return {ok: true, json: async () => ({month: "2024-02", currency: "BRL", ownerToken: testOwnerToken, rules: [rule]})};
    return new Promise(() => {});
  };
  const isolated = testContext({document: fakeDocument, URLSearchParams, fetch: fakeFetch, crypto: {randomUUID: () => "synthetic-key"}});
  const {write, load} = vm.runInContext(sourceWithLedger(testOwnerToken) + "\n;({write: writeRecurrence, load: loadRecurrences})", isolated);
  await write(null, {name: "Aluguel", kind: "EXPENSE", amountMinor: 1000, day: 31, startMonth: "2024-01", endMonth: null});
  if (change === "new name") fakeDocument.getElementById("recurrence-name").value = "Outra ideia";
  if (change === "partial cents") fakeDocument.getElementById("recurrence-amount").value = "10,0";
  if (change === "space after name") fakeDocument.getElementById("recurrence-name").value = "Aluguel ";
  if (change === "incomplete end month") fakeDocument.getElementById("recurrence-end").validity = {badInput:true};
  const snapshot = Object.keys(fieldValues).map(id => fakeDocument.getElementById(id).value);
  await load("2024-02");
  assert.equal(resetCount, change === "unchanged" ? 1 : 0);
  const expected = change === "unchanged" ? snapshot.map(() => "") : snapshot;
  assert.deepEqual(Object.keys(fieldValues).map(id => fakeDocument.getElementById(id).value), expected);
  assert.equal(fakeDocument.getElementById("recurrence-cancel").hidden, change === "unchanged");
  assert.match(fakeDocument.getElementById("recurrence-message").textContent, /confirmada/);
});

test("manual balance converts zero and negative amounts without floating point", () => {
  assert.equal(parseBalance("0"), 0);
  assert.equal(parseBalance("-25,90"), -2590);
  assert.equal(parseBalance("999999999,99"), 99999999999);
  assert.equal(formatBalance(-2590), "- R$ 25,90");
  assert.equal(balanceInput(-2590), "-25,90");
  assert.throws(() => parseBalance("1,234"));
  assert.throws(() => parseBalance("-1000000000,00"));
  assert.equal(validBalanceDate("2026-02-31"), false);
  assert.equal(validBalanceDate("2024-02-29"), true);
  assert.equal(validBalanceDate("1900-02-29"), false);
  assert.equal(validBalanceDate("0000-01-01"), false);
});

test("category report renders hierarchy, uncategorized and rejects inconsistent totals", () => {
  const controls = new Map();
  function element() {
    return {value: "", hidden: false, listeners: {}, children: [], textContent: "",
      addEventListener(type, handler) { this.listeners[type] = handler; },
      replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); },
      setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}};
  }
  const fakeDocument = {
    getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); },
    createElement() { return element(); }
  };
  const isolated = testContext({document: fakeDocument, fetch: () => new Promise(() => {}), URLSearchParams});
  const render = vm.runInContext(source + "\n;renderCategoryReport", isolated);
  const groups = [
    {categoryId: "child", categoryName: "Água", parentId: "root", parentName: "Casa", amountMinor: 1200},
    {categoryId: "root", categoryName: "Casa", parentId: null, parentName: null, amountMinor: 3400},
    {categoryId: null, categoryName: null, parentId: null, parentName: null, amountMinor: 500}
  ];
  render(groups, 5100);
  const rows = fakeDocument.getElementById("category-report-list").children;
  assert.equal(rows[0].children[0].textContent, "Casa / Água");
  assert.equal(rows[1].children[0].textContent, "Casa");
  assert.equal(rows[2].children[0].textContent, "Não categorizado");
  assert.equal(rows[0].children[1].textContent, "R$ 12,00");
  assert.throws(() => render(groups, 5101));
  assert.throws(() => render([{...groups[0], amountMinor: Number.MAX_SAFE_INTEGER + 1}], 0));
});

function composedExpenses() {
  const view = monthlyAccounts();
  const {data, get} = view;
  data.transactions = ["EXPENSE", "CARD_PURCHASE", "INCOME", "INVOICE_PAYMENT", "OWN_TRANSFER", "INVESTMENT_MOVEMENT"]
    .map((kind, i) => ({id:"t"+i, kind, status:"CONFIRMED", description:"Teste", revision:0, date:"2026-12-17",
      accountId:null, categoryId:null, amountMinor:i === 0 ? 510 : i === 1 ? 1010 : 500}));
  data.incomeMinor = 500;
  const refund = {id:"r1", originalId:"old", originalDescription:"Compra", originalDate:"2026-11-13",
    originalAmountMinor:1400, originalKind:"CARD_PURCHASE", date:"2026-12-01", amountMinor:120, voided:false};
  data.refunds = [refund, {...refund, id:"r2", voided:true}];
  const values = () => ["direct","card","refunds","net"].map(field => get("composition-" + field).textContent);
  return {...view, values};
}

test("category details show only the exact category's expenses, purchases and active refunds in date order", async () => {
  const {app, get, data} = composedExpenses();
  data.transactions[0].categoryId = "parent";
  data.transactions[0].description = "Compra da categoria principal";
  data.transactions[1].categoryId = "child";
  data.transactions[1].description = "<Café>";
  data.refunds[0].categoryId = "child";
  data.refunds[0].originalDescription = "Caderno";
  data.expensesByCategory = [
    {categoryId:"child", categoryName:"Filha", parentId:"parent", parentName:"Mãe", amountMinor:890},
    {categoryId:"parent", categoryName:"Mãe", parentId:null, parentName:null, amountMinor:510}
  ];
  await app.month();
  const [child, parent] = get("category-report-list").children;
  const entries = child.children[2].children[1].children;
  assert.equal(entries.length, 2);
  assert.match(evolutionText(entries[0]), /01\/12\/2026.*Estorno.*Caderno.*- R\$ 1,20/);
  assert.match(evolutionText(entries[1]), /17\/12\/2026.*Compra no cartão.*<Café>.*R\$ 10,10/);
  assert.equal(parent.children[2].children[1].children.length, 1);
  assert.match(evolutionText(parent), /Despesa.*Compra da categoria principal.*R\$ 5,10/);
  get("filter-kind").value = "INCOME";
  get("filter-kind").listeners.change();
  assert.equal(get("category-report-list").children[0], child);
  app.pending();
  assert.equal(get("category-report-list").children.length, 0);
});

test("unassigned category detail reconciles refunds from earlier purchases and clears at logout", async () => {
  const {app, get, data} = composedExpenses();
  data.transactions = [];
  data.refunds[0].categoryId = null;
  data.expensesMinor = data.expensesByCategory[0].amountMinor = -120;
  await app.month();
  const list = get("category-report-list");
  assert.match(evolutionText(list.children[0].children[2]), /Estorno.*Compra.*- R\$ 1,20/);
  app.logout();
  assert.equal(list.children.length, 0);
});

test("category details never display an incomplete or unreconciled list of movements", async () => {
  for (const change of ["unknown", "duplicate", "missing", "mismatch"]) {
    const {app, data, get} = composedExpenses();
    data.refunds[0].categoryId = null;
    if (change === "unknown") delete data.refunds[0].categoryId;
    if (change === "duplicate") data.transactions[1].id = data.transactions[0].id;
    if (change === "missing") delete data.refunds;
    if (change === "mismatch") data.transactions[1].categoryId = "other";
    await app.month();
    const row = get("category-report-list").children[0];
    assert.equal(row.children[1].textContent, "R$ 14,00");
    assert.equal(row.children.length, 2);
    assert.match(get("category-report-status").textContent, /Detalhes indisponíveis/);
  }
});

test("expense composition reconciles direct and card spending with active refunds, independently of journal filters", async () => {
  const {app, get, values} = composedExpenses();
  await app.month();
  get("composition-link").listeners.click();
  assert.equal(get("expense-composition").open, true);
  assert.equal(get("composition-values").hidden, false);
  assert.deepEqual(values(), ["R$ 5,10", "R$ 10,10", "- R$ 1,20", "R$ 14,00"]);
  get("filter-kind").value = "INVOICE_PAYMENT";
  get("filter-kind").listeners.change();
  assert.equal(get("count").textContent, "1 de 6 itens");
  assert.deepEqual(values(), ["R$ 5,10", "R$ 10,10", "- R$ 1,20", "R$ 14,00"]);
});

test("expense composition distinguishes no activity, exact cancellation and net refunds across months", async () => {
  const {app, data, get, values} = composedExpenses();
  data.expensesMinor = 0;
  data.expensesByCategory = [];
  data.expensesByAccount = [];
  data.transactions = data.transactions.slice(2);
  data.refunds[0].voided = true;
  await app.month();
  assert.match(get("composition-status").textContent, /Nenhuma despesa/);
  assert.equal(get("composition-values").hidden, true);
  data.refunds[0].voided = false;
  data.expensesMinor = -120;
  data.expensesByCategory = [{categoryId:null, categoryName:null, parentId:null, parentName:null, amountMinor:-120}];
  await app.month();
  assert.deepEqual(values(), ["R$ 0,00", "R$ 0,00", "- R$ 1,20", "- R$ 1,20"]);
  data.transactions.push({...data.transactions[0], id:"expense", amountMinor:120, kind:"EXPENSE"});
  data.expensesMinor = 0;
  data.expensesByCategory = [];
  await app.month();
  assert.equal(get("composition-values").hidden, false);
  assert.deepEqual(values(), ["R$ 1,20", "R$ 0,00", "- R$ 1,20", "R$ 0,00"]);
});

test("incomplete, mismatched, duplicated or out-of-month events cannot explain a valid total", async () => {
  const {app, data, get, values} = composedExpenses();
  const [refund] = data.refunds;
  for (const invalid of [undefined, [], [{...refund, date:"2026-11-30"}], [{...refund,amountMinor:60},{...refund,amountMinor:60}]]) {
    data.refunds = [refund];
    await app.month();
    assert.equal(values()[3], "R$ 14,00");
    data.refunds = invalid;
    await app.month();
    assert.equal(get("composition-values").hidden, true);
    assert.match(get("composition-status").textContent, /indisponível/);
    assert.deepEqual(values(), ["","","",""]);
    assert.equal(get("expenses").textContent,"R$ 14,00");
  }
  data.refunds = [refund];
  data.transactions[1].id = data.transactions[0].id;
  await app.month();
  assert.equal(get("composition-values").hidden, true);
});

test("expense composition clears on reference input, pending writes and sign out", async () => {
  const {app, data, get, values} = composedExpenses();
  data.refunds = [];
  data.transactions[0].amountMinor = 390;
  for (const invalidate of [() => get("month").listeners.input(), app.pending, app.logout]) {
    await app.month();
    get("composition-link").listeners.click();
    assert.deepEqual(values(), ["R$ 3,90", "R$ 10,10", "R$ 0,00", "R$ 14,00"]);
    invalidate();
    assert.equal(get("composition-values").hidden, true);
    assert.deepEqual(values(), ["","","",""]);
  }
  assert.equal(get("expense-composition").open, false);
  assert.equal(get("composition-status").textContent, "");
});

function monthlyAccounts() {
  const wallet = {accountId:"wallet", accountName:"Viagem", accountKind:"WALLET", amountMinor:0};
  const bank = {accountId:"bank", accountName:"Dia a dia", accountKind:"ACCOUNT", amountMinor:1500};
  const none = {accountId:null, accountName:null, accountKind:null, amountMinor:-100};
  const data = {expensesByAccount:[wallet, bank, none], expensesMinor:1400, incomeMinor:0, currency:"BRL",
    expensesByCategory:[{categoryId:null, categoryName:null, parentId:null, parentName:null, amountMinor:1400}],
    ownerToken:testOwnerToken, transactions:[], budgets:[]};
  const {app, document} = refundSelectionApp(() => new Promise(() => {}), {fetch:async url => {
    if (!url.startsWith("/api/transactions?")) return {ok:false, status:503};
    return {ok:true, json:async () => ({...data, month:get("month").value})};
  }});
  const get = id => document.getElementById(id);
  get("month").value = "2026-12";
  return {app, data, get, wallet, bank, none};
}

test("monthly report keeps a zero group and a negative unassigned refund distinct from no activity", async () => {
  const {app, get, data} = monthlyAccounts();
  await app.month();
  const list = get("account-report-list");
  assert.deepEqual(Array.from(list.children, row => Array.from(row.children, node => node.textContent)), [
    ["Carteira · Viagem", "R$ 0,00"], ["Conta · Dia a dia", "R$ 15,00"], ["Sem conta informada", "- R$ 1,00"]
  ]);
  app.pending();
  assert.equal(list.children.length, 0);
  await app.month();
  assert.equal(list.children.length, 3);
  data.expensesMinor = 0;
  data.expensesByCategory = [];
  data.expensesByAccount = [];
  await app.month();
  assert.equal(list.children.length, 0);
  assert.match(get("account-report-status").textContent, /Nenhum/);
  app.logout();
  assert.equal(get("account-report-status").textContent, "");
});

test("unreconciled, duplicate or unsafe account totals never display old figures or hide the journal", async () => {
  const {app, get, data, bank, none, wallet} = monthlyAccounts();
  await app.month();
  for (const invalid of [undefined, [bank], [bank, none, wallet, wallet], [{...bank, accountKind:"CARD"}, none],
    [bank, {...none, accountName:"Conta"}], [bank, none, {...wallet, amountMinor:2 ** 53}, {...bank, accountId:"third", amountMinor:-(2 ** 53)}]]) {
    data.expensesByAccount = invalid;
    await app.month();
    assert.equal(get("account-report-list").children.length, 0);
    assert.match(get("account-report-status").textContent, /indisponível/);
    assert.equal(get("expenses").textContent, "R$ 14,00");
  }
});

test("budgets show zero separately from absent and use only the exact category", () => {
  const controls = new Map();
  function element() {
    return {value: "", hidden: false, listeners: {}, children: [], textContent: "",
      addEventListener(type, handler) { this.listeners[type] = handler; },
      replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); },
      setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}};
  }
  const fakeDocument = {
    getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); },
    createElement() { return element(); }
  };
  const isolated = testContext({document: fakeDocument, fetch: () => new Promise(() => {}), URLSearchParams});
  const render = vm.runInContext(source + "\n;renderBudgets", isolated);
  render([
    {categoryId: "root", categoryName: "Casa", parentId: null, parentName: null, amountMinor: null, revision: null},
    {categoryId: "child", categoryName: "Água", parentId: "root", parentName: "Casa", amountMinor: 0, revision: 0}
  ], [{categoryId: "child", categoryName: "Água", parentId: "root", parentName: "Casa", amountMinor: 1200}], "2026-12");
  const rows = fakeDocument.getElementById("budget-list").children;
  assert.match(rows[0].children[0].textContent, /Gasto líquido R\$ 0,00 · Limite não definido/);
  assert.match(rows[1].children[0].textContent, /Casa \/ Água · Gasto líquido R\$ 12,00 · Limite R\$ 0,00/);
  assert.match(rows[1].children[0].textContent, /Acima do limite em R\$ 12,00/);
  assert.equal(rows[0].children[2].hidden, true);
  assert.equal(rows[1].children[2].hidden, false);
});

function budgetPanel(put = () => ({ok:true})) {
  const budgets = [
    ["home", "Casa", 125, 0], ["water", "Água", 0, 2], ["bus", "Ônibus", 0, 3],
    ["refund", "Livros", 0, 1], ["free", "Lazer", null, null], ["removed", "Viagem", null, 4]
  ].map(([categoryId, categoryName, amountMinor, revision]) => ({
    categoryId, categoryName, amountMinor, revision, parentId:categoryId === "water" ? "home" : null,
    parentName:categoryId === "water" ? "Casa" : null
  }));
  const expensesByCategory = [0, 1, 3].map((index, i) => {
    const {categoryId, categoryName, parentId, parentName} = budgets[index];
    return {categoryId, categoryName, parentId, parentName, amountMinor:[125, 80, -50][i]};
  });
  const data = {month:"2026-12", ownerToken:testOwnerToken, currency:"BRL", expensesMinor:155, incomeMinor:0,
    expensesByAccount:[{accountId:null, accountName:null, accountKind:null, amountMinor:155}],
    budgets, expensesByCategory, transactions:[], refunds:[]};
  const writes = [], requests = [];
  const {app, document} = refundSelectionApp(() => ({ok:false}), {
    window:{prompt:() => "1,23", confirm:() => true},
    fetch:async (url, options) => {
      requests.push(url);
      if (url === "/api/csrf") return {ok:true, json:async () => ({headerName:"X-CSRF", token:"synthetic"})};
      if (options.method === "PUT") {
        writes.push({url, payload:options.body ? JSON.parse(options.body) : null});
        return put(url);
      }
      if (url === "/api/transactions?month=2026-12") return {ok:true, json:async () => data};
      return {ok:false, status:503};
    }
  });
  const get = id => document.getElementById(id);
  get("month").value = data.month;
  const choose = state => get("budget-filter-" + state).listeners.click();
  const counts = () => ["all","above","at","below","unset"].map(state => get("budget-count-" + state).textContent);
  return {app, data, get, choose, counts, writes, requests};
}

test("budget filters count direct spending, zero limits, negative refunds and removed limits without requests", async () => {
  const {app, get, choose, counts, requests} = budgetPanel();
  await app.month();
  await new Promise(resolve => setImmediate(resolve));
  const before = requests.length;
  assert.deepEqual(counts(), ["6", "1", "2", "1", "2"]);
  assert.equal(get("budget-filters").hidden, false);
  assert.equal(get("budget-filter-all").ariaPressed, "true");
  const labels = () => Array.from(get("budget-list").children, row => row.children[0].textContent.split(" · ")[0]);
  choose("above");
  assert.deepEqual(labels(), ["Casa / Água"]);
  assert.equal(get("budget-filter-above").ariaPressed, "true");
  assert.equal(get("budget-filter-all").ariaPressed, "false");
  choose("at");
  assert.deepEqual(labels(), ["Casa", "Ônibus"]);
  choose("below");
  assert.deepEqual(labels(), ["Livros"]);
  assert.match(get("budget-list").children[0].children[0].textContent, /Gasto líquido - R\$ 0,50.*Diferença matemática/);
  choose("unset");
  assert.deepEqual(labels(), ["Lazer", "Viagem"]);
  assert.equal(get("budget-list").children[1].children[2].hidden, true);
  assert.match(get("budget-results").textContent, /2 de 6/);
  assert.equal(get("expenses").textContent, "R$ 1,55");
  assert.equal(get("category-report-list").children.length, 3);
  assert.deepEqual(counts(), ["6", "1", "2", "1", "2"]);
  choose("all");
  assert.equal(labels().length, 6);
  assert.equal(requests.length, before);
});

test("budget overview alert uses the budget counts and excess, highlights zero limits, and focuses the matching filter", async () => {
  const {app, get, data, requests, writes} = budgetPanel();
  await app.month();
  const before = requests.length;
  assert.equal(get("budget-alert").hidden, false);
  assert.equal(get("budget-alert-summary").textContent,
    "Categorias: 1 acima do limite · 2 no limite · Excesso total R$ 0,80");
  assert.equal(get("budget-alert-above").hidden, false);
  assert.equal(get("budget-alert-at").hidden, false);
  const focused = [];
  for (const state of ["above", "at"]) {
    get("budget-filter-" + state).focus = () => focused.push(state);
    get("budget-alert-" + state).listeners.click();
    assert.equal(get("budget-filter-" + state).ariaPressed, "true");
    assert.equal(get("budget-list").children.length, state === "above" ? 1 : 2);
  }
  assert.deepEqual(focused, ["above", "at"]);
  assert.equal(requests.length, before);
  assert.equal(writes.length, 0);

  data.budgets[1].amountMinor = 200;
  await app.month();
  assert.equal(get("budget-alert-summary").textContent,
    "Categorias: 0 acima do limite · 2 no limite · Excesso total R$ 0,00");
  assert.equal(get("budget-alert-above").hidden, true);
  assert.equal(get("budget-alert-at").hidden, false);
  data.budgets[0].amountMinor = 126;
  data.budgets[2].amountMinor = 1;
  await app.month();
  assert.equal(get("budget-alert").hidden, true);
  assert.equal(get("budget-alert-summary").textContent, "");
  assert.equal(get("budget-alert-at").hidden, true);
});

test("budget overview excess adds only positive overruns exactly above the safe-number range", async () => {
  const {app, get, data} = budgetPanel();
  const max = Number.MAX_SAFE_INTEGER;
  data.budgets[0].amountMinor = 0;
  data.expensesByCategory[0].amountMinor = max;
  data.expensesByCategory[1].amountMinor = max;
  data.expensesByCategory[2].amountMinor = -max;
  data.expensesByAccount[0].amountMinor = max;
  data.expensesMinor = max;
  await app.month();
  assert.equal(get("budget-alert-summary").textContent,
    "Categorias: 2 acima do limite · 1 no limite · Excesso total R$ 180.143.985.094.819,82");
});

test("budget filters distinguish an empty selection from the absence of categories", async () => {
  const {app, get, data, counts, choose} = budgetPanel();
  data.budgets[1].amountMinor = 200;
  await app.month();
  assert.deepEqual(counts(), ["6", "0", "2", "2", "2"]);
  choose("above");
  assert.equal(get("budget-empty").hidden, true);
  assert.match(get("budget-results").textContent, /Nenhuma categoria/);
  assert.equal(get("budget-list").children.length, 0);
  choose("all");
  assert.equal(get("budget-list").children.length, 6);
  data.budgets = [];
  data.expensesByCategory = [{categoryId:null, categoryName:null, parentId:null, parentName:null, amountMinor:155}];
  await app.month();
  assert.equal(get("budget-empty").hidden, false);
  assert.equal(get("budget-filters").hidden, true);
  assert.equal(get("budget-results").textContent, "");
  assert.deepEqual(counts(), ["", "", "", "", ""]);
  assert.equal(get("budget-alert").hidden, true);
  assert.equal(get("budget-alert-summary").textContent, "");
});

test("budget filters retain the original set and remove actions with their category, month and revision", async () => {
  const {app, get, choose, writes} = budgetPanel();
  await app.month();
  assert.equal(get("budget-filter-all").ariaPressed, "true");
  choose("unset");
  get("budget-list").children[1].children[1].listeners.click();
  assert.equal(get("field-edit-dialog").open, true);
  assert.equal(get("field-edit-input").value, "");
  get("field-edit-input").value = "1,23";
  const setting = get("field-edit-form").listeners.submit({preventDefault() {}});
  assert.equal(get("budget-list").children.length, 0);
  assert.equal(get("budget-filters").hidden, true);
  assert.equal(get("budget-alert").hidden, true);
  assert.equal(get("budget-alert-summary").textContent, "");
  await setting;
  choose("above");
  await get("budget-list").children[0].children[2].listeners.click();
  assert.deepEqual(writes.filter(write => write.url.endsWith("/budget")).map(write => write.payload), [
    {month:"2026-12", categoryId:"removed", amountMinor:123, revision:4},
    {month:"2026-12", categoryId:"water", amountMinor:null, revision:2}
  ]);
});

test("budget dialog gives inline validation, returns focus on cancel and refuses a stale month", async () => {
  const {app, get, writes} = budgetPanel();
  await app.month();
  const button = get("budget-list").children[0].children[1];
  button.listeners.click();
  assert.equal(get("field-edit-title").textContent, "Definir limite mensal");
  assert.match(get("field-edit-context").textContent, /Casa.*2026-12/);
  assert.equal(get("field-edit-input").inputMode, "decimal");
  assert.equal(get("field-edit-input").value, "1,25");
  get("field-edit-input").value = "-1";
  await get("field-edit-form").listeners.submit({preventDefault() {}});
  assert.match(get("field-edit-message").textContent, /maior que zero/);
  assert.equal(get("field-edit-input").getAttribute("aria-invalid"), "true");
  let focused = false; button.focus = () => { focused = true; };
  get("field-edit-dialog").listeners.cancel({preventDefault() {}});
  assert.equal(get("field-edit-dialog").open, false);
  assert.equal(get("field-edit-input").value, "");
  assert.equal(focused, true);
  button.listeners.click();
  get("month").value = "2027-01";
  await get("field-edit-form").listeners.submit({preventDefault() {}});
  assert.match(get("field-edit-message").textContent, /dados mudaram/);
  assert.equal(writes.length, 0);
  app.logout();
  assert.equal(get("field-edit-dialog").open, false);
  assert.equal(get("field-edit-context").textContent, "");
  await get("field-edit-form").listeners.submit({preventDefault() {}});
  assert.equal(writes.length, 0);
});

test("shared name editor preserves account kind, category identity and revisions", async () => {
  const writes = [], requests = [];
  const accounts = ["one", "two"].map((id, index) => ({id, name: `Conta ${id}`, kind: index ? "WALLET" : "ACCOUNT",
    currency:"BRL", balanceStatus:"UNKNOWN", balanceMinor:null, balanceDate:null, balanceRevision:1, metadataRevision:index + 2}));
  const categories = [{id:"root", name:"Casa", parentId:null, revision:3}, {id:"child", name:"Água", parentId:"root", revision:7}];
  const data = {month:"2026-12", ownerToken:testOwnerToken, currency:"BRL", expensesMinor:0, incomeMinor:0,
    expensesByAccount:[], budgets:[], expensesByCategory:[], transactions:[], refunds:[]};
  const {app, document} = refundSelectionApp(() => ({ok:false}), {
    fetch: async (url, options) => {
      requests.push(url);
      if (url === "/api/accounts") return {ok:true, json:async () => accounts};
      if (url === "/api/categories") return {ok:true, json:async () => categories};
      if (url === "/api/csrf") return {ok:true, json:async () => ({headerName:"X-CSRF", token:"synthetic"})};
      if (options.method === "PUT") {
        writes.push({url, payload:JSON.parse(options.body)});
        return {ok:true, status:204};
      }
      if (url === "/api/transactions?month=2026-12") return {ok:true, json:async () => data};
      return {ok:false, status:503};
    }
  });
  const get = id => document.getElementById(id), submit = () => get("field-edit-form").listeners.submit({preventDefault() {}});
  get("month").value = data.month;
  await app.month(); await new Promise(resolve => setImmediate(resolve));
  const previousAccount = get("account-list").children[1].children[3];
  const previousCategory = get("category-list").children[1].children[2];
  const summary = app.month();
  assert.equal(previousAccount.disabled, true);
  assert.equal(previousCategory.disabled, true);
  await summary; await new Promise(resolve => setImmediate(resolve));
  assert.notEqual(get("account-list").children[1].children[3].disabled, true);
  assert.notEqual(get("category-list").children[1].children[2].disabled, true);
  const accountButton = get("account-list").children[1].children[3];
  accountButton.listeners.click();
  assert.equal(get("field-edit-title").textContent, "Renomear carteira");
  assert.equal(get("field-edit-input").value, "Conta two");
  assert.equal(document.activeElement, get("field-edit-input"));
  get("field-edit-input").value = " "; await submit();
  assert.match(get("field-edit-message").textContent, /nome/);
  assert.equal(writes.length, 0);
  get("field-edit-input").value = " Carteira nova "; await submit();
  assert.deepEqual(writes.filter(write => write.url.endsWith("/account")).map(write => write.payload), [
    {action:"ACCOUNT_EDIT", accountId:"two", revision:3, name:"Carteira nova", kind:"WALLET"}
  ]);
  await new Promise(resolve => setImmediate(resolve));
  const categoryButton = get("category-list").children[1].children[2];
  categoryButton.listeners.click();
  assert.equal(get("field-edit-title").textContent, "Renomear categoria");
  assert.equal(get("field-edit-context").textContent, "Casa / Água");
  assert.equal(get("field-edit-input").value, "Água");
  const refreshing = app.categories();
  assert.equal(categoryButton.disabled, true);
  await refreshing;
  assert.notEqual(get("category-list").children[1].children[2].disabled, true);
  get("field-edit-input").value = "Luz"; await submit();
  assert.match(get("field-edit-message").textContent, /dados mudaram/);
  assert.equal(writes.filter(write => write.url.endsWith("/category")).length, 0);
  get("field-edit-cancel").listeners.click();
  get("category-list").children[1].children[2].listeners.click();
  get("field-edit-input").value = "Luz"; await submit();
  assert.deepEqual(writes.filter(write => write.url.endsWith("/category")).map(write => write.payload), [
    {action:"CATEGORY_RENAME", categoryId:"child", revision:7, name:"Luz", parentId:null}
  ]);
});

function fieldEditFailurePanel(domain, outcome) {
  const writes = [], categories = [{id:"00000000-0000-4000-8000-000000000011", name:"Casa", parentId:null, revision:3}];
  const accounts = [{id:"00000000-0000-4000-8000-000000000012", name:"Conta", kind:"ACCOUNT", currency:"BRL", balanceStatus:"UNKNOWN",
    balanceMinor:null, balanceDate:null, balanceRevision:1, metadataRevision:2}];
  const budgets = [{categoryId:categories[0].id, categoryName:"Casa", parentId:null, parentName:null, amountMinor:100, revision:1}];
  const actions = {budget:"BUDGET_SET", account:"ACCOUNT_EDIT", category:"CATEGORY_RENAME"};
  const data = {month:"2026-12", ownerToken:testOwnerToken, currency:"BRL", expensesMinor:0, incomeMinor:0,
    expensesByAccount:[], expensesByCategory:[], budgets, transactions:[], refunds:[]};
  let receipt = null;
  const {app, document} = refundSelectionApp(() => ({ok:false}), {fetch: async (url, options) => {
    if (url === "/api/accounts") return {ok:true, json:async () => accounts};
    if (url === "/api/categories") return {ok:true, json:async () => categories};
    if (url === "/api/csrf") return {ok:true, json:async () => ({headerName:"X-CSRF", token:"synthetic"})};
    if (options.method === "PUT") {
      writes.push(url);
      if (url.endsWith("/" + domain)) {
        if (outcome === "lost") throw new Error("response lost");
        return {ok:false, status:409};
      }
      return {ok:true, status:204};
    }
    if (/^\/api\/ledger-operations\/[0-9a-f-]+$/.test(url) && receipt) return {ok:true, json:async () => ({action:actions[domain], status:receipt})};
    if (url === "/api/transactions?month=2026-12") return {ok:true, json:async () => data};
    return {ok:false, status:404};
  }});
  const get = id => document.getElementById(id);
  const trigger = () => get(domain + "-list").children[0].children[{budget:1, account:3, category:2}[domain]];
  get("month").value = data.month;
  get("field-edit-retained").hidden = true;
  const raw = domain === "budget" ? " 2,50 " : " Nome revisado ";
  const submit = () => get("field-edit-form").listeners.submit({preventDefault() {}});
  return {app, get, trigger, writes, raw, submit, setReceipt: status => { receipt = status; }};
}

for (const domain of ["budget", "account", "category"]) test(`rejected ${domain} edit retains the original text until explicit discard`, async () => {
  const {app, get, trigger, writes, raw, submit} = fieldEditFailurePanel(domain, "reject");
  await app.month(); await new Promise(resolve => setImmediate(resolve));
  trigger().listeners.click(); get("field-edit-input").value = raw;
  await submit();
  assert.equal(get("field-edit-retained").hidden, false);
  assert.equal(get("field-edit-retained-value").value, raw);
  assert.match(get("field-edit-retained-context").textContent, domain === "account" ? /Conta/ : /Casa/);
  assert.equal(writes.filter(url => url.endsWith("/cancel")).length, 1);
  assert.equal(get("ledger-cancel-pending").hidden, true);
  await app.month(); await new Promise(resolve => setImmediate(resolve));
  trigger().listeners.click();
  assert.equal(get("field-edit-dialog").open, false);
  assert.equal(get("field-edit-retained-value").value, raw);
  get("field-edit-discard").listeners.click();
  assert.equal(get("field-edit-retained-value").value, "");
  assert.equal(get("field-edit-retained").hidden, true);
  trigger().listeners.click();
  assert.equal(get("field-edit-dialog").open, true);
  get("field-edit-cancel").listeners.click();
});

for (const domain of ["budget", "account", "category"]) test(`lost ${domain} response retains text until its receipt or explicit cancellation`, async () => {
  const {app, get, trigger, writes, raw, submit, setReceipt} = fieldEditFailurePanel(domain, "lost");
  await app.month(); await new Promise(resolve => setImmediate(resolve));
  trigger().listeners.click(); get("field-edit-input").value = raw;
  await submit();
  assert.equal(get("field-edit-retained").hidden, false);
  assert.equal(get("field-edit-retained-value").value, raw);
  assert.equal(get("ledger-cancel-pending").hidden, false);
  if (domain === "account") {
    setReceipt("APPLIED"); await app.month();
  } else if (domain === "category") {
    setReceipt("CANCELED"); await app.month();
  } else {
    await get("ledger-cancel-pending").listeners.click();
    assert.equal(writes.filter(url => url.endsWith("/cancel")).length, 1);
  }
  assert.equal(get("field-edit-retained").hidden, true);
  assert.equal(get("field-edit-retained-value").value, "");
});

test("discarding a retained draft never cancels an unresolved operation and logout clears the text", async () => {
  for (const discard of [true, false]) {
    const {app, get, trigger, writes, raw, submit} = fieldEditFailurePanel("account", "lost");
    await app.month(); await new Promise(resolve => setImmediate(resolve));
    trigger().listeners.click(); get("field-edit-input").value = raw; await submit();
    if (discard) {
      get("field-edit-discard").listeners.click();
      assert.equal(get("ledger-cancel-pending").hidden, false);
      assert.equal(writes.filter(url => url.endsWith("/cancel")).length, 0);
      assert.equal(get("field-edit-retained").hidden, true);
    }
    app.logout();
    assert.equal(get("field-edit-retained").hidden, true);
    assert.equal(get("field-edit-retained-context").textContent, "");
    assert.equal(get("field-edit-retained-value").value, "");
  }
});

test("a rejected budget removal refreshes the month only after a conclusive cancellation", async () => {
  for (const canceled of [true, false]) {
    const {app, get, choose, requests, writes} = budgetPanel(url => {
      if (url.endsWith("/budget")) return {ok:false, status:409};
      if (url.endsWith("/cancel")) return {ok:canceled, status:canceled ? 204 : 503};
      return {ok:true, status:204};
    });
    await app.month();
    choose("above");
    await get("budget-list").children[0].children[2].listeners.click();
    assert.equal(writes.filter(write => write.url.endsWith("/cancel")).length, 1);
    assert.equal(requests.filter(url => url.startsWith("/api/transactions?")).length, canceled ? 2 : 1);
    assert.equal(get("ledger-cancel-pending").hidden, canceled);
    if (canceled) {
      assert.equal(get("budget-list").children.length, 6);
      assert.equal(get("expenses").textContent, "R$ 1,55");
      assert.match(get("budget-status").textContent, /rejeitada/i);
      assert.doesNotMatch(get("budget-status").textContent, /cancele/i);
    } else {
      assert.equal(get("budget-list").children.length, 0);
      assert.match(get("budget-status").textContent, /não confirmado/i);
    }
  }
});

test("budget filters reject inconsistent or duplicate rows without hiding a valid journal and other reports", async () => {
  const {app, get, data, counts} = budgetPanel();
  const valid = data.budgets;
  const [home, water, ...rest] = valid;
  for (const invalid of [null, [home, water, ...rest, home], [home, null, ...rest], [home, {...water, amountMinor:-1}, ...rest],
    [home, {...water, revision:2 ** 53}, ...rest], [home, {...water, categoryName:" "}, ...rest],
    [home, {...water, parentName:"Outra categoria"}, ...rest], [home, ...rest]]) {
    data.budgets = valid;
    await app.month();
    assert.equal(get("budget-list").children.length, 6);
    data.budgets = invalid;
    await app.month();
    assert.equal(get("expenses").textContent, "R$ 1,55");
    assert.equal(get("account-report-list").children.length, 1);
    assert.equal(get("category-report-list").children.length, 3);
    assert.equal(get("budget-list").children.length, 0);
    assert.equal(get("budget-filters").hidden, true);
    assert.equal(get("budget-empty").hidden, true);
    assert.deepEqual(counts(), ["", "", "", "", ""]);
    assert.match(get("budget-status").textContent, /indisponível/);
    assert.equal(get("budget-alert").hidden, true);
    assert.equal(get("budget-alert-summary").textContent, "");
  }
});

test("budget filters cannot silently collapse duplicate spending groups or trust an inconsistent monthly sum", async () => {
  const {app, get, data} = budgetPanel();
  const [home, ...rest] = data.expensesByCategory;
  await app.month();
  for (const broken of [[{...home, amountMinor:100}, {...home, amountMinor:25}, ...rest], [home], null]) {
    data.expensesByCategory = broken;
    await app.month();
    assert.equal(get("budget-list").children.length, 0);
    assert.equal(get("budget-filters").hidden, true);
    assert.equal(get("category-report-list").children.length, 0);
    assert.equal(get("account-report-list").children.length, 1);
    assert.equal(get("expenses").textContent, "R$ 1,55");
  }
});

test("budget filters discard stale amounts and actions on input, failed reads, pending operations and logout", async () => {
  const {app, get, choose, counts, writes} = budgetPanel();
  const month = get("month");
  for (const action of ["input", "failure", "pending", "logout"]) {
    month.value = "2026-12";
    await app.month();
    assert.equal(get("budget-filter-all").ariaPressed, "true");
    choose("at");
    const oldSet = get("budget-list").children[0].children[1];
    if (action === "pending") app.pending();
    else if (action === "logout") app.logout();
    else {
      month.value = "2027-01";
      if (action === "input") month.listeners.input();
      else await app.month();
    }
    assert.equal(get("budget-filters").hidden, true, action);
    assert.deepEqual(counts(), ["", "", "", "", ""], action);
    assert.equal(get("budget-results").textContent, "", action);
    assert.equal(get("budget-alert").hidden, true, action);
    assert.equal(get("budget-alert-summary").textContent, "", action);
    assert.equal(get("budget-alert-above").hidden, true, action);
    assert.equal(get("budget-alert-at").hidden, true, action);
    get("budget-alert-at").listeners.click();
    choose("all");
    await oldSet.listeners.click();
    assert.equal(writes.length, 0, action);
    assert.equal(get("budget-list").children.length, 0, action);
  }
});

test("a lost budget write hides the comparison even after a delayed month response", async () => {
  const controls = new Map();
  let failPut, finishMonth;
  function element() {
    return {value: "", hidden: false, listeners: {}, children: [], textContent: "",
      addEventListener(type, handler) { this.listeners[type] = handler; },
      replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); },
      setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}};
  }
  const fakeDocument = {
    getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); },
    createElement() { return element(); }
  };
  let monthlyCalls = 0;
  const fakeFetch = async (url, options = {}) => {
    if (url === "/api/csrf") return {ok: true, json: async () => ({headerName: "X-CSRF", token: "synthetic"})};
    if (options.method === "PUT") return new Promise((resolve, reject) => { failPut = reject; });
    if (typeof url === "string" && url.startsWith("/api/ledger-operations/")) return {ok:false,status:404};
    if (url === "/api/categories" || url === "/api/accounts") return {ok: true, json: async () => []};
    monthlyCalls++;
    if (monthlyCalls > 1) return new Promise((resolve) => { finishMonth = resolve; });
    return {ok: true, json: async () => ({month: fakeDocument.getElementById("month").value,
      currency: "BRL", ownerToken: testOwnerToken, expensesMinor: 0, incomeMinor: 0, transactions: [], expensesByCategory: [],
      budgets: [{categoryId: "00000000-0000-4000-8000-000000000001", categoryName: "Casa", parentId: null, parentName: null, amountMinor: 100, revision: 0}]})};
  };
  fakeDocument.getElementById("month").value = "2026-12";
  const isolated = testContext({document: fakeDocument, fetch: fakeFetch, URLSearchParams});
  const {save, reload} = vm.runInContext(source + "\n;({save: saveBudget, reload: loadMonth})", isolated);
  await new Promise((resolve) => setImmediate(resolve));
  const month = fakeDocument.getElementById("month").value;
  const pendingWrite = save(month, "00000000-0000-4000-8000-000000000001", 200, 0);
  await new Promise((resolve) => setImmediate(resolve));
  const pendingRead = reload();
  failPut(new Error("synthetic lost response"));
  await pendingWrite;
  finishMonth({ok: true, json: async () => ({month, currency: "BRL", ownerToken: testOwnerToken, expensesMinor: 0,
    incomeMinor: 0, transactions: [], expensesByCategory: [],
    budgets: [{categoryId: "00000000-0000-4000-8000-000000000001", categoryName: "Casa", parentId: null, parentName: null, amountMinor: 100, revision: 0}]})});
  await pendingRead;
  assert.equal(fakeDocument.getElementById("budget-list").children.length, 0);
  assert.match(fakeDocument.getElementById("budget-status").textContent, /não confirmados/);
});

test("lost transaction writes hide reports despite an older pending month read", async () => {
  for (const method of ["POST", "PUT", "DELETE"]) {
    const controls = new Map();
    let failWrite, finishMonth;
    let monthCalls = 0;
    function element() {
      return {value: "", hidden: false, listeners: {}, children: [], textContent: "",
        addEventListener(type, handler) { this.listeners[type] = handler; },
        replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); },
        setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}};
    }
    const fakeDocument = {
      getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); },
      createElement() { return element(); }
    };
    const item = {id: "id", description: "Café", date: "2026-12-01", amountMinor: 100,
      kind: "EXPENSE", status: "CONFIRMED", revision: 0, categoryId: null, accountId: null};
    const monthData = () => ({month: fakeDocument.getElementById("month").value, currency: "BRL", ownerToken: testOwnerToken,
      expensesMinor: 100, incomeMinor: 0, transactions: [item],
      expensesByCategory: [{categoryId: null, categoryName: null, parentId: null, parentName: null, amountMinor: 100}],
      budgets: [{categoryId: "cat", categoryName: "Casa", parentId: null, parentName: null, amountMinor: 0, revision: 0}]});
    const fakeFetch = async (url, options = {}) => {
      if (url === "/api/csrf") return {ok: true, json: async () => ({headerName: "X-CSRF", token: "synthetic"})};
      if (url.startsWith("/api/ledger-operations/" ) && !options.method) return {ok: false, status: 404};
      if (options.method === (method === "POST" ? "POST" : "PUT")) return new Promise((resolve, reject) => { failWrite = reject; });
      if (url === "/api/categories" || url === "/api/accounts") return {ok: true, json: async () => []};
      if (!url.startsWith("/api/transactions?")) return new Promise(() => {});
      monthCalls++;
      return monthCalls === 1 ? {ok: true, json: async () => monthData()} : new Promise((resolve) => { finishMonth = resolve; });
    };
    const isolated = testContext({document: fakeDocument, fetch: fakeFetch, URLSearchParams,
      crypto: {randomUUID: () => "00000000-0000-4000-8000-000000000001"}, window: {confirm: () => true}});
    const reload = vm.runInContext(source + "\n;loadMonth", isolated);
    await new Promise((resolve) => setImmediate(resolve));
    const row = fakeDocument.getElementById("transaction-list").children[0];
    if (method === "PUT") row.children[3].listeners.click();
    if (method !== "DELETE") {
      fakeDocument.getElementById("description").value = "Café";
      fakeDocument.getElementById("amount").value = "1";
      fakeDocument.getElementById("date").value = "2026-12-01";
      fakeDocument.getElementById("kind").value = "EXPENSE";
    }
    const pendingWrite = method === "DELETE" ? row.children[4].listeners.click()
      : fakeDocument.getElementById("transaction-form").listeners.submit({preventDefault() {}});
    await waitForTestCallback(() => failWrite);
    const pendingRead = reload();
    await waitForTestCallback(() => finishMonth);
    failWrite(new Error("synthetic lost response"));
    await pendingWrite;
    finishMonth({ok: true, json: async () => monthData()});
    await pendingRead;
    assert.equal(fakeDocument.getElementById("budget-list").children.length, 0, method);
    assert.match(fakeDocument.getElementById("budget-status").textContent, /não confirmados/, method);
    assert.equal(fakeDocument.getElementById("category-report-list").children.length, 0, method);
  }
});

test("a lost category rename keeps the report unavailable until a fresh month read", async () => {
  const controls = new Map();
  function element() {
    return {value: "", hidden: false, listeners: {}, children: [], textContent: "",
      addEventListener(type, handler) { this.listeners[type] = handler; },
      replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); },
      setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}};
  }
  const fakeDocument = {
    getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); },
    createElement() { return element(); }
  };
  const fakeFetch = async (url, options = {}) => {
    if (url === "/api/csrf") return {ok: true, json: async () => ({headerName: "X-CSRF", token: "synthetic"})};
    if (options.method === "PUT") throw new Error("synthetic lost response");
    return new Promise(() => {});
  };
  const isolated = testContext({document: fakeDocument, fetch: fakeFetch, URLSearchParams});
  const {render, change} = vm.runInContext(source + "\n;({render: renderCategoryReport, change: changeCategory})", isolated);
  render([{categoryId: "id", categoryName: "Casa", parentId: null, parentName: null, amountMinor: 100}], 100);
  assert.equal(fakeDocument.getElementById("category-report-list").children.length, 1);
  await change("/api/categories/id", "PUT", {name: "Novo nome"});
  assert.equal(fakeDocument.getElementById("category-report-list").children.length, 0);
  assert.match(fakeDocument.getElementById("category-report-status").textContent, /não confirmada/);
});

test("dashboard shortcuts point to focusable sections and all static control references have a unique destination", () => {
  const html = fs.readFileSync(path.join(__dirname, "../../main/resources/static/index.html"), "utf8");
  const ids = new Map();
  for (const [tag, id] of html.matchAll(/<[^>]*\sid="([^"]+)"[^>]*>/g)) {
    assert.ok(!ids.has(id), "Duplicate id: " + id);
    ids.set(id, tag);
  }
  for (const [, target] of html.matchAll(/\s(?:href="#|(?:for|aria-labelledby|aria-controls|aria-describedby)=")([^"]+)"/g)) {
    for (const id of target.split(/\s+/)) assert.ok(ids.has(id), "Missing control: " + id);
  }
  for (const [, id] of source.matchAll(/\bbyId\("([^"]+)"\)/g)) {
    assert.ok(ids.has(id), "Missing JavaScript target: " + id);
  }
  const menu = html.match(/<nav\b[^>]*id="panel-nav"[^>]*>([\s\S]+?)<\/nav>/);
  assert.ok(menu);
  const shortcuts = Array.from(menu[1].matchAll(/href="#([^"]+)"/g), match => match[1]);
  assert.ok(shortcuts.includes("account-report-heading") && shortcuts.includes("transactions-heading"));
  for (const target of shortcuts) assert.match(ids.get(target), /\stabindex="-1"/, target);
});

test("Escape returns focus to the extra sections button and an ordinary click only closes the menu on a link", () => {
  const {document} = refundSelectionApp(() => new Promise(() => {}));
  const menu = document.getElementById("more-sections");
  let focused = false;
  document.getElementById("section-toggle").focus = () => { focused = true; };
  menu.open = true;
  menu.listeners.click({target:{closest:() => null}});
  menu.listeners.keydown({key:"Tab"});
  assert.equal(menu.open, true);
  menu.listeners.keydown({key:"Escape"});
  assert.equal(menu.open, false);
  assert.equal(focused, true);
  menu.open = true;
  focused = false;
  menu.listeners.click({target:{closest:selector => selector === "a" ? {} : null}});
  assert.equal(menu.open, false);
  assert.equal(focused, false);
});

test("balance coverage distinguishes manual zero, unknown, unavailable, empty and pending accounts", async () => {
  const wallet = {id:"wallet", kind:"WALLET", name:"Carteira", balanceStatus:"UNKNOWN", balanceMinor:null,
    balanceDate:null, currency:"BRL", balanceRevision:0, metadataRevision:0};
  const bank = {...wallet, id:"bank", kind:"ACCOUNT", name:"Conta", balanceStatus:"MANUAL",
    balanceMinor:0, balanceDate:"2024-02-29"};
  let records = [wallet, bank];
  const {app, document} = ledgerSessionApp(async url => url === "/api/accounts"
    ? {ok:true, json:async () => records} : {ok:false, status:503});
  const get = id => document.getElementById(id);
  const load = async () => { await app.month(); await new Promise(resolve => setImmediate(resolve)); };
  await load();
  assert.equal(get("balance-coverage").textContent, "1 de 2");
  assert.match(get("account-list").children[0].children[0].textContent, /desconhecido/);
  assert.match(get("account-list").children[1].children[0].textContent, /manualmente em 29\/02\/2024.*R\$ 0,00/);
  records = [wallet];
  await load();
  assert.equal(get("balance-coverage").textContent, "0 de 1");
  records = [bank, bank];
  await load();
  assert.equal(get("balance-coverage").textContent, "Indisponível");
  records = [{...bank, balanceDate:"2025-02-29"}];
  await load();
  assert.equal(get("balance-coverage").textContent, "Indisponível");
  assert.equal(get("account-list").children.length, 0);
  records = [];
  await load();
  assert.equal(get("balance-coverage").textContent, "Sem contas");
  records = [bank];
  await load();
  app.pending();
  assert.equal(get("balance-coverage").textContent, "A confirmar");
  app.logout();
  assert.equal(get("balance-coverage").textContent, "—");
});

test("informing a manual balance sends signed cents, date and revision", async () => {
  const controls = new Map();
  const requests = [];
  function element() {
    return {value: "", hidden: false, listeners: {}, children: [], textContent: "",
      addEventListener(type, handler) { this.listeners[type] = handler; },
      replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); },
      setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}};
  }
  const fakeDocument = {
    getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); },
    createElement() { return element(); }
  };
  const fakeFetch = async (url, options = {}) => {
    if (url === "/api/csrf") return {ok: true, json: async () => ({headerName: "X-CSRF", token: "synthetic"})};
    if (options.method === "PUT") { requests.push({url, body: JSON.parse(options.body)}); return {ok: true, status: 204}; }
    if (url === "/api/categories") return {ok: true, json: async () => []};
    if (url === "/api/accounts") return {ok: true, json: async () => [{id: "account-id", name: "Conta",
      kind: "ACCOUNT", balanceStatus: "UNKNOWN", balanceMinor: null, balanceDate: null, currency: "BRL", ownerToken: testOwnerToken, balanceRevision: 2, metadataRevision: 0}]};
    return {ok: true, json: async () => ({month: fakeDocument.getElementById("month").value,
      currency: "BRL", ownerToken: testOwnerToken, expensesMinor: 0, incomeMinor: 0, budgets: [], expensesByCategory: [], transactions: []})};
  };
  const isolated = testContext({document: fakeDocument, fetch: fakeFetch, URLSearchParams});
  vm.runInContext(source + `\n;ledgerOwnerToken = '${testOwnerToken}';`, isolated);
  await new Promise((resolve) => setImmediate(resolve));
  const get = id => fakeDocument.getElementById(id);
  get("account-list").children[0].children[1].listeners.click();
  assert.equal(get("balance-form").hidden, false);
  assert.equal(get("balance-account-name").textContent, "Conta");
  get("balance-amount").value = "25,90";
  get("balance-sign").listeners.click();
  get("balance-date").value = "2026-02-31";
  await get("balance-form").listeners.submit({preventDefault() {}});
  assert.equal(requests.length, 0);
  assert.match(get("balance-message").textContent, /data válida/);
  assert.equal(get("balance-amount").value, "-25,90");
  get("balance-date").value = "2026-12-01";
  await get("balance-form").listeners.submit({preventDefault() {}});
  assert.match(requests[0].url, /\/api\/ledger-operations\/.+\/account$/);
  assert.deepEqual(requests[0].body, {action: "ACCOUNT_BALANCE", accountId: "account-id", amountMinor: -2590, date: "2026-12-01", revision: 2});
  assert.equal(requests.length, 1);
  assert.equal(get("balance-form").hidden, true);
  assert.equal(get("balance-amount").value, "");
});

function balanceEditorPanel(save = async () => ({ok:true, status:204}), receipt = () => ({ok:false, status:404})) {
  const account = {id:"first", name:"Conta fictícia", kind:"ACCOUNT", balanceStatus:"UNKNOWN",
    balanceMinor:null, balanceDate:null, currency:"BRL", balanceRevision:0, metadataRevision:0};
  const records = [account, {...account, id:"second", name:"Carteira fictícia", kind:"WALLET"}], writes = [];
  const {app, document, storage} = ledgerSessionApp(async (url, options) => {
    if (url === "/api/accounts") return {ok:true, json:async () => records};
    if (url.includes("/account-commitment?")) return {ok:true, json:async () => ({
      commitment: "0".repeat(32) + createHmac("sha256", "synthetic-test-key").update(options.body).digest("hex")
    })};
    if (options.method === "PUT" && url.endsWith("/account")) {
      writes.push({url, payload: JSON.parse(options.body)});
      return save(writes.length);
    }
    if (url.endsWith("/cancel")) return {ok:true, status:204};
    if (url.startsWith("/api/ledger-operations/")) return receipt();
    return {ok:false, status:503};
  });
  const get = id => document.getElementById(id);
  const refresh = async () => { await app.month(); await new Promise(resolve => setImmediate(resolve)); };
  const open = index => get("account-list").children[index].children[1].listeners.click();
  const submit = () => get("balance-form").listeners.submit({preventDefault() {}});
  return {app, get, refresh, open, submit, records, writes, storage};
}

test("balance editor protects a draft across other accounts and refreshes and refuses a stale revision", async () => {
  const {app, get, refresh, open, submit, records, writes} = balanceEditorPanel();
  await refresh();
  open(0);
  get("balance-amount").value = "0";
  get("balance-date").value = "2026-12-03";
  open(1);
  assert.equal(get("balance-account-name").textContent, "Conta fictícia");
  assert.equal(get("balance-amount").value, "0");
  assert.match(get("balance-message").textContent, /ou descarte/);
  records[0] = {...records[0], balanceRevision:1};
  await refresh();
  await submit();
  assert.equal(writes.length, 0);
  assert.equal(get("balance-amount").value, "0");
  assert.match(get("balance-message").textContent, /revisão mudou/);
  get("balance-cancel").listeners.click();
  assert.equal(get("balance-form").hidden, true);
  open(1);
  assert.equal(get("balance-account-name").textContent, "Carteira fictícia");
  app.logout();
  assert.equal(get("balance-account-name").textContent, "");
  assert.equal(get("balance-date").value, "");
});

test("lost balance response locks the draft, retries the identical payload and clears only after confirmation", async () => {
  const {get, refresh, open, submit, writes, storage} = balanceEditorPanel(async attempt => {
    if (attempt === 1) throw new Error("lost");
    return {ok:true, status:204};
  });
  await refresh();
  open(0);
  get("balance-amount").value = "-0,01";
  get("balance-date").value = "2026-12-03";
  await submit();
  assert.equal(get("balance-form").hidden, false);
  assert.equal(get("balance-amount").disabled, true);
  assert.equal(get("balance-date").disabled, true);
  assert.equal(get("balance-cancel").disabled, true);
  assert.equal(get("balance-submit").textContent, "Repetir saldo");
  const pending = Array.from(storage.values())[0];
  assert.match(pending, /^ACCOUNT_BALANCE:/);
  assert.doesNotMatch(pending, /-0,01|2026-12-03/);
  get("balance-cancel").listeners.click();
  assert.equal(get("balance-form").hidden, false);
  await submit();
  assert.equal(writes.length, 2);
  assert.deepEqual(writes[0], writes[1]);
  assert.equal(get("balance-form").hidden, true);
  assert.equal(get("balance-amount").value, "");
  assert.equal(storage.size, 0);
});

for (const resolution of ["receipt", "cancel", "logout"]) test("balance editor retains or clears its draft correctly after " + resolution, async () => {
  let reply;
  const {app, get, refresh, open, submit, writes, storage} = balanceEditorPanel(
    () => new Promise((resolve, reject) => { reply = reject; }),
    () => ({ok:true, json:async () => ({status:"APPLIED", action:"ACCOUNT_BALANCE"})}));
  await refresh();
  open(0);
  get("balance-amount").value = "17,01";
  get("balance-date").value = "2026-12-03";
  const attempt = submit();
  await waitForTestCallback(() => reply);
  if (resolution === "logout") app.logout();
  reply(new Error("lost"));
  await attempt;
  if (resolution === "receipt") await refresh();
  if (resolution === "cancel") await get("ledger-cancel-pending").listeners.click();
  assert.equal(get("balance-form").hidden, resolution !== "cancel");
  assert.equal(get("balance-amount").value, resolution === "cancel" ? "17,01" : "");
  assert.equal(get("balance-amount").disabled, false);
  assert.equal(storage.size, resolution === "logout" ? 1 : 0);
  assert.equal(writes.length, 1);
});

test("converts decimal input exactly to integer cents", () => {
  assert.equal(parseCents("25,90"), 2590);
  assert.equal(parseCents("0.01"), 1);
  assert.equal(parseCents("100"), 10000);
  assert.equal(parseCents("999999999,99"), 99999999999);
});

test("month navigation crosses years and refuses unsupported boundaries", () => {
  const month = document.getElementById("month");
  const previous = document.getElementById("previous-month").listeners.click;
  const next = document.getElementById("next-month").listeners.click;
  month.value = "2026-01";
  previous();
  assert.equal(month.value, "2025-12");
  next();
  assert.equal(month.value, "2026-01");
  month.value = "0001-01";
  previous();
  assert.equal(month.value, "0001-01");
  assert.match(document.getElementById("global-message").textContent, /mês válido/);
  month.value = "9998-12";
  next();
  assert.equal(month.value, "9998-12");
  month.value = "";
  next();
  assert.equal(month.value, "");
});

function monthPanel(reply = () => null) {
  const urls = [];
  const {app, document} = refundSelectionApp(() => ({ok:true, json:async () => ({candidates:[], more:false})}), {
    fetch: async url => {
      urls.push(url);
      const month = new URL(url, "http://localhost").searchParams.get("month");
      const response = reply(url, month);
      if (response) return response;
      if (url.startsWith("/api/transactions?")) return {ok:true, json:async () => ({
        month, ownerToken:testOwnerToken, currency:"BRL", expensesMinor:125, incomeMinor:535, refunds:[],
        transactions:[
          {id:"A", kind:"EXPENSE", description:"Almoço", date:month + "-02", amountMinor:125, accountId:"a", categoryId:"c", status:"CONFIRMED", revision:0},
          {id:"B", kind:"INCOME", description:"Venda", date:month + "-03", amountMinor:535, accountId:null, categoryId:null, status:"CONFIRMED", revision:0}
        ],
        expensesByCategory:[{categoryId:"c", categoryName:"Comida", parentId:null, parentName:null, amountMinor:125}],
        expensesByAccount:[{accountId:"a", accountName:"Banco", accountKind:"ACCOUNT", amountMinor:125}],
        budgets:[{categoryId:"c", categoryName:"Comida", parentId:null, parentName:null, amountMinor:300, revision:0}]
      })};
      if (url === "/api/accounts") return {ok:true, json:async () => [{id:"a", kind:"ACCOUNT", name:"Banco",
        balanceStatus:"MANUAL", balanceDate:"2026-05-01", balanceMinor:0, currency:"BRL", balanceRevision:0, metadataRevision:0}]};
      if (url.startsWith("/api/recurrences?")) return {ok:true, json:async () => ({month, currency:"BRL", rules:[{
        id:"r", requestId:"req", name:"Aluguel", kind:"EXPENSE", amountMinor:900, day:8, startMonth:"2026-01",
        endMonth:null, active:true, revision:0, forecastDate:month + "-08"
      }]})};
      if (url === "/api/manual-invoices") return {ok:true, json:async () => ({ownerToken:testOwnerToken, currency:"BRL", cards:[], invoices:[]})};
      return {ok:false, status:503};
    }
  });
  const get = id => document.getElementById(id);
  const month = get("month");
  month.value = "2026-12";
  const change = async () => { await month.listeners.change(); await new Promise(resolve => setImmediate(resolve)); };
  return {app, get, month, urls, change};
}

function assertMonthStopped(get) {
  assert.equal(get("loading").hidden, true);
  for (const id of ["expenses", "income", "count"]) assert.equal(get(id).textContent, "—", id);
  for (const id of ["transaction", "budget", "category-report", "account-report", "recurrence", "refund",
    "transfer", "installment", "invoice", "invoice-due", "evolution"]) {
    assert.equal(get(id + "-list").children.length, 0, id);
    if (id !== "transaction") assert.doesNotMatch(get(id + "-status").textContent, /Carregando/, id);
  }
  assert.doesNotMatch(get("due-count").textContent, /Carregando/);
}

test("editing the month immediately removes previous figures and actions, keeping drafts and dated account balances", async () => {
  const {get, month, urls, change} = monthPanel();
  await change();
  assert.equal(get("expenses").textContent, "R$ 1,25");
  assert.equal(get("income").textContent, "R$ 5,35");
  for (const id of ["transaction", "budget", "category-report", "account-report", "recurrence"]) {
    assert.ok(get(id + "-list").children.length, id);
  }
  get("description").value = "Rascunho";
  get("recurrence-name").value = "Outra previsão";
  get("search-transactions").value = "Almoço";
  get("search-transactions").listeners.input();
  const count = urls.length;
  month.value = "2027-01";
  month.listeners.input();
  assertMonthStopped(get);
  assert.equal(urls.length, count);
  assert.equal(get("balance-coverage").textContent, "1 de 1");
  assert.equal(get("description").value, "Rascunho");
  assert.equal(get("recurrence-name").value, "Outra previsão");
  assert.equal(get("search-transactions").value, "");
  get("clear-filters").listeners.click();
  assert.equal(get("transaction-list").children.length, 0);
  await change();
  assert.equal(get("count").textContent, "2 itens");
  assert.match(get("recurrence-list").children[0].children[0].textContent, /08\/01\/2027/);
});

test("an unfinished month response cannot repopulate the panel after input, even when returning to the same month", async () => {
  let finish;
  const {get, month, urls, change} = monthPanel((url, reference) => {
    if (url.startsWith("/api/transactions?")) return {ok:true, json:() => new Promise(resolve => {
      finish = () => resolve({month:reference, ownerToken:testOwnerToken, currency:"BRL", expensesMinor:0, incomeMinor:300,
        transactions:[], refunds:[], expensesByCategory:[], expensesByAccount:[], budgets:[]});
    })};
  });
  const old = change();
  await waitForTestCallback(() => finish);
  for (const value of ["2027-01", "2026-12"]) { month.value = value; month.listeners.input(); }
  finish();
  await old;
  assertMonthStopped(get);
  assert.deepEqual(urls, ["/api/transactions?month=2026-12"]);
});

test("current month returns to the local calendar even from an incomplete reference", async () => {
  const {get, month, urls} = monthPanel();
  month.value = "";
  month.listeners.input();
  const now = new Date();
  await get("current-month").listeners.click();
  const local = `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, "0")}`;
  assert.equal(month.value, local);
  assert.deepEqual(urls.filter(url => url.startsWith("/api/transactions?")), ["/api/transactions?month=" + local]);
});

test("explicit refresh retries a failed month in place and respects the current month field", async () => {
  let unavailable = true;
  const {get, month, urls, change} = monthPanel(url =>
    unavailable && url.startsWith("/api/transactions?") ? {ok:false, status:503} : null);
  get("description").value = "Aguardando registro";
  await change();
  assertMonthStopped(get);
  unavailable = false;
  await get("refresh-month").listeners.click();
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(get("expenses").textContent, "R$ 1,25");
  assert.equal(get("description").value, "Aguardando registro");
  assert.deepEqual(urls.filter(url => url.startsWith("/api/transactions?")), Array(2).fill("/api/transactions?month=2026-12"));
  month.value = "";
  month.listeners.input();
  const before = urls.length;
  await get("refresh-month").listeners.click();
  assert.equal(urls.length, before);
  assertMonthStopped(get);
  assert.match(get("global-message").textContent, /mês válido/);
});

test("an invalid month never reaches the journal, forecast or due report and a corrected month recovers", async () => {
  const {get, month, urls, change} = monthPanel();
  for (const value of ["", "0000-12", "9999-01", "2026-13", "2026-1"]) {
    month.value = value;
    await change();
    assertMonthStopped(get);
    assert.equal(get("global-message").hidden, false);
    assert.match(get("global-message").textContent, /mês válido/);
    await get("recurrence-refresh").listeners.click();
    await get("invoice-refresh").listeners.click();
    await new Promise(resolve => setImmediate(resolve));
    assert.ok(!urls.some(url => url.includes("?month=")));
  }
  month.value = "2027-01";
  await change();
  assert.equal(get("global-message").hidden, true);
  assert.equal(get("expenses").textContent, "R$ 1,25");
});

test("a failed month closes dependent loading states and cannot revive an interrupted account read", async () => {
  let finish;
  const {get, month, change} = monthPanel((url, reference) => {
    if (url === "/api/accounts") return {ok:true, json:() => new Promise(resolve => { finish = resolve; })};
    if (reference === "2027-01") return {ok:false, status:503};
  });
  await change();
  assert.match(get("balance-coverage").textContent, /Carregando/);
  month.value = "2027-01";
  await change();
  finish([]);
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(get("balance-coverage").textContent, "Indisponível");
  assertMonthStopped(get);
  assert.equal(get("global-message").hidden, false);
});

test("an unresolved operation interrupts a month read without leaving spinners or erasing recovery fields", async () => {
  const pending = "BUDGET_SET:" + testOwnerToken + ":" + "a".repeat(96) + ":2026-12:" + testOwnerToken + ":n";
  const storage = new Map([["gastos-ledger-operation:" + testOwnerToken, pending]]);
  const {app, document} = ledgerSessionApp(async () => ({ok:false, status:404}), storage);
  const get = id => document.getElementById(id);
  get("budget-recovery-amount").value = "15,70";
  get("month").value = "2027-01";
  await app.month();
  assertMonthStopped(get);
  assert.equal(get("balance-coverage").textContent, "A confirmar");
  assert.equal(get("budget-recovery").hidden, false);
  assert.match(get("budget-recovery-context").textContent, /2026-12/);
  assert.equal(get("budget-recovery-amount").value, "15,70");
  assert.equal(storage.get("gastos-ledger-operation:" + testOwnerToken), pending);
});

test("editing cancels earlier forecasts and preserves the last confirmed coverage during an account refresh", async () => {
  let delay = false, finishAccounts, finishForecast;
  const {get, month, change} = monthPanel((url, reference) => {
    if (!delay) return;
    if (url === "/api/accounts") return {ok:true, json:() => new Promise(resolve => { finishAccounts = resolve; })};
    if (url.startsWith("/api/recurrences?")) return {ok:true, json:() => new Promise(resolve => {
      finishForecast = () => resolve({month:reference, currency:"BRL", rules:[]});
    })};
  });
  await change();
  delay = true;
  await change();
  assert.match(get("balance-coverage").textContent, /Carregando/);
  month.value = "2027-01";
  month.listeners.input();
  const message = get("recurrence-status").textContent;
  assert.match(message, /Mês alterado/);
  finishAccounts([]);
  finishForecast();
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(get("balance-coverage").textContent, "1 de 1");
  assert.equal(get("account-list").children.length, 1);
  assert.equal(get("recurrence-status").textContent, message);
});

function submitNovemberEntry(get) {
  get("date").value = "2026-11-05";
  get("description").value = "Almoço";
  get("kind").value = "EXPENSE";
  get("amount").value = "1,23";
  return get("transaction-form").listeners.submit({preventDefault() {}});
}

async function delayedEntry() {
  let finish;
  const {document, sent, storage} = ledgerSessionApp(async (url, options) => {
    if (url === "/api/transactions" && options.method === "POST") return new Promise(resolve => { finish = resolve; });
    return {ok:false, status:404};
  });
  const get = id => document.getElementById(id);
  const saving = submitNovemberEntry(get);
  await waitForTestCallback(() => finish);
  const confirm = () => { finish({ok:true, status:201}); return saving; };
  const choose = async value => {
    get("month").value = value;
    get("month").listeners.input();
    await get("month").listeners.change();
  };
  return {get, sent, storage, choose, confirm};
}

function mockEntryDefaults(document) {
  const get = id => document.getElementById(id);
  get("transaction-form").reset = () => {
    for (const id of ["description", "amount", "date"]) get(id).value = "";
    get("kind").value = "EXPENSE";
  };
}

async function newEntryDraftPanel({lose = false, failAt = 0, receiptStatus = null, beforeHeaders, initialOperation, cancelResponse} = {}) {
  const item = {id:"00000000-0000-4000-8000-000000000012", description:"Existente", amountMinor:550,
    kind:"EXPENSE", date:"2026-12-02", status:"CONFIRMED", revision:3};
  let creates = 0, loads = 0;
  const listeners = [], posts = [];
  const saved = new Map();
  if (initialOperation) saved.set("gastos-ledger-operation:" + testOwnerToken, initialOperation);
  const window = {addEventListener(type, f) { if (type === "storage") listeners.push(f); }};
  const {document, app, storage, sent} = ledgerSessionApp(async (url, options) => {
    if (url === "/api/transactions" && options.method === "POST") {
      creates++;
      posts.push({id:options.headers["Idempotency-Key"], owner:options.headers["X-Ledger-Context"], body:JSON.parse(options.body)});
      if (lose) throw new Error("lost reply");
      return {ok:true, status:201};
    }
    if (url.startsWith("/api/ledger-operations/")) {
      if (url.endsWith("/cancel") && options.method === "PUT") return cancelResponse ? cancelResponse() : {ok:true, status:204};
      const status = typeof receiptStatus === "function" ? receiptStatus(url) : receiptStatus;
      if (status) return {ok:false, status};
      return {ok:true, json:async () => ({status:"APPLIED", action:"CREATE"})};
    }
    return {ok:false, status:404};
  }, saved, {window, crypto:webcrypto, beforeHeaders, monthResponse:async () => ++loads === failAt ? {ok:false, status:503} : ({ok:true, json:async () => ({
    month:"2026-12", currency:"BRL", ownerToken:testOwnerToken, expensesMinor:550, incomeMinor:0,
    transactions:[item], refunds:[], expensesByCategory:[], budgets:[]
  })})});
  const get = id => document.getElementById(id);
  const form = get("transaction-form");
  get("kind").value = "EXPENSE";
  mockEntryDefaults(document);
  const type = (id, value) => {
    get(id).value = value;
    form.listeners.input?.({target:get(id)});
  };
  await app.month();
  const otherTab = newValue => {
    const key = "gastos-ledger-operation:" + testOwnerToken;
    const oldValue = storage.get(key) || null;
    if (newValue) storage.set(key, newValue);
    else storage.delete(key);
    for (const notify of listeners) notify({key, oldValue, newValue});
  };
  return {get, app, type, storage, otherTab, posts, sent, creates:() => creates,
    submit:() => form.listeners.submit({preventDefault() {}}),
    edit:() => get("transaction-list").children[0].children[3].listeners.click(),
    discard:() => get("cancel-edit").listeners.click()};
}

for (const [field, value] of [["description","Rascunho"], ["amount","1,"], ["kind","INCOME"],
    ["date","2001-08-29"], ["date",""]]) {
  test("new entry draft protects a partial field " + field + "=" + value, async () => {
    const panel = await newEntryDraftPanel();
    panel.type(field, value);
    await panel.app.month();
    panel.edit();
    assert.equal(panel.get(field).value, value);
    assert.match(panel.get("form-message").textContent, /rascunho/);
    assert.equal(panel.get("cancel-edit").hidden, false);
    assert.equal(panel.get("cancel-edit").textContent, "Descartar rascunho");
    panel.discard();
    assert.equal(panel.get("cancel-edit").hidden, true);
    panel.edit();
    assert.equal(panel.get("description").value, "Existente");
    assert.equal(panel.get("cancel-edit").textContent, "Cancelar edição");
    panel.discard();
    assert.equal(panel.get("description").value, "");
    assert.equal(panel.creates(), 0);
  });
}

test("the overview shortcut names the active entry form without discarding or submitting it", async () => {
  const panel = await newEntryDraftPanel();
  const shortcut = panel.get("entry-shortcut");
  assert.equal(shortcut.textContent, "Adicionar lançamento");
  panel.type("amount", "1,");
  assert.equal(shortcut.textContent, "Continuar rascunho");
  panel.edit();
  assert.equal(panel.get("amount").value, "1,");
  assert.equal(shortcut.textContent, "Continuar rascunho");
  panel.discard();
  assert.equal(shortcut.textContent, "Adicionar lançamento");
  panel.edit();
  assert.equal(shortcut.textContent, "Continuar edição");
  panel.type("description", "Texto diferente");
  assert.equal(shortcut.textContent, "Continuar edição");
  panel.discard();
  assert.equal(shortcut.textContent, "Adicionar lançamento");
  assert.equal(panel.creates(), 0);
});

test("new entry draft updates discard when another tab starts and resolves a creation", async () => {
  const panel = await newEntryDraftPanel();
  panel.type("description", "Outra compra");
  assert.equal(panel.get("cancel-edit").hidden, false);
  panel.otherTab("CREATE:00000000-0000-4000-8000-000000000018:" + "a".repeat(64));
  assert.equal(panel.get("cancel-edit").hidden, true);
  panel.otherTab(null);
  assert.equal(panel.get("cancel-edit").hidden, true);
  await panel.app.month();
  assert.equal(panel.get("description").value, "Outra compra");
  assert.equal(panel.get("cancel-edit").hidden, false);
  assert.equal(panel.creates(), 0);
});

test("new entry draft waits for the original receipt when another tab clears storage", async () => {
  const panel = await newEntryDraftPanel({lose:true});
  panel.type("description", "Primeira");
  panel.type("amount", "1,00");
  await panel.submit();
  assert.equal(panel.storage.size, 1);
  panel.storage.clear();
  panel.type("amount", "2,");
  assert.equal(panel.get("cancel-edit").hidden, true);
  panel.discard();
  assert.equal(panel.get("amount").value, "2,");
  await panel.app.month();
  assert.equal(panel.get("amount").value, "2,");
  assert.equal(panel.get("cancel-edit").hidden, false);
  panel.discard();
  assert.equal(panel.get("amount").value, "");
  assert.equal(panel.creates(), 1);
});

for (const [field, partial, restored] of [
  ["description", "", "Primeira"], ["amount", "1,0", "1,00"], ["kind", "INCOME", "EXPENSE"],
  ["date", "", "2026-12-04"], ["blur"], ["later notice"]
]) {
  test("the originating tab checks fresh input before clearing a creation receipt: " + field, async () => {
    const panel = await newEntryDraftPanel({lose:true});
    panel.type("description", "Primeira");
    panel.type("amount", "1,00");
    panel.type("date", "2026-12-04");
    await panel.submit();
    assert.equal(panel.storage.size, 1);
    panel.otherTab(null);
    if (field === "later notice") {
      panel.type("amount", "1,0");
      panel.type("amount", "1,00");
      panel.otherTab("CREATE:00000000-0000-4000-8000-000000000018:" + "a".repeat(64));
      panel.otherTab(null);
    } else if (field !== "blur") {
      panel.type(field, partial);
      panel.type(field, restored);
    }
    panel.get("transaction-form").listeners.change({target:panel.get(partial === undefined ? "amount" : field)});
    await panel.app.month();
    assert.equal(panel.get("description").value, field === "blur" ? "" : "Primeira");
    assert.equal(panel.get("amount").value, field === "blur" ? "" : "1,00");
    if (field !== "blur") {
      assert.equal(panel.get("date").value, "2026-12-04");
      assert.equal(panel.get("kind").value, "EXPENSE");
    }
    assert.equal(panel.get("cancel-edit").hidden, field === "blur");
    assert.equal(panel.get("ledger-cancel-pending").hidden, true);
    assert.equal(panel.storage.size, 0);
    assert.equal(panel.creates(), 1);
  });
}

async function entryWithMatchingNotice(options) {
  const first = await newEntryDraftPanel({lose:true});
  const second = await newEntryDraftPanel(options);
  for (const panel of [first, second]) {
    panel.type("description", "Primeira");
    panel.type("amount", "1,00");
    panel.type("date", "2026-12-04");
  }
  await first.submit();
  second.otherTab([...first.storage.values()][0]);
  return second;
}

test("observed creation still requires its receipt after storage is cleared without a key event", async () => {
  const reads = [];
  let status = 404;
  const panel = await entryWithMatchingNotice({receiptStatus:url => { reads.push(url); return status; }});
  const request = [...panel.storage.values()][0].split(":")[1];
  await panel.app.month();
  panel.storage.clear();
  await panel.app.month();
  await panel.submit();
  assert.equal(panel.creates(), 0);
  assert.equal(panel.storage.size, 0);
  assert.equal(panel.get("description").value, "Primeira");
  assert.equal(panel.get("cancel-edit").hidden, true);
  assert.deepEqual(reads, Array(2).fill("/api/ledger-operations/" + request));
  status = null;
  await panel.app.month();
  assert.equal(panel.get("description").value, "");
  assert.equal(panel.creates(), 0);
});

test("observed creation cannot send before the storage event and receipt lookup", async () => {
  const first = await entryWithMatchingNotice();
  const panel = await newEntryDraftPanel({receiptStatus:404});
  panel.type("description", "Primeira");
  panel.type("amount", "1,00");
  panel.type("date", "2026-12-04");
  const [key, operation] = [...first.storage.entries()][0];
  panel.storage.set(key, operation);
  await panel.submit();
  assert.equal(panel.creates(), 0);
  assert.equal(panel.storage.get(key), operation);
  assert.match(panel.get("form-message").textContent, /Atualize o mês/);
  await panel.app.month();
  await panel.submit();
  assert.equal(panel.creates(), 1);
  assert.equal(panel.posts[0].id, operation.split(":")[1]);
});

for (const stage of ["digest", "headers"]) {
  for (const change of ["new", "removed", "replaced"]) {
    test("creation checks its original key during " + stage + " when " + change, async () => {
      const key = "gastos-ledger-operation:" + testOwnerToken;
      const different = "CREATE:00000000-0000-4000-8000-000000000099:" + "a".repeat(64);
      const replace = () => change === "removed" ? panel.storage.clear() : panel.storage.set(key, different);
      let checking = false;
      const panel = await newEntryDraftPanel({lose:true, beforeHeaders() {
        if (checking && stage === "headers") replace();
      }});
      panel.type("description", "Primeira");
      panel.type("amount", "1,00");
      panel.type("date", "2026-12-04");
      if (change !== "new") await panel.submit();
      const count = panel.creates();
      checking = true;
      const attempt = panel.submit();
      if (stage === "digest") replace();
      await attempt;
      assert.equal(panel.creates(), count);
      assert.deepEqual([...panel.storage.values()], change === "removed" ? [] : [different]);
      assert.equal(panel.get("description").value, "Primeira");
      assert.match(panel.get("form-message").textContent, /Atualize o mês/);
    });
  }
}

for (const scenario of ["refresh", "month change", "pending", "unavailable", "replaced", "logout"]) {
  test("a fresh creation during CSRF handles a receipt lookup on " + scenario, async () => {
    let release, complete;
    const posts = [];
    const {app, document, sent, storage} = ledgerSessionApp(async (url, options) => {
      if (url === "/api/transactions" && options.method === "POST") {
        posts.push(options.headers["Idempotency-Key"]);
        return {ok:true, status:201};
      }
      if (url.startsWith("/api/ledger-operations/") && scenario === "pending") {
        return new Promise(resolve => { complete = () => resolve({ok:false, status:404}); });
      }
      return {ok:false, status:scenario === "unavailable" ? 503 : 404};
    }, new Map(), {beforeHeaders:() => new Promise(resolve => { release = resolve; })});
    const get = id => document.getElementById(id);
    mockEntryDefaults(document);
    const saving = submitNovemberEntry(get);
    await waitForTestCallback(() => release);
    const [key, operation] = [...storage][0];
    const id = operation.split(":")[1];
    const month = scenario === "month change" ? "2027-01" : "2026-12";
    get("month").value = month;
    const refresh = scenario === "month change" ? get("month").listeners.change() : get("refresh-month").listeners.click();
    if (scenario === "pending") await waitForTestCallback(() => complete);
    else await refresh;
    assert.equal(sent.filter(item => item.url === "/api/ledger-operations/" + id).length, 1);
    const replaced = "CREATE:00000000-0000-4000-8000-000000000098:" + "a".repeat(64);
    if (scenario === "replaced") storage.set(key, replaced);
    if (scenario === "logout") { app.logout(); app.session(testOwnerToken); }
    release();
    await saving;
    if (complete) { complete(); await refresh; }
    if (scenario === "refresh" || scenario === "month change") {
      assert.deepEqual(posts, [id]);
      assert.equal(storage.size, 0);
      assert.equal(get("month").value, month);
      assert.equal(get("description").value, "");
      assert.equal(get("ledger-cancel-pending").hidden, true);
    } else {
      assert.deepEqual(posts, []);
      assert.equal(storage.get(key), scenario === "replaced" ? replaced : operation);
      if (scenario !== "logout") assert.equal(get("description").value, "Almoço");
    }
  });
}

test("a receipt error blocks even the originating tab until a fresh lookup", async () => {
  let status = 503;
  const panel = await newEntryDraftPanel({lose:true, receiptStatus:() => status});
  panel.type("description", "Primeira");
  panel.type("amount", "1,00");
  panel.type("date", "2026-12-04");
  await panel.submit();
  assert.equal(panel.creates(), 1);
  await panel.app.month();
  await panel.submit();
  assert.equal(panel.creates(), 1);
  assert.equal(panel.get("amount").value, "1,00");
  status = 404;
  await panel.app.month();
  await panel.submit();
  assert.equal(panel.creates(), 2);
  assert.deepEqual(panel.posts[1], panel.posts[0]);
});

test("a fresh creation during CSRF cannot reuse a removed and restored reservation after a new 404", async () => {
  let release;
  const panel = await newEntryDraftPanel({receiptStatus:404,
    beforeHeaders:() => new Promise(resolve => { release = resolve; })});
  const sending = submitNovemberEntry(panel.get);
  await waitForTestCallback(() => release);
  const [key, original] = [...panel.storage][0];
  panel.otherTab(null);
  panel.otherTab(original);
  await panel.app.month();
  release();
  await sending;
  assert.equal(panel.creates(), 0);
  assert.equal(panel.storage.get(key), original);
  assert.equal(panel.get("description").value, "Almoço");
});

test("a failed header lookup keeps a creation visibly pending until cancellation", async () => {
  let fail = true;
  const panel = await newEntryDraftPanel({receiptStatus:404, beforeHeaders() {
    if (fail) throw new Error("Unavailable");
  }});
  panel.type("description", "Primeira");
  panel.type("amount", "1,00");
  panel.type("date", "2026-12-04");
  await panel.submit();
  assert.equal(panel.creates(), 0);
  assert.equal(panel.storage.size, 1);
  assert.equal(panel.get("ledger-cancel-pending").hidden, false);
  assert.equal(panel.get("cancel-edit").hidden, true);
  fail = false;
  await panel.get("ledger-cancel-pending").listeners.click();
  assert.equal(panel.storage.size, 0);
  assert.equal(panel.get("description").value, "Primeira");
  assert.equal(panel.get("cancel-edit").hidden, false);
});

test("observed creation retries only its original key after a missing receipt", async () => {
  const panel = await entryWithMatchingNotice({receiptStatus:404});
  await panel.submit();
  assert.equal(panel.creates(), 0);
  assert.match(panel.get("form-message").textContent, /Atualize o mês/);
  assert.equal(panel.get("cancel-edit").hidden, true);
  await panel.app.month();
  assert.equal(panel.creates(), 0);
  const operation = [...panel.storage.values()][0];
  panel.type("description", "Outra");
  await panel.submit();
  assert.equal(panel.creates(), 0);
  assert.match(panel.get("form-message").textContent, /mesmos dados/);
  assert.equal(panel.get("description").value, "Outra");
  panel.type("description", "Primeira");
  await panel.submit();
  assert.equal(panel.creates(), 1);
  assert.equal(panel.posts[0].id, operation.split(":")[1]);
  assert.equal(panel.posts[0].owner, testOwnerToken);
  assert.deepEqual(panel.posts[0].body, {date:"2026-12-04", description:"Primeira", amountMinor:100, kind:"EXPENSE"});
  assert.equal(panel.storage.size, 0);
  assert.equal(panel.get("description").value, "");
});

test("observed creation retains the same key through another lost retry", async () => {
  const panel = await entryWithMatchingNotice({receiptStatus:404, lose:true});
  const operation = [...panel.storage.values()][0];
  await panel.app.month();
  await panel.submit();
  await panel.submit();
  assert.deepEqual(panel.posts.map(post => post.id), [operation.split(":")[1], operation.split(":")[1]]);
  assert.equal([...panel.storage.values()][0], operation);
  assert.equal(panel.get("description").value, "Primeira");
});

for (const initialStatus of [404, 503]) {
  test("a tab opened after a creation needs a current receipt check, initial status " + initialStatus, async () => {
    const original = await newEntryDraftPanel({lose:true});
    original.type("description", "Primeira");
    original.type("amount", "1,00");
    original.type("date", "2026-12-04");
    await original.submit();
    const operation = [...original.storage.values()][0];
    let status = initialStatus;
    const panel = await newEntryDraftPanel({initialOperation:operation, receiptStatus:() => status});
    panel.type("description", "Primeira");
    panel.type("amount", "1,00");
    panel.type("date", "2026-12-04");
    status = 503;
    await panel.app.month();
    await panel.submit();
    assert.equal(panel.creates(), 0);
    assert.equal(panel.get("amount").value, "1,00");
    assert.equal([...panel.storage.values()][0], operation);
    status = 404;
    await panel.app.month();
    assert.equal(panel.creates(), 0);
    await panel.submit();
    assert.deepEqual(panel.posts.map(post => post.id), [operation.split(":")[1]]);
    assert.equal(panel.storage.size, 0);
  });
}

test("observed creation resolves the tab's own earlier submission before retry", async () => {
  const seen = [];
  let firstId;
  const panel = await newEntryDraftPanel({lose:true, receiptStatus:url => {
    const id = url.split("/").at(-1);
    seen.push(id);
    return id === firstId ? null : 404;
  }});
  panel.type("description", "Antiga");
  panel.type("amount", "2,00");
  panel.type("date", "2026-12-04");
  await panel.submit();
  firstId = panel.posts[0].id;
  panel.otherTab(null);
  const other = await newEntryDraftPanel({lose:true});
  other.type("description", "Nova");
  other.type("amount", "2,00");
  other.type("date", "2026-12-04");
  await other.submit();
  const operation = [...other.storage.values()][0];
  panel.otherTab(operation);
  panel.type("description", "Nova");
  await panel.app.month();
  const currentId = operation.split(":")[1];
  assert.deepEqual(seen, [firstId, currentId]);
  assert.equal(panel.creates(), 1);
  assert.equal(panel.get("description").value, "Nova");
  await panel.submit();
  assert.deepEqual(panel.posts.map(post => post.id), [firstId, currentId]);
  assert.equal([...panel.storage.values()][0], operation);
});

test("observed creation keeps new typing when an older receipt arrives after retry", async () => {
  const prior = await newEntryDraftPanel({lose:true});
  prior.type("description", "Anterior");
  prior.type("amount", "2,00");
  prior.type("date", "2026-12-05");
  await prior.submit();
  const oldKey = [...prior.storage.values()][0];
  const seen = [];
  const panel = await entryWithMatchingNotice({receiptStatus:url => {
    const id = url.split("/").at(-1);
    seen.push(id);
    if (id !== oldKey.split(":")[1]) return 404;
    panel.type("description", "Anterior ");
    panel.type("amount", "2,00");
    panel.type("date", "2026-12-05");
    return null;
  }});
  const current = [...panel.storage.values()][0];
  panel.otherTab(oldKey);
  panel.otherTab(null);
  panel.otherTab(current);
  await panel.app.month();
  await panel.submit();
  assert.deepEqual(panel.posts.map(post => post.id), [current.split(":")[1]]);
  assert.deepEqual(seen, [current.split(":")[1], oldKey.split(":")[1]]);
  assert.equal(panel.get("description").value, "Anterior ");
  assert.equal(panel.get("amount").value, "2,00");
  assert.equal(panel.get("cancel-edit").hidden, false);
});

test("observed creation checks the shared key first and still reads the earlier receipt", async () => {
  const seen = [];
  const prior = "00000000-0000-4000-8000-000000000098";
  const panel = await entryWithMatchingNotice({receiptStatus:url => {
    const id = url.split("/").at(-1);
    seen.push(id);
    return id === prior ? null : 404;
  }});
  const operation = [...panel.storage.values()][0];
  panel.otherTab("CREATE:" + prior + ":" + "a".repeat(64));
  panel.otherTab(null);
  panel.otherTab(operation);
  await panel.app.month();
  await panel.submit();
  const id = operation.split(":")[1];
  assert.deepEqual(panel.posts.map(post => post.id), [id]);
  assert.deepEqual(seen, [id, prior]);
  assert.equal(panel.storage.size, 0);
});

for (const replace of [false, true]) {
  test("observed creation checks storage after preparing request headers, replace=" + replace, async () => {
    const other = "CREATE:00000000-0000-4000-8000-000000000099:" + "a".repeat(64);
    let panel;
    panel = await entryWithMatchingNotice({receiptStatus:404, beforeHeaders() {
      if (replace) panel.otherTab(other);
      else panel.storage.clear();
    }});
    await panel.app.month();
    await panel.submit();
    assert.equal(panel.creates(), 0);
    assert.equal(panel.get("description").value, "Primeira");
    assert.deepEqual([...panel.storage.values()], replace ? [other] : []);
    assert.match(panel.get("form-message").textContent, /Atualize o mês/);
  });
}

test("observed creation still rejects other operations and clears a confirmed cancellation", async () => {
  const panel = await entryWithMatchingNotice({receiptStatus:404});
  await panel.app.month();
  await assert.rejects(panel.app.write("DELETE", {action:"DELETE"}), /Atualize o mês/);
  assert.equal(panel.storage.size, 1);
  await panel.get("ledger-cancel-pending").listeners.click();
  assert.equal(panel.storage.size, 0);
  assert.equal(panel.creates(), 0);
  assert.equal(panel.get("description").value, "Primeira");
  assert.equal(panel.get("cancel-edit").hidden, false);
});

for (const timing of ["after a storage event", "before the storage event", "during header lookup"]) {
  test("ledger cancellation never targets a replacement " + timing, async () => {
    const key = "gastos-ledger-operation:" + testOwnerToken;
    const replacement = "CREATE:00000000-0000-4000-8000-000000000098:" + "a".repeat(64);
    let onHeaders;
    const panel = await entryWithMatchingNotice({receiptStatus:404, beforeHeaders:() => onHeaders?.()});
    await panel.app.month();
    const cancel = panel.get("ledger-cancel-pending");
    assert.equal(cancel.hidden, false);
    if (timing === "after a storage event") panel.otherTab(replacement);
    else if (timing === "before the storage event") panel.storage.set(key, replacement);
    else onHeaders = () => panel.storage.set(key, replacement);
    await cancel.listeners.click();
    assert.equal(panel.sent.some(request => request.url.endsWith("/cancel")), false);
    assert.equal(panel.storage.get(key), replacement);
    assert.equal(cancel.hidden, true);
    assert.match(panel.get("form-message").textContent, /Atualize o mês/);
    assert.equal(panel.get("description").value, "Primeira");
    onHeaders = null;
    await panel.app.month();
    assert.equal(cancel.hidden, false);
    await cancel.listeners.click();
    assert.deepEqual(panel.sent.filter(request => request.url.endsWith("/cancel")).map(request => request.url),
      ["/api/ledger-operations/" + replacement.split(":")[1] + "/cancel"]);
    assert.equal(panel.storage.size, 0);
  });
}

for (const outcome of ["canceled", "applied", "replaced", "removed", "reappeared", "logout"]) {
  test("ledger cancellation reconciles a refreshed receipt after sending when " + outcome, async () => {
    let release, applied = false;
    const panel = await entryWithMatchingNotice({receiptStatus:() => applied ? null : 404,
      cancelResponse:() => new Promise(resolve => { release = resolve; })});
    await panel.app.month();
    const [key, pending] = [...panel.storage][0];
    const cancel = panel.get("ledger-cancel-pending");
    const sending = cancel.listeners.click();
    await waitForTestCallback(() => release);
    const replacement = "CREATE:00000000-0000-4000-8000-000000000098:" + "b".repeat(64);
    if (outcome === "replaced") panel.otherTab(replacement);
    if (outcome === "removed") panel.otherTab(null);
    if (outcome === "reappeared") { panel.otherTab(null); panel.otherTab(pending); }
    if (outcome === "logout") { panel.app.logout(); panel.app.session(testOwnerToken); }
    if (outcome !== "removed" && outcome !== "logout") await panel.app.month();
    applied = outcome === "applied";
    release({ok:!applied, status:applied ? 409 : 204});
    await sending;
    assert.deepEqual(panel.sent.filter(request => request.method === "PUT").map(request => request.url),
      ["/api/ledger-operations/" + pending.split(":")[1] + "/cancel"]);
    assert.equal(panel.creates(), 0);
    if (outcome === "canceled" || applied) {
      assert.equal(panel.storage.size, 0);
      assert.equal(cancel.hidden, true);
      assert.equal(panel.get("description").value, applied ? "" : "Primeira");
      assert.match(panel.get("form-message").textContent, applied ? /confirmada/ : /cancelada/);
    } else {
      assert.equal(panel.storage.get(key), outcome === "replaced" ? replacement : outcome === "removed" ? undefined : pending);
      assert.doesNotMatch(panel.get("form-message").textContent, /Operação cancelada/);
      if (outcome === "replaced") assert.equal(cancel.hidden, false);
    }
  });
}

test("ledger cancellation requires the original button before sending even after another 404", async () => {
  let release;
  const panel = await entryWithMatchingNotice({receiptStatus:404,
    beforeHeaders:() => new Promise(resolve => { release = resolve; })});
  await panel.app.month();
  const original = [...panel.storage];
  const sending = panel.get("ledger-cancel-pending").listeners.click();
  await waitForTestCallback(() => release);
  await panel.app.month();
  release();
  await sending;
  assert.equal(panel.sent.some(request => request.url.endsWith("/cancel")), false);
  assert.deepEqual([...panel.storage], original);
  assert.equal(panel.get("ledger-cancel-pending").hidden, false);
});

test("ledger cancellation rechecks the displayed operation after waiting for the lock", async () => {
  const key = "gastos-ledger-operation:" + testOwnerToken;
  const old = "DELETE:" + testOwnerToken + ":" + "a".repeat(64);
  const next = "IMPORT:" + testOwnerToken + ":" + "b".repeat(64);
  let resume;
  const navigator = {locks:{request:(_name, _options, callback) => new Promise((resolve, reject) => {
    resume = () => callback({}).then(resolve, reject);
  })}};
  const panel = ledgerSessionApp(async () => ({ok:false, status:404}), new Map([[key, old]]), {navigator});
  await panel.app.month();
  const cancel = panel.document.getElementById("ledger-cancel-pending");
  assert.equal(cancel.hidden, false);
  const click = cancel.listeners.click();
  panel.storage.set(key, next);
  await resume();
  await click;
  assert.equal(panel.sent.some(request => request.method === "PUT"), false);
  assert.equal(panel.storage.get(key), next);
  assert.equal(cancel.hidden, true);
});

test("ledger cancellation stops after logout during header lookup even for the same owner", async () => {
  let onHeaders;
  const panel = await entryWithMatchingNotice({receiptStatus:404, beforeHeaders:() => onHeaders?.()});
  await panel.app.month();
  const original = [...panel.storage];
  onHeaders = () => { panel.app.logout(); panel.app.session(testOwnerToken); };
  await panel.get("ledger-cancel-pending").listeners.click();
  assert.equal(panel.sent.some(request => request.method === "PUT"), false);
  assert.deepEqual([...panel.storage], original);
  assert.equal(panel.get("ledger-cancel-pending").hidden, true);
});

test("observed creation does not restore a key removed while preparing the retry", async () => {
  const panel = await entryWithMatchingNotice({receiptStatus:404});
  await panel.app.month();
  const pending = panel.submit();
  panel.storage.clear();
  await pending;
  assert.equal(panel.creates(), 0);
  assert.equal(panel.storage.size, 0);
  assert.equal(panel.get("amount").value, "1,00");
});

test("observed creation needs a valid receipt lookup and the same session", async () => {
  for (const receiptStatus of [401, 403, 503]) {
    const panel = await entryWithMatchingNotice({receiptStatus});
    const before = [...panel.storage.entries()];
    await panel.app.month();
    await panel.submit();
    assert.deepEqual([...panel.storage.entries()], before);
    assert.equal(panel.creates(), 0);
  }
});

for (const change of ["removed", "replaced", "notice", "stale", "logout"]) {
  test("observed creation discards permission to retry when " + change, async () => {
    const opt = {status:404};
    const panel = await entryWithMatchingNotice({receiptStatus:() => opt.status});
    await panel.app.month();
    const [key, operation] = [...panel.storage.entries()][0];
    if (change === "removed") panel.storage.clear();
    if (change === "replaced") panel.storage.set(key, operation.replace(operation.split(":")[1], "00000000-0000-4000-8000-000000000099"));
    if (change === "notice") panel.otherTab(null);
    if (change === "stale") {
      opt.status = 503;
      await panel.app.month();
    }
    if (change === "logout") panel.app.logout();
    const after = [...panel.storage.entries()];
    await panel.submit();
    assert.equal(panel.creates(), 0);
    assert.deepEqual([...panel.storage.entries()], after);
    if (change !== "logout") assert.equal(panel.get("description").value, "Primeira");
  });
}

test("a change event without new input still clears the matching entry on another tab's receipt", async () => {
  const second = await entryWithMatchingNotice();
  second.otherTab(null);
  second.get("transaction-form").listeners.change({target:second.get("amount")});
  await second.app.month();
  assert.equal(second.get("description").value, "");
  assert.equal(second.get("amount").value, "");
  assert.equal(second.get("cancel-edit").hidden, true);
  assert.equal(second.creates(), 0);
});

for (const [field, partial, restored] of [["description", "", "Primeira"], ["amount", "1,0", "1,00"]]) {
  test("a receipt keeps the matching " + field + " retyped after another tab's notice", async () => {
    const second = await entryWithMatchingNotice();
    second.type(field, partial);
    second.type(field, restored);
    second.otherTab(null);
    second.get("transaction-form").listeners.change({target:second.get(field)});
    await second.app.month();
    assert.equal(second.get("description").value, "Primeira");
    assert.equal(second.get("amount").value, "1,00");
    assert.equal(second.get("date").value, "2026-12-04");
    assert.equal(second.get("cancel-edit").hidden, false);
    assert.equal(second.creates(), 0);
  });
}

for (const timing of ["pending", "settled"]) {
  for (const [description, amount] of [["Primeira ", "1,00"], ["Primeira", "1,0"], ["Primeira", "1,00"]]) {
    test("new entry draft typed after another tab's notice survives " + JSON.stringify([timing, description, amount]), async () => {
      const first = await newEntryDraftPanel({lose:true});
      const second = await newEntryDraftPanel();
      first.type("description", "Primeira");
      first.type("amount", "1,00");
      first.type("date", "2026-12-04");
      await first.submit();
      const operation = [...first.storage.values()][0];
      second.otherTab(operation);
      if (timing === "settled") second.otherTab(null);
      second.type("description", description);
      second.type("amount", amount);
      second.type("date", "2026-12-04");
      if (timing === "pending") second.otherTab(null);
      await second.app.month();
      assert.equal(second.creates(), 0);
      assert.equal(second.get("description").value, description);
      assert.equal(second.get("amount").value, amount);
      assert.equal(second.get("date").value, "2026-12-04");
      assert.equal(second.get("cancel-edit").hidden, false);
    });
  }
}

test("new entry draft returns to a clean form after a successful creation or logout", async () => {
  const panel = await newEntryDraftPanel();
  panel.type("description", "Rascunho");
  panel.type("amount", "1,00");
  await panel.submit();
  assert.equal(panel.creates(), 1);
  assert.equal(panel.get("cancel-edit").hidden, true);
  panel.type("description", "Outra");
  assert.equal(panel.get("cancel-edit").hidden, false);
  panel.app.logout();
  assert.equal(panel.get("description").value, "");
  assert.equal(panel.get("cancel-edit").hidden, true);
});

for (const changed of [true, false]) {
  test("new entry draft keeps recovery independent of discard, changed=" + changed, async () => {
    const panel = await newEntryDraftPanel({lose:true});
    panel.type("description", "Primeira");
    panel.type("amount", "1,00");
    await panel.submit();
    assert.equal(panel.storage.size, 1);
    panel.discard();
    assert.equal(panel.get("description").value, "Primeira");
    assert.equal(panel.storage.size, 1);
    if (changed) panel.type("description", "Segunda");
    await panel.app.month();
    assert.equal(panel.get("description").value, changed ? "Segunda" : "");
    assert.equal(panel.get("cancel-edit").hidden, !changed);
    assert.equal(panel.storage.size, 0);
    if (changed) panel.discard();
    assert.equal(panel.get("description").value, "");
    assert.equal(panel.creates(), 1);
  });
}

for (const outcome of ["empty month", "failed refresh", "applied before failed refresh"]) {
  test("new entry draft updates actions on settlement with " + outcome, async () => {
    const receipt = outcome.startsWith("applied");
    const panel = await newEntryDraftPanel({lose:true, failAt:receipt ? 3 : 2});
    panel.type("description", "Primeira");
    panel.type("amount", "1,00");
    await panel.submit();
    panel.type("amount", "2,");
    assert.equal(panel.get("ledger-cancel-pending").hidden, false);
    assert.equal(panel.get("cancel-edit").hidden, true);
    if (outcome === "empty month") panel.get("month").value = "";
    if (receipt) await panel.app.month();
    else await panel.get("ledger-cancel-pending").listeners.click();
    assert.equal(panel.storage.size, 0);
    assert.equal(panel.get("amount").value, "2,");
    assert.equal(panel.get("ledger-cancel-pending").hidden, true);
    assert.equal(panel.get("cancel-edit").hidden, false);
    assert.equal(panel.get("cancel-edit").textContent, "Descartar rascunho");
    panel.discard();
    assert.equal(panel.get("amount").value, "");
    assert.equal(panel.creates(), 1);
  });
}

for (const [field, value] of [["description", "Primeira "], ["amount", "1,0"]]) {
  test("new entry draft retains raw " + field + " after retry and receipt", async () => {
    const panel = await newEntryDraftPanel({lose:true});
    panel.type("description", "Primeira");
    panel.type("amount", "1,00");
    await panel.submit();
    const operation = [...panel.storage.values()][0];
    assert.ok(operation);
    panel.type(field, value);
    await panel.submit();
    assert.equal([...panel.storage.values()][0], operation);
    await panel.app.month();
    assert.equal(panel.storage.size, 0);
    assert.equal(panel.get(field).value, value);
    assert.equal(panel.get("cancel-edit").hidden, false);
    assert.equal(panel.creates(), 2);
  });

  test("new entry draft retains raw " + field + " on a creation receipt", async () => {
    const panel = await newEntryDraftPanel({lose:true});
    panel.type("description", "Primeira");
    panel.type("amount", "1,00");
    await panel.submit();
    panel.type(field, value);
    await panel.app.month();
    assert.equal(panel.storage.size, 0);
    assert.equal(panel.get(field).value, value);
    assert.equal(panel.get("cancel-edit").hidden, false);
    assert.equal(panel.creates(), 1);
  });
}

test("a saved entry cannot replace a different month explicitly chosen during submission", async () => {
  const {get, sent, storage, choose, confirm} = await delayedEntry();
  await choose("2027-01");
  assert.match(get("form-message").textContent, /não confirmada/);
  await confirm();
  assert.doesNotMatch(get("form-message").textContent, /não confirmada|repita|cancele/i);
  assert.equal(get("month").value, "2027-01");
  assert.equal(sent.filter(r => r.url.startsWith("/api/transactions?")).at(-1).url, "/api/transactions?month=2027-01");
  assert.equal(sent.filter(request => request.method === "POST").length, 1);
  assert.equal(storage.size, 0);
  assert.equal(get("ledger-cancel-pending").hidden, true);
});

test("a final save clears an earlier pending receipt warning and respects a round trip to the same month", async () => {
  const {get, sent, storage, choose, confirm} = await delayedEntry();
  await choose("2027-01");
  await choose("2026-12");
  await confirm();
  assert.doesNotMatch(get("form-message").textContent, /não confirmada|repita|cancele/i);
  assert.equal(get("month").value, "2026-12");
  assert.equal(storage.size, 0);
  assert.equal(sent.filter(request => request.method === "POST").length, 1);
});

test("navigating away and back with arrows during a save keeps the selected reference", async () => {
  const {get, confirm} = await delayedEntry();
  get("next-month").listeners.click();
  get("previous-month").listeners.click();
  await confirm();
  assert.equal(get("month").value, "2026-12");
});

test("a save follows the entry date only if no reference was chosen during submission", async () => {
  const {get, confirm} = await delayedEntry();
  await confirm();
  assert.equal(get("month").value, "2026-11");
});

test("a superseded 404 rechecks the pending key before showing recovery actions", async () => {
  const key = "gastos-ledger-operation:" + testOwnerToken;
  const pending = "DELETE:" + testOwnerToken + ":" + "a".repeat(64);
  const replacement = "00000000-0000-4000-8000-000000000045";
  const newer = "BUDGET_SET:" + replacement + ":" + "b".repeat(96) + ":2026-12:" + testOwnerToken + ":n";
  const storage = new Map([[key, pending]]);
  const {app, document, sent} = ledgerSessionApp(async url => {
    if (url.endsWith("/" + testOwnerToken)) storage.set(key, newer);
    return {ok:false, status:404};
  }, storage);
  await app.month();
  assert.equal(storage.get(key), newer);
  assert.equal(document.getElementById("budget-recovery").hidden, false);
  assert.ok(sent.some(request => request.url.endsWith("/" + replacement)));
  assertMonthStopped(id => document.getElementById(id));
});

test("confirmed rejection reloads the journal without losing the draft or inviting cancellation", async () => {
  const {document, storage, sent} = ledgerSessionApp(async (url, options) => {
    if (url === "/api/transactions" && options.method === "POST") return {ok:false, status:409};
    if (url.endsWith("/cancel")) return {ok:true, status:204};
    return {ok:false, status:404};
  });
  const get = id => document.getElementById(id);
  await submitNovemberEntry(get);
  assert.equal(storage.size, 0);
  assert.equal(get("description").value, "Almoço");
  assert.equal(get("month").value, "2026-12");
  assert.equal(get("expenses").textContent, "R$ 0,00");
  assert.equal(get("ledger-cancel-pending").hidden, true);
  assert.match(get("form-message").textContent, /rejeitada/);
  assert.doesNotMatch(get("budget-status").textContent, /pendente/);
  assert.equal(sent.filter(request => request.method === "POST").length, 1);
});

test("a receipt superseded by a new pending key closes the month without clearing that key", async () => {
  const key = "gastos-ledger-operation:" + testOwnerToken;
  const pending = "DELETE:" + testOwnerToken + ":" + "a".repeat(64);
  const newer = "DELETE:00000000-0000-4000-8000-000000000045:" + "b".repeat(64);
  const storage = new Map([[key, pending]]);
  const {app, document} = ledgerSessionApp(async url => {
    if (url.endsWith("/" + testOwnerToken)) return {ok:true, json:async () => {
      storage.set(key, newer);
      return {status:"APPLIED", action:"DELETE"};
    }};
    return {ok:false, status:404};
  }, storage);
  await app.month();
  assert.equal(storage.get(key), newer);
  assertMonthStopped(id => document.getElementById(id));
  assert.equal(document.getElementById("ledger-cancel-pending").hidden, false);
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

test("filters only the displayed monthly transactions without changing totals", async () => {
  const controls = new Map();
  function element() {
    return {value: "", hidden: false, listeners: {}, children: [], textContent: "",
      addEventListener(type, handler) { this.listeners[type] = handler; },
      replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); },
      setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}};
  }
  const fakeDocument = {
    getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); },
    createElement() { return element(); }
  };
  const rows = [
    {id: "1", description: "Café", date: "2026-12-01", amountMinor: 1000, kind: "EXPENSE", status: "CONFIRMED", revision: 0},
    {id: "2", description: "Café extra", date: "2026-12-02", amountMinor: 2000, kind: "INCOME", status: "CONFIRMED", revision: 0}
  ];
  const fakeFetch = async (url) => url === "/api/categories" ? {ok: true, json: async () => []} : ({ok: true, json: async () => ({
    month: fakeDocument.getElementById("month").value, currency: "BRL", ownerToken: testOwnerToken, expensesMinor: 1000, incomeMinor: 2000, budgets: [], expensesByCategory: [{categoryId: null, categoryName: null, parentId: null, parentName: null, amountMinor: 1000}], transactions: rows
  })});
  const isolated = testContext({document: fakeDocument, fetch: fakeFetch, URLSearchParams});
  vm.runInContext(source, isolated);
  await new Promise((resolve) => setImmediate(resolve));
  const search = fakeDocument.getElementById("search-transactions");
  const kind = fakeDocument.getElementById("filter-kind");
  search.value = "CAFÉ";
  search.listeners.input();
  kind.value = "EXPENSE";
  kind.listeners.change();
  assert.equal(fakeDocument.getElementById("transaction-list").children.length, 1);
  assert.equal(fakeDocument.getElementById("count").textContent, "1 de 2 itens");
  assert.equal(fakeDocument.getElementById("expenses").textContent, "R$ 10,00");
  assert.equal(fakeDocument.getElementById("income").textContent, "R$ 20,00");
  const report = fakeDocument.getElementById("category-report-list");
  assert.equal(report.children.length, 1);
  assert.equal(report.children[0].children[0].textContent, "Não categorizado");
  assert.equal(report.children[0].children[1].textContent, "R$ 10,00");
  search.value = "não existe";
  search.listeners.input();
  assert.equal(fakeDocument.getElementById("no-matches").hidden, false);
  assert.equal(fakeDocument.getElementById("empty").hidden, true);
  assert.equal(report.children.length, 1);
  search.value = "";
  kind.value = "";
  kind.listeners.change();
  assert.equal(fakeDocument.getElementById("transaction-list").children.length, 2);
});

function monthlyFilters() {
  const catalog = {
    accounts: [{id: "a", name: "Carteira", kind: "WALLET", currency: "BRL", balanceStatus: "UNKNOWN",
      balanceMinor: null, balanceDate: null, balanceRevision: 0, metadataRevision: 0}],
    categories: [{id:"c", name:"Almoço", parentId:"p"}, {id:"p", name:"Alimentação", parentId:null}]
  };
  const rows = [
    ["Café", "EXPENSE", "a", "c"], ["Café", "EXPENSE", null, "c"],
    ["Café", "INCOME", "a", "c"], ["Café", "EXPENSE", "a", "p"],
    ["Suco", "EXPENSE", "a", "c"], ["Suco", "EXPENSE", null, null]
  ].map(([description, kind, accountId, categoryId], i) => ({
    description, kind, accountId, categoryId, id: String(i), amountMinor: 100, status: "CONFIRMED", revision: 0, date: "2026-12-02"
  }));
  const {app, document} = refundSelectionApp(() => new Promise(() => {}), {fetch: async url => {
    if (url.startsWith("/api/transactions?")) return {ok:true, json:async () => ({
      month: get("month").value, currency:"BRL", ownerToken:testOwnerToken, transactions:rows, expensesMinor:500,
      incomeMinor:100, budgets:[], expensesByCategory:[
        {categoryId:"c", categoryName:"Almoço", parentId:"p", parentName:"Alimentação", amountMinor:300},
        {categoryId:"p", categoryName:"Alimentação", parentId:null, parentName:null, amountMinor:100},
        {categoryId:null, categoryName:null, parentId:null, parentName:null, amountMinor:100}
      ]
    })};
    const list = catalog[url.slice(5)];
    return list ? {ok:true, json:async () => list} : {ok:false, status:503};
  }});
  const get = id => document.getElementById(id);
  get("month").value = "2026-12";
  const refresh = async () => { await app.month(); await new Promise(resolve => setImmediate(resolve)); };
  const choose = (id, value) => { get(id).value = value; get(id).listeners.change(); };
  return {app, get, choose, refresh, catalog, rows};
}

test("filtered subtotals separate purchases and expenses from income without changing the month", async () => {
  const {get, choose, refresh, rows} = monthlyFilters();
  rows[0].kind = "CARD_PURCHASE";
  await refresh();
  assert.equal(get("filter-summary").hidden, true);
  choose("filter-category", "c");
  assert.equal(get("filter-summary").hidden, false);
  assert.equal(get("filter-spending").textContent, "R$ 3,00");
  assert.equal(get("filter-income").textContent, "R$ 1,00");
  choose("filter-account", "a");
  assert.equal(get("filter-spending").textContent, "R$ 2,00");
  get("search-transactions").value = "cafe";
  get("search-transactions").listeners.input();
  assert.equal(get("filter-spending").textContent, "R$ 1,00");
  choose("filter-kind", "INCOME");
  assert.equal(get("filter-spending").textContent, "—");
  assert.equal(get("filter-income").textContent, "R$ 1,00");
  assert.equal(get("expenses").textContent, "R$ 5,00");
  assert.equal(get("income").textContent, "R$ 1,00");
});

test("filtered subtotals keep exact cents, exclude neutral movements and explain empty selections", async () => {
  const {get, choose, refresh, rows} = monthlyFilters();
  rows[0].amountMinor = rows[1].amountMinor = Number.MAX_SAFE_INTEGER;
  rows[2].kind = "OWN_TRANSFER";
  rows[3].kind = "INVOICE_PAYMENT";
  rows[4].kind = "INVESTMENT_MOVEMENT";
  await refresh();
  get("search-transactions").value = "cafe";
  get("search-transactions").listeners.input();
  assert.equal(get("filter-spending").textContent, "R$ 180.143.985.094.819,82");
  assert.equal(get("filter-income").textContent, "—");
  get("search-transactions").value = "";
  for (const kind of ["OWN_TRANSFER", "INVOICE_PAYMENT", "INVESTMENT_MOVEMENT"]) {
    choose("filter-kind", kind);
    assert.equal(get("filter-summary").hidden, false);
    assert.match(get("filter-note").textContent, /não entram/);
    assert.equal(get("filter-spending").textContent, "—");
    assert.equal(get("filter-income").textContent, "—");
  }
  choose("filter-kind", "INCOME");
  assert.equal(get("filter-summary").hidden, true);
  assert.equal(get("no-matches").hidden, false);
});

test("filtered subtotals clear on reset, pending writes, month changes and logout", async () => {
  for (const action of ["reset", "pending", "month", "logout"]) {
    const {app, get, choose, refresh} = monthlyFilters();
    await refresh();
    choose("filter-kind", "EXPENSE");
    assert.equal(get("filter-spending").textContent, "R$ 5,00");
    if (action === "reset") get("clear-filters").listeners.click();
    else if (action === "month") { get("month").value = "2027-01"; get("month").listeners.input(); }
    else app[action]();
    assert.equal(get("filter-summary").hidden, true);
    for (const key of ["spending", "income", "note"]) assert.equal(get("filter-" + key).textContent, "");
  }
});

test("filtered subtotals reject unconfirmed and duplicate rows instead of displaying partial sums", async () => {
  for (const invalid of [{status: "PENDING"}, {id: "1"}, {amountMinor: 0}]) {
    const {get, choose, refresh, rows} = monthlyFilters();
    Object.assign(rows[0], invalid);
    await refresh();
    choose("filter-kind", "EXPENSE");
    if (invalid.status) {
      assert.equal(get("filter-summary").hidden, true);
      assert.equal(get("transaction-list").children.length, 0);
    } else {
      assert.match(get("filter-note").textContent, /indisponíveis/);
      assert.equal(get("filter-spending").textContent, "—");
    }
  }
});

test("category and child names containing slashes or quotes cannot collapse into one option", async () => {
  const {get, choose, refresh, catalog} = monthlyFilters();
  catalog.categories = [
    {id:"p",name:"Casa",parentId:null}, {id:"c",name:"Obras / Materiais",parentId:"p"},
    {id:"other",name:"Casa / Obras",parentId:null}, {id:"child",name:"Materiais",parentId:"other"},
    {id:"q",name:'"Obras / Materiais" em "Casa"',parentId:null},
    {id:"root",name:"Casa / Obras / Materiais",parentId:null}
  ];
  await refresh();
  const filter = get("filter-category");
  const selector = get("transaction-list").children[0].children[1].children[2];
  for (const select of [filter, selector]) {
    const labels = select.children.map(option => option.textContent);
    assert.equal(new Set(labels).size, labels.length);
    assert.match(select.children.find(o => o.value === "c").textContent, /"Obras \/ Materiais" em "Casa"/);
    assert.match(select.children.find(o => o.value === "child").textContent, /"Materiais" em "Casa \/ Obras"/);
  }
  choose("filter-category", "c");
  assert.equal(get("count").textContent, "4 de 6 itens");
  choose("filter-category", "child");
  assert.equal(get("transaction-list").children.length, 0);
});

test("assignment controls never reuse the previous catalog while a monthly refresh is pending", async () => {
  const {get, refresh, catalog} = monthlyFilters();
  const categories = catalog.categories, accounts = catalog.accounts;
  const choices = () => get("transaction-list").children[0].children[1].children.slice(2,4);
  await refresh();
  assert.ok(choices().every(field => !field.disabled));
  let finishCategories, finishAccounts;
  catalog.categories = new Promise(resolve => { finishCategories = resolve; });
  catalog.accounts = new Promise(resolve => { finishAccounts = resolve; });
  await refresh();
  assert.ok(choices().every(field => field.disabled && field.children.length === 1));
  finishCategories(categories);
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(choices()[0].disabled, false);
  assert.equal(choices()[1].disabled, true);
  finishAccounts([{...accounts[0],name:"Nome atualizado"}]);
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(choices()[1].disabled, false);
  assert.ok(choices()[1].children.some(o => o.textContent.includes("Nome atualizado")));
});

test("Portuguese search treats accents and composed text alike without changing the input", async () => {
  const {get, refresh} = monthlyFilters();
  await refresh();
  for (const query of ["cafe", "  CAFe\u0301 ", "súço"]) {
    get("search-transactions").value = query;
    get("search-transactions").listeners.input();
    assert.equal(get("count").textContent, query === "súço" ? "2 de 6 itens" : "4 de 6 itens");
    assert.equal(get("search-transactions").value, query);
  }
});

test("combines exact account and category filters with type and description, and clears all four", async () => {
  const {get, choose, refresh} = monthlyFilters();
  await refresh();
  assert.equal(get("filter-category").children.find(o => o.value === "c").textContent, "Subcategoria · Alimentação / Almoço");
  choose("filter-account", "a");
  choose("filter-category", "c");
  choose("filter-kind", "EXPENSE");
  get("search-transactions").value = "CAFÉ";
  get("search-transactions").listeners.input();
  assert.equal(get("count").textContent, "1 de 6 itens");
  choose("filter-account", "none");
  choose("filter-category", "none");
  assert.equal(get("no-matches").hidden, false);
  get("search-transactions").value = "";
  get("search-transactions").listeners.input();
  assert.equal(get("count").textContent, "1 de 6 itens");
  assert.equal(get("expenses").textContent, "R$ 5,00");
  get("clear-filters").listeners.click();
  assert.equal(get("count").textContent, "6 itens");
  assert.equal(get("no-matches").hidden, true);
});

test("lost catalogs, pending writes, new months and logout invalidate the corresponding filters", async () => {
  const {app, get, choose, refresh, catalog} = monthlyFilters();
  await refresh();
  choose("filter-account", "a");
  choose("filter-category", "c");
  catalog.accounts = null;
  await refresh();
  assert.equal(get("filter-account").disabled, true);
  assert.equal(get("filter-account").value, "");
  assert.equal(get("filter-category").value, "c");
  assert.equal(get("count").textContent, "4 de 6 itens");
  get("month").value = "2027-01";
  await refresh();
  assert.equal(get("filter-category").value, "");
  choose("filter-category", "p");
  app.pending();
  assert.equal(get("filter-category").disabled, true);
  assert.equal(get("transaction-list").children.length, 0);
  await refresh();
  app.logout();
  assert.equal(get("filter-category").children.some(o => o.textContent.includes("Almoço")), false);
});

test("filters wait for fresh names and restore valid choices after a write without ambiguous labels", async () => {
  const {app, get, choose, refresh, catalog} = monthlyFilters();
  const [wallet] = catalog.accounts;
  catalog.categories[1].name = "Não categorizado";
  await refresh();
  choose("filter-account", "a");
  choose("filter-category", "p");
  app.pending();
  let finish;
  catalog.accounts = new Promise(resolve => { finish = resolve; });
  await refresh();
  assert.equal(get("filter-account").disabled, true);
  assert.equal(get("filter-account").children.some(o => o.textContent.includes("Carteira")), false);
  assert.equal(get("filter-category").value, "p");
  finish([{...wallet, name:"Sem conta informada"}]);
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(get("filter-account").value, "a");
  assert.equal(get("count").textContent, "1 de 6 itens");
  for (const id of ["filter-account", "filter-category"]) {
    const labels = get(id).children.map(option => option.textContent);
    assert.equal(new Set(labels).size, labels.length);
  }
  catalog.accounts = new Promise(resolve => { finish = resolve; });
  await refresh();
  assert.equal(get("filter-account").disabled, true);
  get("clear-filters").listeners.click();
  finish([wallet]);
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(get("count").textContent, "6 itens");
});

test("category selection sends the displayed revision and reloads the list", async () => {
  const controls = new Map();
  const requests = [];
  function element() {
    return {value: "", hidden: false, listeners: {}, children: [], textContent: "",
      addEventListener(type, handler) { this.listeners[type] = handler; },
      replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); },
      setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}};
  }
  const fakeDocument = {
    getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); },
    createElement() { return element(); }
  };
  const transaction = {id: "synthetic-id", description: "Café", date: "2026-12-01", amountMinor: 1000,
    kind: "EXPENSE", status: "CONFIRMED", revision: 3, categoryId: null};
  const fakeFetch = async (url, options = {}) => {
    if (url === "/api/csrf") return {ok: true, json: async () => ({headerName: "X-CSRF", token: "synthetic"})};
    if (options.method === "PUT") {
      requests.push({url, body: JSON.parse(options.body)});
      return {ok: true, status: 204};
    }
    if (url === "/api/categories") return {ok: true, json: async () => [
      {id: "root-id", name: "Casa", parentId: null},
      {id: "category-id", name: "Água", parentId: "root-id"}
    ]};
    return {ok: true, json: async () => ({month: fakeDocument.getElementById("month").value,
      currency: "BRL", ownerToken: testOwnerToken, expensesMinor: 1000, incomeMinor: 0, budgets: [], expensesByCategory: [{categoryId: null, categoryName: null, parentId: null, parentName: null, amountMinor: 1000}], transactions: [transaction]})};
  };
  const isolated = testContext({document: fakeDocument, fetch: fakeFetch, URLSearchParams});
  vm.runInContext(source, isolated);
  await new Promise((resolve) => setImmediate(resolve));
  const selector = fakeDocument.getElementById("transaction-list").children[0].children[1].children[2];
  assert.equal(selector.children[2].textContent, "Casa / Água");
  assert.equal(fakeDocument.getElementById("category-parent").children.length, 2);
  selector.value = "category-id";
  await selector.listeners.change();
  assert.equal(requests[0].url, "/api/ledger-operations/00000000-0000-4000-8000-000000000001/assignment");
  assert.deepEqual(requests[0].body, {action: "CATEGORY", targetId: "synthetic-id", value: "category-id", revision: 3});
});

test("account selection retains uncertainty after a lost response and filtering", async () => {
  const controls = new Map();
  let sent;
  function element() {
    return {value: "", hidden: false, listeners: {}, children: [], textContent: "",
      addEventListener(type, handler) { this.listeners[type] = handler; },
      replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); },
      setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}};
  }
  const fakeDocument = {
    getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); },
    createElement() { return element(); }
  };
  const item = {id: "synthetic-id", description: "Café", date: "2026-12-01", amountMinor: 1000,
    kind: "EXPENSE", status: "CONFIRMED", revision: 2, categoryId: null, accountId: null};
  const fakeFetch = async (url, options = {}) => {
    if (url === "/api/csrf") return {ok: true, json: async () => ({headerName: "X-CSRF", token: "synthetic"})};
    if (options.method === "PUT") { sent = JSON.parse(options.body); throw new Error("synthetic lost response"); }
    if (url === "/api/categories") return {ok: true, json: async () => []};
    if (url === "/api/accounts") return {ok: true, json: async () => [{id: "account-id", name: "Carteira", kind: "WALLET", balanceStatus: "UNKNOWN", balanceMinor: null, balanceDate: null, currency: "BRL", ownerToken: testOwnerToken, balanceRevision: 0, metadataRevision: 0}]};
    return {ok: true, json: async () => ({month: fakeDocument.getElementById("month").value,
      currency: "BRL", ownerToken: testOwnerToken, expensesMinor: 1000, incomeMinor: 0, budgets: [], expensesByCategory: [{categoryId: null, categoryName: null, parentId: null, parentName: null, amountMinor: 1000}], transactions: [item]})};
  };
  const isolated = testContext({document: fakeDocument, fetch: fakeFetch, URLSearchParams});
  vm.runInContext(source, isolated);
  await new Promise((resolve) => setImmediate(resolve));
  let selector = fakeDocument.getElementById("transaction-list").children[0].children[1].children[3];
  selector.value = "account-id";
  await selector.listeners.change();
  assert.deepEqual(sent, {action: "ACCOUNT", targetId: "synthetic-id", value: "account-id", revision: 2});
  fakeDocument.getElementById("search-transactions").listeners.input();
  assert.equal(fakeDocument.getElementById("transaction-list").children.length, 0);
  assert.equal(fakeDocument.getElementById("expenses").textContent, "—");
  assert.match(fakeDocument.getElementById("form-message").textContent, /não confirmado/);
  assert.equal(fakeDocument.getElementById("account-list").children.length, 0);
});

test("a pending account creation does not erase a newer name", async () => {
  const controls = new Map();
  let finishPost;
  function element() {
    return {value: "", hidden: false, listeners: {}, children: [], textContent: "",
      addEventListener(type, handler) { this.listeners[type] = handler; },
      replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); },
      setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}};
  }
  const fakeDocument = {
    getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); },
    createElement() { return element(); }
  };
  const fakeFetch = async (url, options = {}) => {
    if (url === "/api/csrf") return {ok: true, json: async () => ({headerName: "X-CSRF", token: "synthetic"})};
    if (options.method === "PUT" && url.endsWith("/account")) return new Promise((resolve) => { finishPost = resolve; });
    return new Promise(() => {});
  };
  const isolated = testContext({document: fakeDocument, fetch: fakeFetch, URLSearchParams});
  vm.runInContext(source + `\n;ledgerOwnerToken = '${testOwnerToken}';`, isolated);
  const name = fakeDocument.getElementById("account-name");
  name.value = "Primeira";
  fakeDocument.getElementById("account-kind").value = "ACCOUNT";
  fakeDocument.getElementById("account-form").listeners.submit({preventDefault() {}});
  for (let attempt = 0; !finishPost && attempt < 100; attempt++) await new Promise((resolve) => setTimeout(resolve, 1));
  assert.equal(typeof finishPost, "function");
  name.value = "Segunda";
  finishPost({ok: true, status: 201});
  await new Promise((resolve) => setImmediate(resolve));
  assert.equal(name.value, "Segunda");
});

test("an account refresh during a lost write cannot confirm stale accounts", async () => {
  const controls = new Map();
  let failPost;
  function element() {
    return {value: "", hidden: false, listeners: {}, children: [], textContent: "",
      addEventListener(type, handler) { this.listeners[type] = handler; },
      replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); },
      setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}};
  }
  const fakeDocument = {
    getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); },
    createElement() { return element(); }
  };
  const item = {id: "synthetic-id", description: "Café", date: "2026-12-01", amountMinor: 1000,
    kind: "EXPENSE", status: "CONFIRMED", revision: 0, accountId: "account-id"};
  const fakeFetch = async (url, options = {}) => {
    if (url === "/api/csrf") return {ok: true, json: async () => ({headerName: "X-CSRF", token: "synthetic"})};
    if (options.method === "PUT" && url.endsWith("/account")) return new Promise((resolve, reject) => { failPost = reject; });
    if (url === "/api/categories") return {ok: true, json: async () => []};
    if (url === "/api/accounts") return {ok: true, json: async () => [{id: "account-id", name: "Antiga", kind: "ACCOUNT", balanceStatus: "UNKNOWN", balanceMinor: null, balanceDate: null, currency: "BRL", ownerToken: testOwnerToken, balanceRevision: 0, metadataRevision: 0}]};
    return {ok: true, json: async () => ({month: fakeDocument.getElementById("month").value,
      currency: "BRL", ownerToken: testOwnerToken, expensesMinor: 1000, incomeMinor: 0, budgets: [], expensesByCategory: [{categoryId: null, categoryName: null, parentId: null, parentName: null, amountMinor: 1000}], transactions: [item]})};
  };
  const isolated = testContext({document: fakeDocument, fetch: fakeFetch, URLSearchParams});
  const refreshAccounts = vm.runInContext(source + "\n;loadAccounts", isolated);
  await new Promise((resolve) => setImmediate(resolve));
  fakeDocument.getElementById("account-name").value = "Nova";
  fakeDocument.getElementById("account-kind").value = "ACCOUNT";
  const pending = fakeDocument.getElementById("account-form").listeners.submit({preventDefault() {}});
  for (let attempt = 0; !failPost && attempt < 100; attempt++) await new Promise((resolve) => setTimeout(resolve, 1));
  assert.equal(typeof failPost, "function");
  await refreshAccounts();
  failPost(new Error("synthetic lost response"));
  await pending;
  fakeDocument.getElementById("search-transactions").listeners.input();
  assert.equal(fakeDocument.getElementById("transaction-list").children.length, 0);
  assert.equal(fakeDocument.getElementById("account-list").children.length, 0);
  assert.match(fakeDocument.getElementById("account-message").textContent, /confirmado/);
});

test("unavailable account data leaves monthly totals visible and ignores a late response after logout", async () => {
  const controls = new Map();
  let finishAccount;
  function element() {
    return {value: "", hidden: false, listeners: {}, children: [], textContent: "",
      addEventListener(type, handler) { this.listeners[type] = handler; },
      replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); },
      setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}};
  }
  const fakeDocument = {
    getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); },
    createElement() { return element(); }
  };
  const item = {id: "synthetic-id", description: "Café", date: "2026-12-01", amountMinor: 1000,
    kind: "EXPENSE", status: "CONFIRMED", revision: 0, accountId: "account-id"};
  const fakeFetch = async (url) => {
    if (url === "/api/categories") return {ok: true, json: async () => []};
    if (url === "/api/accounts") return new Promise((resolve) => { finishAccount = resolve; });
    return {ok: true, json: async () => ({month: fakeDocument.getElementById("month").value,
      currency: "BRL", ownerToken: testOwnerToken, expensesMinor: 1000, incomeMinor: 0, budgets: [], expensesByCategory: [{categoryId: null, categoryName: null, parentId: null, parentName: null, amountMinor: 1000}], transactions: [item]})};
  };
  const isolated = testContext({document: fakeDocument, fetch: fakeFetch, URLSearchParams});
  const logout = vm.runInContext(source + "\n;showLogin", isolated);
  await new Promise((resolve) => setImmediate(resolve));
  assert.equal(fakeDocument.getElementById("expenses").textContent, "R$ 10,00");
  const selector = fakeDocument.getElementById("transaction-list").children[0].children[1].children[3];
  assert.equal(selector.disabled, true);
  assert.equal(selector.children[0].textContent, "Conta indisponível");
  logout();
  finishAccount({ok: true, json: async () => [{id: "account-id", name: "Conta antiga", kind: "ACCOUNT", balanceStatus: "UNKNOWN", balanceMinor: null, balanceDate: null, currency: "BRL", ownerToken: testOwnerToken, balanceRevision: 0, metadataRevision: 0}]});
  await new Promise((resolve) => setImmediate(resolve));
  assert.equal(fakeDocument.getElementById("account-list").children.length, 0);
});

test("a category outage preserves transactions and an uncertain assignment stays disabled", async () => {
  const controls = new Map();
  let categoriesAvailable = false;
  function element() {
    return {value: "", hidden: false, listeners: {}, children: [], textContent: "",
      addEventListener(type, handler) { this.listeners[type] = handler; },
      replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); },
      setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}};
  }
  const fakeDocument = {
    getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); },
    createElement() { return element(); }
  };
  const item = {id: "synthetic-id", description: "Café", date: "2026-12-01", amountMinor: 1000,
    kind: "EXPENSE", status: "CONFIRMED", revision: 0, categoryId: null};
  const fakeFetch = async (url, options = {}) => {
    if (url === "/api/csrf") return {ok: true, json: async () => ({headerName: "X-CSRF", token: "synthetic"})};
    if (options.method === "PUT") throw new Error("synthetic network failure");
    if (url === "/api/categories") return categoriesAvailable
      ? {ok: true, json: async () => [{id: "category-id", name: "Alimentação"}]}
      : {ok: false, status: 503};
    return {ok: true, json: async () => ({month: fakeDocument.getElementById("month").value,
      currency: "BRL", ownerToken: testOwnerToken, expensesMinor: 1000, incomeMinor: 0, budgets: [], expensesByCategory: [{categoryId: null, categoryName: null, parentId: null, parentName: null, amountMinor: 1000}], transactions: [item]})};
  };
  const isolated = testContext({document: fakeDocument, fetch: fakeFetch, URLSearchParams});
  const reloadCategories = vm.runInContext(source + "\n;loadCategories", isolated);
  await new Promise((resolve) => setImmediate(resolve));
  assert.equal(fakeDocument.getElementById("expenses").textContent, "R$ 10,00");
  let selector = fakeDocument.getElementById("transaction-list").children[0].children[1].children[2];
  assert.equal(selector.disabled, true);
  assert.match(fakeDocument.getElementById("categories-status").textContent, /indisponíveis/);
  categoriesAvailable = true;
  await reloadCategories();
  selector = fakeDocument.getElementById("transaction-list").children[0].children[1].children[2];
  selector.value = "category-id";
  await selector.listeners.change();
  assert.equal(selector.disabled, true);
  assert.match(fakeDocument.getElementById("form-message").textContent, /não confirmado/);
  assert.equal(fakeDocument.getElementById("category-report-list").children.length, 0);
  assert.match(fakeDocument.getElementById("category-report-status").textContent, /não confirmada/);
  fakeDocument.getElementById("search-transactions").listeners.input();
  assert.equal(fakeDocument.getElementById("transaction-list").children.length, 0);
  assert.equal(fakeDocument.getElementById("category-report-list").children.length, 0);
  await reloadCategories();
  assert.equal(fakeDocument.getElementById("transaction-list").children.length, 0);
});

test("late category responses cannot alter a later session", async () => {
  const controls = new Map();
  let finishRequest;
  function element() {
    return {value: "", hidden: false, listeners: {}, children: [], textContent: "",
      addEventListener(type, handler) { this.listeners[type] = handler; },
      replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); },
      setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}};
  }
  const fakeDocument = {
    getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); },
    createElement() { return element(); }
  };
  const fakeFetch = async (url) => {
    if (url === "/api/categories") return new Promise((resolve) => { finishRequest = resolve; });
    return {ok: true, json: async () => ({month: fakeDocument.getElementById("month").value,
      currency: "BRL", ownerToken: testOwnerToken, expensesMinor: 0, incomeMinor: 0, budgets: [], expensesByCategory: [], transactions: []})};
  };
  const isolated = testContext({document: fakeDocument, fetch: fakeFetch, URLSearchParams});
  const logout = vm.runInContext(source + "\n;showLogin", isolated);
  await new Promise((resolve) => setImmediate(resolve));
  logout();
  fakeDocument.getElementById("category-message").textContent = "nova sessão";
  finishRequest({ok: false, status: 401});
  await new Promise((resolve) => setImmediate(resolve));
  assert.equal(fakeDocument.getElementById("category-message").textContent, "nova sessão");
  assert.equal(fakeDocument.getElementById("category-list").children.length, 0);
});

test("an uncertain category parent remains unconfirmed after a stale reload", async () => {
  const controls = new Map();
  let finishReload;
  let delayReload = false;
  function element() {
    return {value: "", hidden: false, listeners: {}, children: [], textContent: "",
      addEventListener(type, handler) { this.listeners[type] = handler; },
      replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); },
      setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}};
  }
  const fakeDocument = {
    getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); },
    createElement() { return element(); }
  };
  const entries = [{id: "00000000-0000-4000-8000-000000000001", name: "Casa", parentId: null, revision: 0}, {id: "00000000-0000-4000-8000-000000000002", name: "Água", parentId: null, revision: 0}];
  const fakeFetch = async (url, options = {}) => {
    if (url === "/api/csrf") return {ok: true, json: async () => ({headerName: "X-CSRF", token: "synthetic"})};
    if (options.method === "PUT") throw new Error("synthetic lost response");
    if (url === "/api/categories") return delayReload ? new Promise((resolve) => { finishReload = resolve; })
      : {ok: true, json: async () => entries};
    return {ok: true, json: async () => ({month: fakeDocument.getElementById("month").value,
      currency: "BRL", ownerToken: testOwnerToken, expensesMinor: 0, incomeMinor: 0, budgets: [], expensesByCategory: [], transactions: []})};
  };
  const isolated = testContext({document: fakeDocument, fetch: fakeFetch, URLSearchParams});
  const reload = vm.runInContext(source + "\n;loadCategories", isolated);
  await new Promise((resolve) => setImmediate(resolve));
  delayReload = true;
  const stale = reload();
  const parent = fakeDocument.getElementById("category-list").children[1].children[1];
  parent.value = "00000000-0000-4000-8000-000000000001";
  await parent.listeners.change();
  finishReload({ok: true, json: async () => entries});
  await stale;
  assert.equal(fakeDocument.getElementById("category-list").children.length,0);
  assert.match(fakeDocument.getElementById("category-message").textContent, /não confirmado/);
  assert.match(fakeDocument.getElementById("category-report-status").textContent, /não confirmada/);
});

test("a category reload started during a parent change cannot confirm old data", async () => {
  const controls = new Map();
  let finishPut, finishReload;
  let categoryCalls = 0;
  function element() {
    return {value: "", hidden: false, listeners: {}, children: [], textContent: "",
      addEventListener(type, handler) { this.listeners[type] = handler; },
      replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); },
      setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}};
  }
  const fakeDocument = {
    getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); },
    createElement() { return element(); }
  };
  const entries = [{id: "00000000-0000-4000-8000-000000000001", name: "Casa", parentId: null, revision: 0}, {id: "00000000-0000-4000-8000-000000000002", name: "Água", parentId: null, revision: 0}];
  let monthCalls = 0;
  const fakeFetch = async (url, options = {}) => {
    if (url === "/api/csrf") return {ok: true, json: async () => ({headerName: "X-CSRF", token: "synthetic"})};
    if (options.method === "PUT") return new Promise((resolve) => { finishPut = resolve; });
    if (url === "/api/categories") {
      categoryCalls++;
      return categoryCalls === 1 ? {ok: true, json: async () => entries}
        : new Promise((resolve) => { finishReload = resolve; });
    }
    monthCalls++;
    return monthCalls === 1 ? {ok: true, json: async () => ({month: fakeDocument.getElementById("month").value,
      currency: "BRL", ownerToken: testOwnerToken, expensesMinor: 0, incomeMinor: 0, budgets: [], expensesByCategory: [], transactions: []})} : new Promise(() => {});
  };
  const isolated = testContext({document: fakeDocument, fetch: fakeFetch, URLSearchParams});
  const reload = vm.runInContext(source + "\n;loadCategories", isolated);
  await new Promise((resolve) => setImmediate(resolve));
  const parent = fakeDocument.getElementById("category-list").children[1].children[1];
  const stale = reload();
  parent.value = "00000000-0000-4000-8000-000000000001";
  parent.listeners.change();
  await new Promise((resolve) => setImmediate(resolve));
  finishReload({ok: true, json: async () => entries});
  await stale;
  assert.equal(fakeDocument.getElementById("category-list").children.length, 0);
  finishPut({ok: true, status: 204});
});

test("local validation reports the invalid value before sending a transaction", async () => {
  document.getElementById("description").value = "Teste sintético";
  document.getElementById("date").value = "2026-12-01";
  document.getElementById("amount").value = "0";
  document.getElementById("kind").value = "EXPENSE";
  await document.getElementById("transaction-form").listeners.submit({preventDefault() {}});
  assert.equal(document.getElementById("form-message").textContent, "Informe um valor positivo dentro do limite permitido.");
});

test("an uncertain submission retains its idempotency key on retry", async () => {
  const controls = new Map();
  const postKeys = [];
  const fakeDocument = {getElementById(id) {
    if (!controls.has(id)) controls.set(id, {
      value: "", hidden: false, listeners: {}, addEventListener(type, handler) { this.listeners[type] = handler; },
      replaceChildren() {}, querySelector() { return {disabled: false}; }, reset() {}
    });
    return controls.get(id);
  }};
  const fakeFetch = async (url, options = {}) => {
    if (url.startsWith("/api/transactions?")) return new Promise(() => {});
    if (url === "/api/categories") return new Promise(() => {});
    if (url === "/api/csrf") return {ok: true, json: async () => ({headerName: "X-CSRF", token: "synthetic"})};
    postKeys.push(options.headers["Idempotency-Key"]);
    throw new Error("synthetic network failure");
  };
  const isolated = testContext({document: fakeDocument, fetch: fakeFetch, crypto: {randomUUID: () => "synthetic-key"}, URLSearchParams});
  vm.runInContext(source + `\n;ledgerOwnerToken = '${testOwnerToken}';`, isolated);
  fakeDocument.getElementById("description").value = "Teste sintético";
  fakeDocument.getElementById("date").value = "2026-12-01";
  fakeDocument.getElementById("amount").value = "1";
  fakeDocument.getElementById("kind").value = "EXPENSE";
  const submit = fakeDocument.getElementById("transaction-form").listeners.submit;
  await submit({preventDefault() {}});
  assert.match(fakeDocument.getElementById("form-message").textContent, /não confirmado/);
  fakeDocument.getElementById("amount").value = "0";
  await submit({preventDefault() {}});
  assert.match(fakeDocument.getElementById("form-message").textContent, /Informe um valor positivo/);
  assert.match(fakeDocument.getElementById("form-message").textContent, /operação anterior não confirmada/);
  assert.deepEqual(postKeys, ["synthetic-key"]);
  fakeDocument.getElementById("amount").value = "1";
  await submit({preventDefault() {}});
  assert.deepEqual(postKeys, ["synthetic-key", "synthetic-key"]);
});

test("an expired session returns the user to login", async () => {
  const controls = new Map();
  const fakeDocument = {getElementById(id) {
    if (!controls.has(id)) controls.set(id, {
      value: "", hidden: false, listeners: {}, addEventListener(type, handler) { this.listeners[type] = handler; },
      replaceChildren() {}, querySelector() { return {disabled: false}; }, reset() {}
    });
    return controls.get(id);
  }};
  const fakeFetch = async (url) => {
    if (url.startsWith("/api/transactions?")) return new Promise(() => {});
    if (url === "/api/csrf") return {ok: true, json: async () => ({headerName: "X-CSRF", token: "synthetic"})};
    return {ok: false, status: 401};
  };
  const isolated = testContext({document: fakeDocument, fetch: fakeFetch, crypto: {randomUUID: () => "synthetic-key"}, URLSearchParams});
  vm.runInContext(source + `\n;ledgerOwnerToken = '${testOwnerToken}';`, isolated);
  fakeDocument.getElementById("description").value = "Teste sintético";
  fakeDocument.getElementById("date").value = "2026-12-01";
  fakeDocument.getElementById("amount").value = "1";
  fakeDocument.getElementById("kind").value = "EXPENSE";
  await fakeDocument.getElementById("transaction-form").listeners.submit({preventDefault() {}});
  assert.equal(fakeDocument.getElementById("login-view").hidden, false);
  assert.equal(fakeDocument.getElementById("app-view").hidden, true);
});

async function entryDraftPanel(revision = 3) {
  const first = {id:"00000000-0000-4000-8000-000000000089", description:"Original", amountMinor:1250,
    kind:"EXPENSE", status:"CONFIRMED", date:"2026-12-01", revision};
  const other = {...first, id:"00000000-0000-4000-8000-000000000090", description:"Outro"};
  const writes = [], operations = [];
  let receipt = null, current = first;
  const otherCreate = "00000000-0000-4000-8000-000000000091";
  const {app, document, storage} = ledgerSessionApp(async (url, options) => {
    if (url.endsWith("/cancel")) return {ok:true, status:204};
    if (url.startsWith("/api/ledger-operations/") && options.method === "PUT") {
      const body = JSON.parse(options.body);
      writes.push(body);
      operations.push(url);
      if (writes.length === 1) throw new Error("lost reply");
      if (body.revision !== current.revision) return {ok:false, status:409};
      current = {...current, description:body.description, revision:current.revision + 1};
      return {ok:true, status:204};
    }
    if (url === "/api/ledger-operations/" + otherCreate) {
      return {ok:true, json:async () => ({status:"APPLIED", action:"CREATE"})};
    }
    if (url.startsWith("/api/ledger-operations/") && receipt) return {ok:true, json:async () => receipt};
    return {ok:false, status:404};
  }, new Map(), {crypto:webcrypto, monthResponse:async () => ({ok:true, json:async () => ({
    month:"2026-12", currency:"BRL", ownerToken:testOwnerToken, expensesMinor:2500, incomeMinor:0,
    transactions:[current, other], refunds:[], expensesByCategory:[], budgets:[]
  })})});
  const get = id => document.getElementById(id);
  get("transaction-form").reset = () => {
    for (const field of ["description", "amount", "date"]) get(field).value = "";
    get("kind").value = "EXPENSE";
  };
  const edit = (row = 0) => get("transaction-list").children[row].children[3].listeners.click();
  const submit = () => get("transaction-form").listeners.submit({preventDefault() {}});
  const recover = async (version = revision + 1, result = {status:"APPLIED", action:"EDIT"}) => {
    receipt = result;
    current = {...first, description:"Confirmado", revision:version};
    await app.month();
    assert.equal(storage.size, 0);
    assert.equal(writes.length, 1);
  };
  await app.month();
  edit();
  get("description").value = "Confirmado";
  await submit();
  assert.equal(writes[0].revision, revision);
  assert.equal(storage.size, 1);
  assert.doesNotMatch([...storage.values()].join(""), /Confirmado/);
  const createInAnotherTab = async description => {
    const payload = {date:first.date, description, amountMinor:first.amountMinor, kind:first.kind};
    const bytes = new TextEncoder().encode(JSON.stringify({id:otherCreate, payload}));
    const digest = Buffer.from(await webcrypto.subtle.digest("SHA-256", bytes)).toString("hex");
    storage.set("gastos-ledger-operation:" + testOwnerToken, "CREATE:" + otherCreate + ":" + digest);
  };
  return {get, submit, edit, recover, writes, operations, storage, createInAnotherTab};
}

test("entry receipt keeps the active edit when another tab created a matching entry", async () => {
  const panel = await entryDraftPanel();
  panel.get("description").value = "Rascunho ";
  await panel.createInAnotherTab("Rascunho");
  await panel.recover();
  assert.equal(panel.get("description").value, "Rascunho ");
  assert.equal(panel.get("date").value, "2026-12-01");
  assert.equal(panel.get("amount").value, "12,50");
  await panel.submit();
  assert.equal(panel.writes[1].revision, 4);
  assert.equal(panel.writes[1].description, "Rascunho");
});

test("entry receipt updates only the confirmed revision while keeping unfinished input", async () => {
  const panel = await entryDraftPanel();
  panel.get("description").value = "Terceira";
  panel.get("amount").value = "";
  panel.get("date").value = "";
  await panel.recover();
  assert.equal(panel.get("date").value, "");
  panel.get("date").value = "2026-12-02";
  assert.equal(panel.get("description").value, "Terceira");
  assert.equal(panel.get("amount").value, "");
  assert.equal(panel.get("cancel-edit").hidden, false);
  panel.get("amount").value = "19,99";
  await panel.submit();
  assert.equal(panel.writes[1].revision, 4);
  assert.equal(panel.writes[1].description, "Terceira");
  assert.equal(panel.writes[1].amountMinor, 1999);
  assert.equal(panel.get("cancel-edit").hidden, true);
  assert.equal(panel.get("description").value, "");
});

for (const [field, value] of [["description", "Confirmado "], ["amount", "12,5"]]) {
  test("entry receipt keeps an edit to the raw " + field, async () => {
    const panel = await entryDraftPanel();
    panel.get(field).value = value;
    await panel.recover();
    assert.equal(panel.get(field).value, value);
    assert.equal(panel.get("add-heading").textContent, "Editar lançamento");
    panel.get(field).value += field === "amount" ? "9" : "agora";
    await panel.submit();
    assert.equal(panel.writes[1].revision, 4);
    assert.equal(panel.writes[1].amountMinor, field === "amount" ? 1259 : 1250);
  });
}

for (const [field, raw] of [["description", "Confirmado "], ["amount", "12,5"]]) {
  test("an edit retry compares the initial " + field + " before clearing the draft", async () => {
    const panel = await entryDraftPanel();
    panel.get(field).value = raw;
    await panel.submit();
    assert.equal(panel.writes.length, 2);
    assert.equal(panel.operations[1], panel.operations[0]);
    assert.deepEqual(panel.writes[1], panel.writes[0]);
    assert.equal(panel.get(field).value, raw);
    assert.equal(panel.get("cancel-edit").hidden, false);
    assert.equal(panel.storage.size, 0);
    panel.get("description").value = "Próxima";
    await panel.submit();
    assert.equal(panel.writes[2].revision, 4);
    assert.notEqual(panel.operations[2], panel.operations[0]);
    assert.equal(panel.get("description").value, "");
  });
}

test("entry receipt clears the original form only when unchanged", async () => {
  const panel = await entryDraftPanel();
  await panel.recover();
  assert.equal(panel.get("cancel-edit").hidden, true);
  assert.equal(panel.get("description").value, "");
  assert.equal(panel.get("add-heading").textContent, "Novo lançamento");
});

test("entry receipt does not adopt a newer version from a concurrent edit", async () => {
  const panel = await entryDraftPanel();
  panel.get("description").value = "Rascunho";
  await panel.recover(5);
  await panel.submit();
  assert.equal(panel.writes[1].revision, 4);
  assert.equal(panel.storage.size, 0);
  assert.match(panel.get("form-message").textContent, /rejeitada/i);
  assert.equal(panel.get("description").value, "Rascunho");
});

test("entry receipt ignores a cancellation or another operation", async () => {
  for (const result of [{status:"CANCELED"}, {status:"APPLIED", action:"DELETE"}]) {
    const panel = await entryDraftPanel();
    panel.get("description").value = "Rascunho";
    await panel.recover(3, result);
    assert.equal(panel.get("description").value, "Rascunho");
    await panel.submit();
    assert.equal(panel.writes[1].revision, 3);
  }
});

test("entry receipt cannot erase a replacement after explicit cancellation of editing", async () => {
  const panel = await entryDraftPanel();
  panel.get("cancel-edit").listeners.click();
  panel.get("description").value = "Outro rascunho";
  await panel.recover();
  assert.equal(panel.get("description").value, "Outro rascunho");
  assert.equal(panel.get("add-heading").textContent, "Novo lançamento");
  assert.equal(panel.get("cancel-edit").hidden, false);
  assert.equal(panel.get("cancel-edit").textContent, "Descartar rascunho");
});

test("entry receipt keeps an active edit when reopening the same or a different row", async () => {
  const panel = await entryDraftPanel();
  panel.get("description").value = "Rascunho";
  await panel.recover();
  for (const row of [0, 1]) {
    panel.edit(row);
    assert.equal(panel.get("description").value, "Rascunho");
    assert.match(panel.get("form-message").textContent, /cancele a edição/i);
  }
  panel.get("cancel-edit").listeners.click();
  panel.edit(1);
  assert.equal(panel.get("description").value, "Outro");
});

test("entry receipt cannot send a revision outside the safe integer range", async () => {
  const panel = await entryDraftPanel(Number.MAX_SAFE_INTEGER);
  panel.get("description").value = "Rascunho";
  await panel.recover();
  await panel.submit();
  assert.equal(panel.writes.length, 1);
  assert.equal(panel.get("description").value, "Rascunho");
  assert.match(panel.get("form-message").textContent, /revisão/);
});

test("editing sends the displayed revision and reloads the new month", async () => {
  const controls = new Map();
  const requests = [];
  let finishPut;
  function element() {
    return {
      value: "", hidden: false, listeners: {}, children: [], textContent: "",
      addEventListener(type, handler) { this.listeners[type] = handler; },
      replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); },
      setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}
    };
  }
  const fakeDocument = {
    getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); },
    createElement() { return element(); }
  };
  const fakeFetch = async (url, options = {}) => {
    if (url === "/api/csrf") return {ok: true, json: async () => ({headerName: "X-CSRF", token: "synthetic"})};
    if (options.method === "PUT") {
      requests.push({url, body: JSON.parse(options.body)});
      return new Promise((resolve) => { finishPut = resolve; });
    }
    return new Promise(() => {});
  };
  const isolated = testContext({document: fakeDocument, fetch: fakeFetch, crypto: {randomUUID: () => "synthetic-key"}, URLSearchParams});
  mockEntryDefaults(fakeDocument);
  const render = vm.runInContext(source + `\n;ledgerOwnerToken = '${testOwnerToken}'; renderTransactions`, isolated);
  render([{id: "synthetic-id", description: "Original", date: "2026-12-10", amountMinor: 1234,
    kind: "EXPENSE", status: "CONFIRMED", revision: 3},
  {id: "second-id", description: "Outro", date: "2026-12-11", amountMinor: 100,
    kind: "EXPENSE", status: "CONFIRMED", revision: 0}]);
  const row = fakeDocument.getElementById("transaction-list").children[0];
  const secondRow = fakeDocument.getElementById("transaction-list").children[1];
  row.children[3].listeners.click();
  assert.equal(fakeDocument.getElementById("description").value, "Original");
  assert.equal(fakeDocument.getElementById("amount").value, "12,34");
  fakeDocument.getElementById("date").value = "2026-11-10";
  fakeDocument.getElementById("description").value = "Alterado";
  fakeDocument.getElementById("transaction-form").listeners.submit({preventDefault() {}});
  await waitForTestCallback(() => finishPut);
  assert.equal(requests.length, 1);
  assert.equal(requests[0].url, "/api/ledger-operations/synthetic-key");
  assert.deepEqual(requests[0].body, {action: "EDIT", targetId: "synthetic-id", revision: 3, date: "2026-11-10", description: "Alterado", amountMinor: 1234, kind: "EXPENSE"});
  for (const id of ["description", "amount", "date", "kind"]) {
    assert.equal(fakeDocument.getElementById(id).disabled, true);
  }
  fakeDocument.getElementById("cancel-edit").listeners.click();
  secondRow.children[3].listeners.click();
  assert.equal(fakeDocument.getElementById("description").value, "Alterado");
  assert.equal(fakeDocument.getElementById("add-heading").textContent, "Editar lançamento");
  finishPut({ok: true, status: 204});
  await new Promise((resolve) => setImmediate(resolve));
  assert.equal(fakeDocument.getElementById("month").value, "2026-11");
  for (const id of ["description", "amount", "date", "kind"]) {
    assert.equal(fakeDocument.getElementById(id).disabled, false);
  }
  assert.equal(fakeDocument.getElementById("description").value, "");
  assert.equal(fakeDocument.getElementById("amount").value, "");
  secondRow.children[3].listeners.click();
  assert.equal(fakeDocument.getElementById("description").value, "Outro");
});

test("lost CSV import keeps only commitment and recovers its receipt after reload", async () => {
  const controls = new Map(), storage = new Map(); let applied = false;
  function element() { return {value: "", hidden: false, listeners: {}, children: [], textContent: "", addEventListener(type, handler) { this.listeners[type] = handler; }, replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); }, setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}}; }
  const document = {getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); }, createElement() { return element(); }};
  const localStorage = {getItem: (k) => storage.get(k) || null, setItem: (k, v) => storage.set(k, v), removeItem: (k) => storage.delete(k)};
  const owner = "00000000-0000-4000-8000-000000000002", id = "00000000-0000-4000-8000-000000000001";
  const fetch = async (url, options = {}) => {
    if (url === "/api/csrf") return {ok: true, json: async () => ({headerName: "X-CSRF", token: "synthetic"})};
    if (url.startsWith("/api/manual-csv/") && options.method === "PUT") { assert.equal(options.headers["Content-Type"], "text/csv"); applied = true; throw new Error("lost"); }
    if (url.startsWith("/api/ledger-operations/")) return {ok: applied, status: applied ? 200 : 404, json: async () => ({status: "APPLIED", action: "IMPORT"})};
    if (url.startsWith("/api/transactions?")) return {ok: true, json: async () => ({month: document.getElementById("month").value, currency: "BRL", ownerToken: owner, expensesMinor: 0, incomeMinor: 0, transactions: [], expensesByCategory: [], budgets: []})};
    return new Promise(() => {});
  };
  const isolated = testContext({document, URLSearchParams, TextEncoder, localStorage, fetch, crypto: {randomUUID: () => id, subtle: webcrypto.subtle}});
  const app = vm.runInContext(source + `\n;ledgerOwnerToken = '${owner}'; ({write: writeLedgerOperation, load: loadMonth})`, isolated);
  const csv = "id,date,description,amount_minor,kind\na,2026-01-01,Synthetic,123,EXPENSE";
  await app.write("IMPORT", csv);
  assert.match([...storage.values()][0], /^IMPORT:[0-9a-f-]+:[0-9a-f]{64}$/);
  assert.ok(![...storage.values()][0].includes("Synthetic"));
  await app.load();
  assert.equal(storage.size, 0);
});

const csvFirst = {id: "a", date: "2026-01-01", description: "Café <teste>", amountMinor: 123, kind: "EXPENSE", state: "NEW", possibleDuplicate: false};
const csvSecond = {...csvFirst, id: "b", date: "2026-01-02", amountMinor: 99999999999, kind: "CARD_PURCHASE", state: "REPEATED", matchesCurrent: true};
const csvBatch = "id,date,description,amount_minor,kind\na,2026-01-01,Café <teste>,123,EXPENSE\nb,2026-01-02,Café <teste>,99999999999,CARD_PURCHASE\n";

function csvPanel(rows, save = async () => ({ok: true, status: 204}), extra = {}) {
  const writes = [], listeners = [];
  const {app, document, storage, sent} = ledgerSessionApp(async (url, options) => {
    if (url === "/api/manual-csv/preview") {
      extra.onPreview?.(options);
      return {ok: true, json: async () => rows};
    }
    if (url.startsWith("/api/manual-csv/") && options.method === "PUT") {
      writes.push(options.body);
      return save();
    }
    if (url.endsWith("/cancel")) return {ok: true, status: 204};
    if (url.startsWith("/api/ledger-operations/") && extra.receipt === null) return {ok:false, status:404};
    if (url.startsWith("/api/ledger-operations/") && extra.receipt) return {ok: true, json: async () => extra.receipt};
    return {ok: false, status: 503};
  }, new Map(), {window: {addEventListener(type, callback) { if (type === "storage") listeners.push(callback); }, confirm: () => true}, TextDecoder, ...extra});
  const field = id => document.getElementById("csv-" + id);
  const enter = text => { field("input").value = text; field("input").listeners.input(); };
  enter(csvBatch);
  const choose = file => { field("file").files = [file]; return field("file").listeners.change(); };
  return {app, field, enter, choose, writes, storage, sent, preview: () => field("preview").listeners.click(),
    apply: () => field("apply").listeners.click(), cancel: () => document.getElementById("ledger-cancel-pending").listeners.click(),
    notify: event => listeners.forEach(callback => callback(event))};
}

const csvKey = "gastos-ledger-operation:" + testOwnerToken;

test("CSV review identifies the updated client when an offline item is staged", async () => {
  const id = "pocket_00000000-0000-4000-8000-000000000001";
  let headers;
  const {enter, preview, field} = csvPanel([csvFirst, {...csvSecond, id}], undefined,
    {onPreview: options => { headers = options.headers; }});
  enter(csvBatch.replace("\nb,", "\n" + id + ","));
  await preview();
  assert.equal(headers["X-Clara-Pocket"], "3");
  assert.equal(field("apply").disabled, false);
});

test("CSV file choice normalizes UTF-8 BOM and CRLF locally, invalidates preview and requires both explicit actions", async () => {
  const {choose, field, sent, preview, apply, writes, storage} = csvPanel([csvFirst, csvSecond]);
  await preview();
  assert.equal(field("apply").disabled, false);
  const before = sent.length;
  await choose(new Blob(["\uFEFF" + csvBatch.replace(/\n/g, "\r\n")]));
  assert.equal(field("input").value, csvBatch);
  assert.equal(field("file").value, "");
  assert.equal(field("apply").disabled, true);
  assert.equal(field("list").children.length, 0);
  await apply();
  assert.equal(sent.length, before);
  assert.equal(storage.size, 0);
  await preview();
  assert.equal(field("apply").disabled, false);
  await apply();
  assert.deepEqual(writes, [csvBatch]);
});

test("CSV file replacement declined preserves text and pending attempt", async () => {
  const {choose, field, preview, storage, sent} = csvPanel([csvFirst, csvSecond], undefined,
    {window: {confirm: () => false, addEventListener() {}}});
  storage.set(csvKey, await pendingCsv());
  await preview();
  const before = sent.length;
  const pending = storage.get(csvKey);
  await choose(new Blob(["other"]));
  assert.equal(field("input").value, csvBatch);
  assert.equal(field("apply").disabled, true);
  assert.equal(sent.length, before);
  assert.equal(storage.get(csvKey), pending);
});

for (const [label, file] of [["oversized", new Blob(["x".repeat(65537)])],
  ["malformed UTF-8", new Blob([Uint8Array.from([0xc3, 0x28])])],
  ["isolated CR", new Blob(["a\rb"])],
  ["read failure", {size: 1, arrayBuffer: async () => { throw new Error("secret name"); }}]]) {
  test("CSV file rejects " + label + " preserving the original and clearing preview", async () => {
    const {choose, field, preview, sent, storage} = csvPanel([csvFirst, csvSecond]);
    await preview();
    const before = sent.length;
    await choose(file);
    assert.equal(field("input").value, csvBatch);
    assert.equal(field("apply").disabled, true);
    assert.match(field("message").textContent, /Não foi possível carregar/);
    assert.doesNotMatch(field("message").textContent, /secret name/);
    assert.equal(sent.length, before);
    assert.equal(storage.size, 0);
  });
}

test("CSV file accepts exactly 65.536 bytes without trusting a file extension or submitting", async () => {
  const {choose, field, sent} = csvPanel([csvFirst, csvSecond]);
  const file = new Blob(["x".repeat(65536)], {type: "application/octet-stream"});
  await choose(file);
  assert.equal(field("input").value.length, 65536);
  assert.equal(sent.length, 0);
  assert.equal(field("apply").disabled, true);
});

for (const action of ["typing", "another file", "logout", "changed owner"]) test("CSV file discards delayed read after " + action, async () => {
  let finish;
  const {app, choose, enter, preview, field, sent} = csvPanel([csvFirst, csvSecond]);
  const old = choose({size: 3, arrayBuffer: () => new Promise(resolve => { finish = resolve; })});
  await preview();
  assert.equal(sent.length, 0);
  const expected = action === "typing" ? "typed" : action === "another file" ? "new" : action === "logout" ? "" : csvBatch;
  if (action === "typing") enter(expected);
  if (action === "another file") await choose(new Blob([expected]));
  if (action === "logout") app.logout();
  if (action === "changed owner") app.session("another-owner");
  finish(new TextEncoder().encode("old").buffer);
  await old;
  assert.equal(field("input").value, expected);
  assert.equal(field("apply").disabled, true);
  assert.equal(sent.length, 0);
});

async function pendingCsv(id = "00000000-0000-4000-8000-000000000071") {
  const hash = await webcrypto.subtle.digest("SHA-256", new TextEncoder().encode(JSON.stringify({id, payload: csvBatch})));
  return "IMPORT:" + id + ":" + Buffer.from(hash).toString("hex");
}

for (const resolution of ["cancel", "APPLIED", "CANCELED"]) test("CSV requires a new preview after " + resolution, async () => {
  const receipt = resolution === "cancel" ? null : {status: resolution, action: resolution === "APPLIED" ? "IMPORT" : null};
  const {app, field, preview, apply, cancel, writes, storage} = csvPanel([csvFirst, csvSecond], undefined, {receipt});
  storage.set(csvKey, await pendingCsv());
  if (resolution === "cancel") await app.month();
  await preview();
  assert.equal(field("apply").disabled, false);
  if (resolution === "cancel") await cancel();
  else await app.month();
  assert.equal(storage.size, 0);
  assert.equal(field("apply").disabled, true);
  assert.equal(field("list").children.length, 0);
  assert.equal(field("input").value, csvBatch);
  assert.match(field("message").textContent, resolution === "APPLIED" ? /confirmad/ : /cancelad/);
  await apply();
  assert.deepEqual(writes, []);
  await preview();
  assert.equal(field("apply").disabled, false);
  await apply();
  assert.deepEqual(writes, [csvBatch]);
});

test("CSV receipt recovery replaces the lost result without leaving old rows", async () => {
  const {app, field, preview, apply, writes} = csvPanel([csvFirst, csvSecond], async () => { throw new Error("lost"); },
    {receipt: {status: "APPLIED", action: "IMPORT"}});
  await preview();
  await apply();
  assert.match(field("message").textContent, /não confirmado/);
  await app.month();
  assert.doesNotMatch(field("message").textContent, /não confirmado|pendente/);
  assert.match(field("message").textContent, /confirmad/);
  assert.equal(field("list").children.length, 0);
  assert.equal(field("input").value, csvBatch);
  await apply();
  assert.deepEqual(writes, [csvBatch]);
});

test("CSV cancellation during the preview digest invalidates the delayed result", async () => {
  let finish;
  const crypto = {subtle: {digest: (...args) => new Promise(resolve => { finish = () => resolve(webcrypto.subtle.digest(...args)); })}};
  const {app, field, preview, cancel, storage} = csvPanel([csvFirst, csvSecond], undefined, {crypto, receipt:null});
  storage.set(csvKey, await pendingCsv());
  await app.month();
  const reading = preview();
  await waitForTestCallback(() => finish);
  await cancel();
  finish();
  await reading;
  assert.equal(field("apply").disabled, true);
  assert.equal(field("list").children.length, 0);
  assert.match(field("message").textContent, /cancelad/);
  assert.equal(field("input").value, csvBatch);
});

test("CSV discards the preview on owner storage changes and reconciles a remote receipt", async () => {
  const {app, field, preview, apply, notify, storage, writes} = csvPanel([csvFirst, csvSecond], undefined,
    {receipt: {status: "APPLIED", action: "IMPORT"}});
  const pending = await pendingCsv();
  await preview();
  notify({key: csvKey + "-other", oldValue: null, newValue: pending});
  assert.equal(field("apply").disabled, false);
  storage.set(csvKey, pending);
  notify({key: csvKey, oldValue: null, newValue: pending});
  assert.equal(field("apply").disabled, true);
  assert.equal(field("list").children.length, 0);
  storage.delete(csvKey);
  notify({key: csvKey, oldValue: pending, newValue: null});
  await app.month();
  assert.match(field("message").textContent, /confirmad/);
  assert.equal(field("input").value, csvBatch);
  await apply();
  assert.deepEqual(writes, []);
});

for (const change of ["removed", "replaced", "created"]) test("CSV rechecks the " + change + " key under the write lock", async () => {
  let acquire;
  const navigator = {locks: {request: (name, options, fn) => new Promise(resolve => { acquire = () => resolve(fn({})); })}};
  const {field, preview, apply, storage, writes} = csvPanel([csvFirst, csvSecond], undefined, {navigator});
  if (change !== "created") storage.set(csvKey, await pendingCsv());
  await preview();
  assert.equal(field("apply").disabled, false);
  const saving = apply();
  await waitForTestCallback(() => acquire);
  const next = change === "removed" ? null : await pendingCsv("00000000-0000-4000-8000-000000000072");
  if (next) storage.set(csvKey, next);
  else storage.delete(csvKey);
  acquire();
  await saving;
  assert.deepEqual(writes, []);
  assert.equal(storage.get(csvKey) || null, next);
  assert.equal(field("apply").disabled, true);
  assert.equal(field("preview").disabled, false);
  assert.equal(field("list").children.length, 0);
  assert.equal(field("input").value, csvBatch);
  assert.match(field("message").textContent, /prévia/);
});

test("CSV explicit retry after a matching preview reuses the original pending key", async () => {
  const {preview, apply, storage, sent, writes} = csvPanel([csvFirst, csvSecond]);
  const pending = await pendingCsv();
  storage.set(csvKey, pending);
  await preview();
  await apply();
  assert.deepEqual(writes, [csvBatch]);
  assert.equal(sent.find(request => request.method === "PUT").url, "/api/manual-csv/" + pending.split(":")[1]);
  assert.equal(storage.size, 0);
});

for (const stage of ["preview", "write"]) test("CSV discards a key replaced during the " + stage + " digest before the storage event", async () => {
  let finish, delay = stage === "preview";
  const crypto = {subtle: {digest: (...args) => delay
    ? new Promise(resolve => { finish = () => resolve(webcrypto.subtle.digest(...args)); })
    : webcrypto.subtle.digest(...args)}};
  const {field, preview, apply, storage, writes} = csvPanel([csvFirst, csvSecond], undefined, {crypto});
  storage.set(csvKey, await pendingCsv());
  if (stage === "write") {
    await preview();
    assert.equal(field("apply").disabled, false);
    delay = true;
  }
  const request = stage === "write" ? apply() : preview();
  await waitForTestCallback(() => finish);
  const newer = await pendingCsv("00000000-0000-4000-8000-000000000072");
  storage.set(csvKey, newer);
  finish();
  await request;
  assert.equal(storage.get(csvKey), newer);
  assert.equal(field("apply").disabled, true);
  assert.equal(field("list").children.length, 0);
  assert.match(field("message").textContent, /prévia/);
  assert.deepEqual(writes, []);
});

for (const [problem, rows] of [
  ["empty", []], ["truncated", [csvFirst]], ["reordered", [csvSecond, csvFirst]],
  ["unknown state", [csvFirst, {...csvSecond, state: "OTHER"}]],
  ["unknown duplicate flag", [{...csvFirst, possibleDuplicate: "true"}, csvSecond]],
  ["duplicate flag on repeated", [csvFirst, {...csvSecond, possibleDuplicate: true}]],
  ["missing comparison on repeated", [csvFirst, {...csvSecond, matchesCurrent: undefined}]],
  ["non-boolean comparison", [csvFirst, {...csvSecond, matchesCurrent: "true"}]],
  ["comparison on new", [{...csvFirst, matchesCurrent: true}, csvSecond]],
  ["comparison on conflict", [csvFirst, {...csvSecond, state: "CONFLICT"}]],
  ["different amount", [csvFirst, {...csvSecond, amountMinor: 99999999998}]],
  ["different description", [csvFirst, {...csvSecond, description: "Outro"}]],
  ["different type", [csvFirst, {...csvSecond, kind: "INCOME"}]],
  ["different date", [csvFirst, {...csvSecond, date: "2026-01-03"}]],
  ["different id", [csvFirst, {...csvSecond, id: "c"}]]
]) test("CSV rejects a preview with " + problem + " before displaying any rows", async () => {
  const {field, preview, apply, writes} = csvPanel(rows);
  await preview();
  assert.equal(field("apply").disabled, true);
  assert.equal(field("list").children.length, 0);
  assert.match(field("message").textContent, /prévia/i);
  await apply();
  assert.equal(writes.length, 0);
});

test("CSV alerts require explicit acceptance and reset when previewed again", async () => {
  const rows = [{...csvFirst, possibleDuplicate: true}, csvSecond];
  const {field, preview, apply, writes} = csvPanel(rows);
  await preview();
  assert.match(field("list").children[0].textContent, /Possível duplicata/);
  assert.equal(field("warning-choice").hidden, false);
  assert.equal(field("apply").disabled, true);
  await apply();
  assert.deepEqual(writes, []);
  field("warning-accept").checked = true;
  field("warning-accept").listeners.change();
  assert.equal(field("apply").disabled, false);
  await preview();
  assert.equal(field("warning-accept").checked, false);
  assert.equal(field("apply").disabled, true);
  field("warning-accept").checked = true;
  field("warning-accept").listeners.change();
  await apply();
  assert.deepEqual(writes, [csvBatch]);
  assert.equal(field("warning-choice").hidden, true);
});

test("CSV removes only the chosen suspicious row and requires a fresh preview", async () => {
  const rows = [{...csvFirst, possibleDuplicate: true}, csvSecond];
  const {field, preview, apply, writes} = csvPanel(rows);
  await preview();
  const remove = field("list").children[0].children[0];
  remove.listeners.click();
  assert.equal(field("input").value, csvBatch.replace(csvBatch.split("\n")[1] + "\n", ""));
  assert.equal(field("list").children.length, 0);
  assert.equal(field("warning-choice").hidden, true);
  assert.equal(field("apply").disabled, true);
  await apply();
  assert.deepEqual(writes, []);
  rows.shift();
  await preview();
  assert.equal(field("apply").disabled, false);
});

for (const state of ["edited", "pending", "logout"]) test("CSV old remove action cannot change " + state + " batch", async () => {
  const {field, preview, app, enter, storage} = csvPanel([{...csvFirst, possibleDuplicate:true}, csvSecond]);
  await preview();
  const remove = field("list").children[0].children[0];
  if (state === "edited") enter("new draft");
  if (state === "pending") storage.set(csvKey, await pendingCsv());
  if (state === "logout") app.logout();
  const value = field("input").value;
  remove.listeners.click();
  assert.equal(field("input").value, value);
});

test("CSV matching pending import can be recovered without editing suspected entries", async () => {
  const {field, preview, apply, writes, storage} = csvPanel([{...csvFirst, possibleDuplicate:true}, csvSecond]);
  storage.set(csvKey, await pendingCsv());
  await preview();
  assert.equal(field("warning-choice").hidden, true);
  assert.equal(field("list").children[0].children.length, 0);
  assert.equal(field("apply").disabled, false);
  await apply();
  assert.deepEqual(writes, [csvBatch]);
});

test("CSV distinguishes an edited import without blocking an idempotent retry", async () => {
  const {field, preview, apply, writes} = csvPanel([csvFirst, {...csvSecond, matchesCurrent: false}]);
  await preview();
  assert.match(field("list").children[1].textContent, /já importado.*alterado no diário/);
  assert.equal(field("apply").disabled, false);
  await apply();
  assert.deepEqual(writes, [csvBatch]);
});

test("CSV blocks both versions of an ambiguous OFX card and asks the owner to review the issuer", async () => {
  const old = "ofx_card_" + "a".repeat(32);
  for (const id of [old, old + "_" + "b".repeat(32)]) {
    const card = {...csvSecond, id, state:"CONFLICT", matchesCurrent:undefined};
    const {field, enter, preview, apply, writes} = csvPanel([csvFirst, card]);
    enter(csvBatch.replace("\nb,", "\n" + id + ","));
    await preview();
    assert.match(field("message").textContent, /cartão.*emissor/);
    assert.match(field("list").children[1].textContent, /conflito/);
    assert.equal(field("apply").disabled, true);
    await apply();
    assert.deepEqual(writes, []);
  }
});

test("CSV confirms exactly the reviewed body once and keeps conflicts visible but disabled", async () => {
  const rows = [csvFirst, {...csvSecond, state: "CONFLICT", matchesCurrent: undefined}];
  const {field, preview, apply, writes} = csvPanel(rows);
  await preview();
  assert.equal(field("list").children.length, 2);
  assert.match(field("list").children[1].textContent, /conflito/);
  assert.equal(field("apply").disabled, true);
  rows[1] = csvSecond;
  await preview();
  assert.equal(field("apply").disabled, false);
  assert.match(field("list").children[0].textContent, /Café <teste>.*R\$ 1,23.*novo/);
  assert.match(field("list").children[1].textContent, /R\$ 999\.999\.999,99.*já importado/);
  await Promise.all([apply(), apply()]);
  assert.deepEqual(writes, [csvBatch]);
  assert.equal(field("apply").disabled, true);
  assert.match(field("message").textContent, /Importação confirmada/);
});

for (const outcome of ["success", "lost", "logout"]) test("CSV edits while saving preserve the new text after " + outcome, async () => {
  let finish;
  const rows = [csvFirst, csvSecond];
  const {field, enter, preview, apply, app, writes, sent} = csvPanel(rows, () => new Promise((resolve, reject) => {
    finish = () => outcome === "lost" ? reject(new Error("lost")) : resolve({ok: true, status: 204});
  }));
  await preview();
  const saving = apply();
  await waitForTestCallback(() => finish);
  const edited = csvBatch.replace("a,", "c,");
  enter(edited);
  rows[0] = {...csvFirst, id: "c"};
  await preview();
  assert.equal(sent.filter(request => request.url.endsWith("/preview")).length, 1);
  if (outcome === "logout") app.logout();
  finish();
  await saving;
  assert.deepEqual(writes, [csvBatch]);
  assert.equal(field("input").value, outcome === "logout" ? "" : edited);
  assert.equal(field("preview").disabled, false);
  assert.equal(field("apply").disabled, true);
  assert.equal(field("list").children.length, 0);
  if (outcome === "logout") assert.equal(field("message").textContent, "");
  else {
    assert.match(field("message").textContent, /anterior/);
    assert.match(field("message").textContent, outcome === "lost" ? /não confirmado/ : /confirmado/);
    await preview();
    assert.equal(field("apply").disabled, outcome === "lost");
    assert.match(field("list").children[0].textContent, /^c ·/);
    if (outcome === "lost") {
      assert.match(field("message").textContent, /pendente/);
      enter(csvBatch);
      rows[0] = csvFirst;
      await preview();
      assert.equal(field("apply").disabled, false);
      assert.deepEqual(writes, [csvBatch]);
    }
  }
});

test("CSV edits during a month refresh do not leave a stale waiting message", async () => {
  let finish;
  const {field, preview, apply, enter, writes} = csvPanel([csvFirst, csvSecond], undefined, {
    monthResponse: () => new Promise(resolve => { finish = () => resolve({ok: false, status: 503}); })
  });
  await preview();
  const saving = apply();
  await waitForTestCallback(() => finish);
  assert.match(field("message").textContent, /confirmada/);
  enter("novo conteúdo");
  finish();
  await saving;
  assert.match(field("message").textContent, /nova prévia/);
  assert.equal(field("preview").disabled, false);
  assert.equal(field("apply").disabled, true);
  assert.deepEqual(writes, [csvBatch]);
});

test("CSV shows a confirmed rejection when a 409 is followed by a successful cancellation", async () => {
  const {field, preview, apply, sent, storage} = csvPanel([csvFirst, csvSecond], async () => ({ok: false, status: 409}));
  await preview();
  await apply();
  assert.equal(sent.filter(request => request.url.endsWith("/cancel")).length, 1);
  assert.equal(storage.size, 0);
  assert.match(field("message").textContent, /rejeitad/);
  assert.doesNotMatch(field("message").textContent, /não confirmado|cancele/);
  assert.equal(field("input").value, csvBatch);
  assert.equal(field("apply").disabled, true);
  assert.equal(field("preview").disabled, false);
});

test("CSV preview response cannot confirm edited text or survive logout", async () => {
  const controls = new Map(); let release;
  function element() { return {value: "", hidden: false, listeners: {}, children: [], textContent: "", addEventListener(type, handler) { this.listeners[type] = handler; }, replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); }, setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}}; }
  const document = {getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); }, createElement() { return element(); }};
  const owner = "00000000-0000-4000-8000-000000000002";
  const fetch = async (url) => {
    if (url === "/api/csrf") return {ok: true, json: async () => ({headerName: "X-CSRF", token: "synthetic"})};
    if (url === "/api/manual-csv/preview") return new Promise((resolve) => { release = resolve; });
    return new Promise(() => {});
  };
  const isolated = testContext({document, URLSearchParams, TextEncoder, fetch});
  const app = vm.runInContext(source + `\n;ledgerOwnerToken = '${owner}'; ({logout: showLogin})`, isolated);
  document.getElementById("csv-input").value = "synthetic";
  const pending = document.getElementById("csv-preview").listeners.click();
  await waitForTestCallback(() => release);
  app.logout();
  release({ok: true, json: async () => [{id: "a", date: "2026-01-01", description: "synthetic", amountMinor: 1, kind: "EXPENSE", state: "NEW", possibleDuplicate: false}]});
  await pending;
  assert.equal(document.getElementById("csv-input").value, "");
  assert.equal(document.getElementById("csv-list").children.length, 0);
  assert.equal(document.getElementById("csv-apply").disabled, true);
});

test("CSV pending after reload can be canceled and another tab reconciles cancellation", async () => {
  const storage = new Map(), callbacks = []; let canceled = false, removed;
  const owner = "00000000-0000-4000-8000-000000000002", id = "00000000-0000-4000-8000-000000000001";
  function element() { return {value: "", hidden: false, listeners: {}, children: [], textContent: "", addEventListener(type, handler) { this.listeners[type] = handler; }, replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); }, setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}}; }
  const localStorage = {getItem: (k) => storage.get(k) || null, setItem: (k, v) => storage.set(k, v), removeItem: (k) => { removed = storage.get(k); storage.delete(k); }};
  const fetch = async (url, options = {}) => {
    if (url === "/api/csrf") return {ok: true, json: async () => ({headerName: "X-CSRF", token: "synthetic"})};
    if (url.startsWith("/api/manual-csv/") && options.method === "PUT") throw new Error("lost");
    if (url.endsWith("/cancel")) { canceled = true; return {ok: true}; }
    if (url.startsWith("/api/ledger-operations/")) return canceled ? {ok: true, json: async () => ({status: "CANCELED", action: null})} : {ok: false, status: 404};
    if (url.startsWith("/api/transactions?")) return {ok: true, json: async () => ({month: new URLSearchParams(url.split("?")[1]).get("month"), currency: "BRL", ownerToken: owner, expensesMinor: 0, incomeMinor: 0, transactions: [], expensesByCategory: [], budgets: []})};
    return new Promise(() => {});
  };
  function make() {
    const controls = new Map(), document = {getElementById(key) { if (!controls.has(key)) controls.set(key, element()); return controls.get(key); }, createElement() { return element(); }};
    const window = {addEventListener(type, callback) { if (type === "storage") callbacks.push(callback); }};
    const app = vm.runInContext(source + `\n;ledgerOwnerToken = '${owner}'; ({write: writeLedgerOperation, load: loadMonth})`, testContext({document, window, URLSearchParams, TextEncoder, localStorage, fetch, crypto: {randomUUID: () => id, subtle: webcrypto.subtle}}));
    document.getElementById("month").value = "2026-01"; return {app, document};
  }
  const a = make(), b = make(); await new Promise((resolve) => setImmediate(resolve));
  const csv = "id,date,description,amount_minor,kind\na,2026-01-01,Synthetic,123,EXPENSE";
  await a.app.write("IMPORT", csv);
  await b.app.load(); assert.equal(b.document.getElementById("expenses").textContent, "—");
  await assert.rejects(b.app.write("IMPORT", csv + "\n"), /mesmos dados/);
  await b.document.getElementById("ledger-cancel-pending").listeners.click();
  assert.equal(canceled, true); assert.ok(removed); assert.equal(storage.size, 0);
  for (const callback of callbacks) callback({key: `gastos-ledger-operation:${owner}`, oldValue: removed, newValue: null});
  await a.app.load(); assert.notEqual(a.document.getElementById("expenses").textContent, "—");
});

function transferPageFixture() {
  const controls = new Map(), reads = [], writes = [];
  function element() {
    return {value: "", hidden: false, disabled: false, textContent: "", children: [], listeners: {},
      replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); },
      addEventListener(type, callback) { this.listeners[type] = callback; }, setAttribute() {}, reset() {}, focus() {},
      querySelector() { return {disabled: false}; }};
  }
  const get = id => { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); };
  const fetch = url => new Promise(resolve => { if (url.startsWith("/api/transfers?")) reads.push(resolve); });
  const context = testContext({document:{getElementById:get, createElement:element}, fetch, writes});
  const app = vm.runInContext(source + `
    ledgerOwnerToken = "${testOwnerToken}";
    writeLedgerOperation = async (action, payload) => { writes.push(action); return false; };
    ({load: loadTransfers, pending() { ledgerRefreshRequired = true; }, clear: () => clearTransfers("Atualizando")})
  `, context);
  const push = async payload => {
    reads.shift()({ok: true, json: async () => payload});
    await new Promise(resolve => setImmediate(resolve));
  };
  const row = id => ({id, date:"2026-02-10", description:"Sintético", accountName:id, amountMinor:100, revision:0});
  const page = {candidates:[row("a"), row("b")], links:[], moreCandidates:true, moreLinks:false};
  const link = {id:"link", firstId:"c", firstDescription:"Compra", firstDate:"2026-02-01", firstAccount:"Origem",
    secondId:"d", secondDescription:"Crédito", secondDate:"2026-02-01", secondAccount:"Destino", amountMinor:100};
  return {app, page, link, writes, push, get};
}

test("transfer pagination suspends edits and discards a choice that changed revision", async () => {
  const {app, page, link, get, push, writes} = transferPageFixture();
  app.load(); await push({...page, links:[link]});
  const oldButton = get("transfer-list").children[0].children[1];
  get("transfer-first").value = "a"; get("transfer-second").value = "b";
  get("transfer-candidates-next").listeners.click();
  assert.ok(get("transfer-first").disabled && get("transfer-second").disabled);
  assert.ok(get("transfer-link").disabled);
  assert.equal(get("transfer-list").children.length, 0);
  await oldButton.listeners.click();
  assert.deepEqual(writes, []);
  await push({...page, candidates:[{...page.candidates[0], revision:1}], moreCandidates:false});
  assert.equal(get("transfer-first").value, "");
  assert.equal(get("transfer-second").value, "b");
  assert.equal(get("transfer-first").disabled, false);
  assert.match(get("transfer-status").textContent, /selecione novamente/i);
  await get("transfer-link").listeners.click();
  assert.deepEqual(writes, []);
});

test("an original linked on another page cannot be selected again", async () => {
  const {app, page, link, get, push} = transferPageFixture();
  app.load(); await push(page);
  get("transfer-first").value = "a"; get("transfer-second").value = "b";
  get("transfer-candidates-next").listeners.click();
  await push({...page, candidates:[], links:[{...link, firstId:"b"}], moreCandidates:false});
  assert.equal(get("transfer-first").value, "a");
  assert.equal(get("transfer-second").value, "");
  assert.equal(get("transfer-second").children.some(item => item.value === "b"), false);
});

for (const reason of ["duplicate", "revision", "date", "amount", "account", "link", "member", "more", "oversized", "pending", "stale"]) {
  test("transfer controls stay unavailable after " + reason, async () => {
    const {app, page, link, get, push, writes} = transferPageFixture();
    app.load();
    switch (reason) {
      case "duplicate": page.candidates.push(page.candidates[0]); break;
      case "revision": page.candidates[0].revision = -1; break;
      case "date": page.candidates[1].date = "2026-02-30"; break;
      case "amount": page.candidates[0].amountMinor = 0; break;
      case "account": page.candidates[0].accountName = ""; break;
      case "link": page.links = [link, link]; break;
      case "member": page.links = [{...link, secondId:"b"}]; break;
      case "more": page.moreLinks = "false"; break;
      case "oversized": page.candidates = Array.from({length:201}, (_, i) => ({...page.candidates[0], id:String(i)})); break;
      case "pending": app.pending(); break;
      case "stale": app.clear(); break;
    }
    await push(page);
    assert.equal(get("transfer-first").children.length, 0);
    assert.ok(get("transfer-second").disabled && get("transfer-link").disabled);
    assert.equal(get("transfer-list").children.length, 0);
    assert.deepEqual(writes, []);
  });
}

test("transfer candidates stay selected across pages and link without direction", async () => {
  const controls = new Map(), sent = [];
  function element() { return {value: "", hidden: false, listeners: {}, children: [], textContent: "", addEventListener(type, handler) { this.listeners[type] = handler; }, replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); }, setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}}; }
  const document = {getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); }, createElement() { return element(); }};
  const owner = "00000000-0000-4000-8000-000000000002", first = "00000000-0000-4000-8000-000000000003", second = "00000000-0000-4000-8000-000000000004";
  const row = (id) => ({id, date: "2026-01-01", description: "synthetic", amountMinor: 123, accountName: id, revision: 0});
  const fetch = async (url, options = {}) => {
    if (url === "/api/csrf") return {ok: true, json: async () => ({headerName: "X-CSRF", token: "synthetic"})};
    if (url.startsWith("/api/transfers?")) { const next = url.includes("candidateOffset=200"); return {ok: true, json: async () => ({candidates: [row(next ? second : first)], links: [], moreCandidates: !next, moreLinks: false})}; }
    if (url.includes("/transfer") && options.method === "PUT") { sent.push(JSON.parse(options.body)); throw new Error("lost"); }
    return new Promise(() => {});
  };
  const isolated = testContext({document, URLSearchParams, TextEncoder, fetch});
  const app = vm.runInContext(source + `\n;ledgerOwnerToken = '${owner}'; ({load: loadTransfers})`, isolated);
  await app.load(); document.getElementById("transfer-first").value = first;
  document.getElementById("transfer-candidates-next").listeners.click();
  await new Promise((resolve) => setImmediate(resolve));
  assert.equal(document.getElementById("transfer-first").value, first);
  document.getElementById("transfer-second").value = second;
  await document.getElementById("transfer-link").listeners.click();
  assert.equal(sent.length, 1); assert.equal(sent[0].firstId, first); assert.equal(sent[0].secondId, second);
  assert.equal(Object.hasOwn(sent[0], "direction"), false);
  assert.equal(document.getElementById("transfer-list").children.length, 0);
  assert.match(document.getElementById("transfer-status").textContent, /não confirmado/);
});

test("transfer button is available after a lock error before submission", async () => {
  const controls = new Map();
  function element() { return {value: "", hidden: false, listeners: {}, children: [], textContent: "", addEventListener(type, handler) { this.listeners[type] = handler; }, replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); }, setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}}; }
  const document = {getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); }, createElement() { return element(); }};
  const owner = "00000000-0000-4000-8000-000000000002";
  const rows = ["a", "b"].map((id) => ({id, date: "2026-01-01", description: "synthetic", amountMinor: 123, accountName: id, revision: 0}));
  const fetch = async (url) => url.startsWith("/api/transfers?") ? {ok: true, json: async () => ({candidates: rows, links: [], moreCandidates: false, moreLinks: false})} : new Promise(() => {});
  const app = vm.runInContext(source + `\n;ledgerOwnerToken = '${owner}'; ({load: loadTransfers})`, testContext({document, URLSearchParams, TextEncoder, fetch, navigator: {}}));
  await app.load(); document.getElementById("transfer-first").value = "a"; document.getElementById("transfer-second").value = "b";
  await document.getElementById("transfer-link").listeners.click();
  assert.equal(document.getElementById("transfer-link").disabled, false);
  assert.match(document.getElementById("transfer-status").textContent, /navegador/);
});

for (const action of ["TRANSFER_LINK", "TRANSFER_UNLINK"]) test(`lost ${action} is hidden until canceled receipt resolves`, async () => {
  const controls = new Map(), storage = new Map(); let canceled = false;
  function element() { return {value: "", hidden: false, listeners: {}, children: [], textContent: "", addEventListener(type, handler) { this.listeners[type] = handler; }, replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); }, setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}}; }
  const document = {getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); }, createElement() { return element(); }};
  const localStorage = {getItem: (k) => storage.get(k) || null, setItem: (k, v) => storage.set(k, v), removeItem: (k) => storage.delete(k)};
  const owner = "00000000-0000-4000-8000-000000000002", id = "00000000-0000-4000-8000-000000000001";
  const fetch = async (url, options = {}) => {
    if (url === "/api/csrf") return {ok: true, json: async () => ({headerName: "X-CSRF", token: "synthetic"})};
    if (url.endsWith("/transfer") && options.method === "PUT") throw new Error("lost");
    if (url.endsWith("/cancel")) { canceled = true; return {ok: true}; }
    if (url.startsWith("/api/ledger-operations/")) return canceled ? {ok: true, json: async () => ({status: "CANCELED", action: null})} : {ok: false, status: 404};
    if (url.startsWith("/api/transactions?")) return {ok: true, json: async () => ({month: document.getElementById("month").value, currency: "BRL", ownerToken: owner, expensesMinor: 0, incomeMinor: 0, transactions: [], expensesByCategory: [], budgets: []})};
    return new Promise(() => {});
  };
  const app = vm.runInContext(source + `\n;ledgerOwnerToken = '${owner}'; ({write: writeLedgerOperation, load: loadMonth})`, testContext({document, URLSearchParams, TextEncoder, localStorage, fetch, crypto: {randomUUID: () => id, subtle: webcrypto.subtle}}));
  await app.write(action, {action, linkId: "synthetic"});
  assert.match([...storage.values()][0], new RegExp(`^${action}:`));
  await app.load(); assert.equal(document.getElementById("expenses").textContent, "—");
  await document.getElementById("ledger-cancel-pending").listeners.click();
  assert.equal(canceled, true); assert.equal(storage.size, 0);
});

test("uncertain account rename hides transfer labels and blocks old refresh", async () => {
  const controls = new Map(); let resolveWrite, reads = 0;
  function element() { return {value: "", hidden: false, listeners: {}, children: [], textContent: "", addEventListener(type, handler) { this.listeners[type] = handler; }, replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); }, setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}}; }
  const document = {getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); }, createElement() { return element(); }};
  const fetch = async (url, options = {}) => {
    if (url === "/api/csrf") return {ok: true, json: async () => ({headerName: "X-CSRF", token: "synthetic"})};
    if (url.endsWith("/account") && options.method === "PUT") return new Promise((_resolve, reject) => { resolveWrite = reject; });
    if (url.startsWith("/api/transfers?")) { reads++; return {ok: true, json: async () => ({candidates: [], links: [], moreCandidates: false, moreLinks: false})}; }
    return new Promise(() => {});
  };
  const app = vm.runInContext(source + `\n;ledgerOwnerToken = '${testOwnerToken}'; ({change: changeAccount, load: loadTransfers})`, testContext({document, URLSearchParams, TextEncoder, fetch}));
  const pending = app.change("ACCOUNT_EDIT", {action: "ACCOUNT_EDIT", accountId: "synthetic", revision: 0, name: "new", kind: "ACCOUNT"});
  await waitForTestCallback(() => resolveWrite);
  await app.load(); assert.equal(reads, 0);
  resolveWrite(new Error("lost")); await pending; await app.load();
  assert.equal(reads, 0); assert.match(document.getElementById("transfer-status").textContent, /indisponíveis/);
});

for (const changed of [false, true]) test(`lost account creation receipt ${changed ? "preserves newer form" : "clears confirmed form"}`, async () => {
  const controls = new Map(), storage = new Map();
  function element() { return {value: "", hidden: false, listeners: {}, children: [], textContent: "", addEventListener(type, handler) { this.listeners[type] = handler; }, replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); }, setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}}; }
  const document = {getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); }, createElement() { return element(); }};
  const localStorage = {getItem: (k) => storage.get(k) || null, setItem: (k, v) => storage.set(k, v), removeItem: (k) => storage.delete(k)};
  const owner = "00000000-0000-4000-8000-000000000002", id = "00000000-0000-4000-8000-000000000001";
  const fetch = async (url, options = {}) => {
    if (url === "/api/csrf") return {ok: true, json: async () => ({headerName: "X-CSRF", token: "synthetic"})};
    if (url.endsWith("/account") && options.method === "PUT") throw new Error("lost");
    if (url.startsWith("/api/ledger-operations/")) return {ok: true, json: async () => ({status: "APPLIED", action: "ACCOUNT_CREATE"})};
    if (url.startsWith("/api/transactions?")) return {ok: true, json: async () => ({month: document.getElementById("month").value, currency: "BRL", ownerToken: owner, expensesMinor: 0, incomeMinor: 0, transactions: [], expensesByCategory: [], budgets: []})};
    return new Promise(() => {});
  };
  const app = vm.runInContext(source + `\n;ledgerOwnerToken = '${owner}'; ({write: writeLedgerOperation, load: loadMonth})`, testContext({document, URLSearchParams, TextEncoder, localStorage, fetch, crypto: {randomUUID: () => id, subtle: webcrypto.subtle}}));
  const body = {action: "ACCOUNT_CREATE", name: "synthetic", kind: "ACCOUNT"};
  document.getElementById("account-name").value = body.name; document.getElementById("account-kind").value = body.kind;
  await app.write("ACCOUNT_CREATE", body);
  assert.match([...storage.values()][0], /^ACCOUNT_CREATE:[0-9a-f-]+:[0-9a-f]{96}$/);
  assert.ok(![...storage.values()][0].includes("synthetic"));
  if (changed) document.getElementById("account-name").value = "newer";
  await app.load();
  assert.equal(document.getElementById("account-name").value, changed ? "newer" : "");
  assert.equal(storage.size, 0);
});

test("account operation pending across tabs hides accounts until cancellation receipt", async () => {
  const storage = new Map(), callbacks = []; let canceled = false, removed;
  const owner = "00000000-0000-4000-8000-000000000002", id = "00000000-0000-4000-8000-000000000001";
  function element() { return {value: "", hidden: false, listeners: {}, children: [], textContent: "", addEventListener(type, handler) { this.listeners[type] = handler; }, replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); }, setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}}; }
  const localStorage = {getItem: (k) => storage.get(k) || null, setItem: (k, v) => storage.set(k, v), removeItem: (k) => { removed = storage.get(k); storage.delete(k); }};
  const fetch = async (url, options = {}) => {
    if (url === "/api/csrf") return {ok: true, json: async () => ({headerName: "X-CSRF", token: "synthetic"})};
    if (url.endsWith("/account") && options.method === "PUT") throw new Error("lost");
    if (url.endsWith("/cancel")) { canceled = true; return {ok: true}; }
    if (url.startsWith("/api/ledger-operations/")) return canceled ? {ok: true, json: async () => ({status: "CANCELED", action: null})} : {ok: false, status: 404};
    if (url.startsWith("/api/transactions?")) return {ok: true, json: async () => ({month: new URLSearchParams(url.split("?")[1]).get("month"), currency: "BRL", ownerToken: owner, expensesMinor: 0, incomeMinor: 0, transactions: [], expensesByCategory: [], budgets: []})};
    return new Promise(() => {});
  };
  function make() {
    const controls = new Map(), document = {getElementById(key) { if (!controls.has(key)) controls.set(key, element()); return controls.get(key); }, createElement() { return element(); }};
    const window = {addEventListener(type, callback) { if (type === "storage") callbacks.push(callback); }};
    const app = vm.runInContext(source + `\n;ledgerOwnerToken = '${owner}'; ({write: writeLedgerOperation, load: loadMonth})`, testContext({document, window, URLSearchParams, TextEncoder, localStorage, fetch, crypto: {randomUUID: () => id, subtle: webcrypto.subtle}}));
    document.getElementById("month").value = "2026-01"; return {app, document};
  }
  const a = make(), b = make(); await new Promise((resolve) => setImmediate(resolve));
  await a.app.write("ACCOUNT_BALANCE", {action: "ACCOUNT_BALANCE", accountId: "synthetic", amountMinor: -123, date: "2026-01-01", revision: 0});
  for (const callback of callbacks) callback({key: `gastos-ledger-operation:${owner}`, oldValue: null, newValue: [...storage.values()][0]});
  await b.app.load(); assert.equal(b.document.getElementById("account-list").children.length, 0);
  await b.document.getElementById("ledger-cancel-pending").listeners.click();
  assert.equal(canceled, true); assert.ok(removed); assert.equal(storage.size, 0);
  for (const callback of callbacks) callback({key: `gastos-ledger-operation:${owner}`, oldValue: removed, newValue: null});
  await a.app.load(); assert.notEqual(a.document.getElementById("expenses").textContent, "—");
});

test("logout during account CSRF leaves only commitment and sends no write", async () => {
  const controls = new Map(), storage = new Map(); let finishCsrf, writes = 0;
  function element() { return {value: "", hidden: false, listeners: {}, children: [], textContent: "", addEventListener(type, handler) { this.listeners[type] = handler; }, replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); }, setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}}; }
  const document = {getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); }, createElement() { return element(); }};
  const localStorage = {getItem: (k) => storage.get(k) || null, setItem: (k, v) => storage.set(k, v), removeItem: (k) => storage.delete(k)};
  const owner = "00000000-0000-4000-8000-000000000002";
  const fetch = async (url, options = {}) => { if (url === "/api/csrf") return new Promise((resolve) => { finishCsrf = resolve; }); if (options.method === "PUT") writes++; return new Promise(() => {}); };
  const app = vm.runInContext(source + `\n;ledgerOwnerToken = '${owner}'; ({write: writeLedgerOperation, logout: showLogin})`, testContext({document, URLSearchParams, TextEncoder, localStorage, fetch}));
  const pending = app.write("ACCOUNT_CREATE", {action: "ACCOUNT_CREATE", name: "synthetic", kind: "ACCOUNT"});
  await waitForTestCallback(() => finishCsrf);
  app.logout(); finishCsrf({ok: true, json: async () => ({headerName: "X-CSRF", token: "synthetic"})}); await assert.rejects(pending, /Sessão alterada/);
  assert.equal(writes, 0); assert.equal(storage.size, 0);
});

test("account read started before lost edit cannot restore stale names", async () => {
  const controls = new Map(); let finishRead, failWrite;
  function element() { return {value: "", hidden: false, listeners: {}, children: [], textContent: "", addEventListener(type, handler) { this.listeners[type] = handler; }, replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); }, setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}}; }
  const document = {getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); }, createElement() { return element(); }};
  const owner = "00000000-0000-4000-8000-000000000002";
  const fetch = async (url, options = {}) => {
    if (url === "/api/csrf") return {ok: true, json: async () => ({headerName: "X-CSRF", token: "synthetic"})};
    if (url === "/api/accounts") return new Promise((resolve) => { finishRead = resolve; });
    if (url.endsWith("/account") && options.method === "PUT") return new Promise((_resolve, reject) => { failWrite = reject; });
    return new Promise(() => {});
  };
  const app = vm.runInContext(source + `\n;ledgerOwnerToken = '${owner}'; ({read: loadAccounts, change: changeAccount})`, testContext({document, URLSearchParams, TextEncoder, fetch}));
  const read = app.read();
  const write = app.change("ACCOUNT_EDIT", {action: "ACCOUNT_EDIT", accountId: "synthetic", revision: 0, name: "new", kind: "ACCOUNT"});
  await waitForTestCallback(() => failWrite);
  failWrite(new Error("lost")); await write;
  finishRead({ok: true, json: async () => [{id: "a", name: "old", kind: "ACCOUNT", balanceStatus: "UNKNOWN", balanceMinor: null, balanceDate: null, currency: "BRL", balanceRevision: 0, metadataRevision: 0}]});
  await read; assert.equal(document.getElementById("account-list").children.length, 0);
});

test("transfer read started before lost account edit cannot restore stale names", async () => {
  const controls = new Map(); let finishRead, failWrite;
  function element() { return {value: "", hidden: false, listeners: {}, children: [], textContent: "", addEventListener(type, handler) { this.listeners[type] = handler; }, replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); }, setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}}; }
  const document = {getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); }, createElement() { return element(); }};
  const owner = "00000000-0000-4000-8000-000000000002";
  const fetch = async (url, options = {}) => {
    if (url === "/api/csrf") return {ok: true, json: async () => ({headerName: "X-CSRF", token: "synthetic"})};
    if (url.startsWith("/api/transfers?")) return new Promise((resolve) => { finishRead = resolve; });
    if (url.endsWith("/account") && options.method === "PUT") return new Promise((_resolve, reject) => { failWrite = reject; });
    return new Promise(() => {});
  };
  const app = vm.runInContext(source + `\n;ledgerOwnerToken = '${owner}'; ({read: loadTransfers, change: changeAccount})`, testContext({document, URLSearchParams, TextEncoder, fetch}));
  const read = app.read();
  const write = app.change("ACCOUNT_EDIT", {action: "ACCOUNT_EDIT", accountId: "synthetic", revision: 0, name: "new", kind: "ACCOUNT"});
  await waitForTestCallback(() => failWrite);
  failWrite(new Error("lost")); await write;
  finishRead({ok: true, json: async () => ({candidates: [{id: "a", date: "2026-01-01", description: "synthetic", amountMinor: 1, accountName: "old", revision: 0}], links: [], moreCandidates: false, moreLinks: false})});
  await read; assert.equal(document.getElementById("transfer-first").children.length, 0);
  assert.equal(document.getElementById("transfer-link").disabled, true);
});

for (const missing of [true, false]) test(`account receipt preserves pending if commitment key is ${missing ? "missing" : "replaced"}`, async () => {
  const controls = new Map(), storage = new Map();
  function element() { return {value: "", hidden: false, listeners: {}, children: [], textContent: "", addEventListener(type, handler) { this.listeners[type] = handler; }, replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); }, setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}}; }
  const document = {getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); }, createElement() { return element(); }};
  const localStorage = {getItem: (k) => storage.get(k) || null, setItem: (k, v) => storage.set(k, v), removeItem: (k) => storage.delete(k)};
  const owner = "00000000-0000-4000-8000-000000000002", id = "00000000-0000-4000-8000-000000000001";
  storage.set(`gastos-ledger-operation:${owner}`, `ACCOUNT_CREATE:${id}:${"a".repeat(96)}`);
  const fetch = async (url) => {
    if (url === "/api/csrf") return {ok: true, json: async () => ({headerName: "X-CSRF", token: "synthetic"})};
    if (url.includes("/account-commitment?")) return missing ? {ok: false, status: 409} : {ok: true, json: async () => ({commitment: "b".repeat(96)})};
    if (url.startsWith("/api/ledger-operations/")) return {ok: true, json: async () => ({status: "APPLIED", action: "ACCOUNT_CREATE"})};
    if (url.startsWith("/api/transactions?")) return {ok: true, json: async () => ({month: document.getElementById("month").value, currency: "BRL", ownerToken: owner, expensesMinor: 0, incomeMinor: 0, transactions: [], expensesByCategory: [], budgets: []})};
    return new Promise(() => {});
  };
  const app = vm.runInContext(source + `\n;ledgerOwnerToken = '${owner}'; authenticated = true; ({load: loadMonth})`, testContext({document, URLSearchParams, TextEncoder, localStorage, fetch, customAccountCommitment: true}));
  document.getElementById("account-name").value = "synthetic"; document.getElementById("account-kind").value = "ACCOUNT";
  await app.load();
  assert.equal(storage.size, 1); assert.equal(document.getElementById("account-name").value, "synthetic");
  assert.equal(document.getElementById("account-list").children.length, 0);
});

test("logout after account commitment preserves pending and prevents write", async () => {
  const controls = new Map(), storage = new Map(); let release, csrfCount = 0, writes = 0;
  function element() { return {value: "", hidden: false, listeners: {}, children: [], textContent: "", addEventListener(type, handler) { this.listeners[type] = handler; }, replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); }, setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}}; }
  const document = {getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); }, createElement() { return element(); }};
  const localStorage = {getItem: (k) => storage.get(k) || null, setItem: (k, v) => storage.set(k, v), removeItem: (k) => storage.delete(k)};
  const owner = "00000000-0000-4000-8000-000000000002";
  const fetch = async (url, options = {}) => {
    if (url === "/api/csrf") { csrfCount++; if (csrfCount === 2) return new Promise((resolve) => { release = resolve; }); return {ok: true, json: async () => ({headerName: "X-CSRF", token: "synthetic"})}; }
    if (url.endsWith("/account") && options.method === "PUT") writes++;
    return new Promise(() => {});
  };
  const app = vm.runInContext(source + `\n;ledgerOwnerToken = '${owner}'; ({write: writeLedgerOperation, logout: showLogin})`, testContext({document, URLSearchParams, TextEncoder, localStorage, fetch}));
  const pending = app.write("ACCOUNT_CREATE", {action: "ACCOUNT_CREATE", name: "synthetic", kind: "ACCOUNT"});
  await waitForTestCallback(() => release);
  app.logout(); release({ok: true, json: async () => ({headerName: "X-CSRF", token: "synthetic"})}); await pending;
  assert.equal(writes, 0); assert.equal(storage.size, 1); assert.ok(![...storage.values()][0].includes("synthetic"));
});

for (const action of ["ACCOUNT_CREATE", "ACCOUNT_EDIT"]) test(`conclusive ${action} receipt resolves without HMAC when no valid create form needs comparison`, async () => {
  const controls = new Map(), storage = new Map(); let commitments = 0;
  function element() { return {value: "", hidden: false, listeners: {}, children: [], textContent: "", addEventListener(type, handler) { this.listeners[type] = handler; }, replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); }, setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}}; }
  const document = {getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); }, createElement() { return element(); }};
  const localStorage = {getItem: (k) => storage.get(k) || null, setItem: (k, v) => storage.set(k, v), removeItem: (k) => storage.delete(k)};
  const owner = "00000000-0000-4000-8000-000000000002", id = "00000000-0000-4000-8000-000000000001";
  storage.set(`gastos-ledger-operation:${owner}`, `${action}:${id}:${"a".repeat(96)}`);
  const fetch = async (url) => {
    if (url.includes("/account-commitment?")) { commitments++; return {ok: false, status: 409}; }
    if (url.startsWith("/api/ledger-operations/")) return {ok: true, json: async () => ({status: "APPLIED", action})};
    if (url.startsWith("/api/transactions?")) return {ok: true, json: async () => ({month: document.getElementById("month").value, currency: "BRL", ownerToken: owner, expensesMinor: 0, incomeMinor: 0, transactions: [], expensesByCategory: [], budgets: []})};
    return new Promise(() => {});
  };
  const app = vm.runInContext(source + `\n;ledgerOwnerToken = '${owner}'; authenticated = true; ({load: loadMonth})`, testContext({document, URLSearchParams, TextEncoder, localStorage, fetch, customAccountCommitment: true}));
  await app.load(); assert.equal(storage.size, 0); assert.equal(commitments, 0);
});

test("refund-only month displays negative category and exact budget difference", () => {
  const controls = new Map();
  function element() { return {value: "", hidden: false, listeners: {}, children: [], textContent: "", addEventListener(type, handler) { this.listeners[type] = handler; }, replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); }, setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}}; }
  const document = {getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); }, createElement() { return element(); }};
  const app = vm.runInContext(source + "\n;({report: renderCategoryReport, budgets: renderBudgets, signed: formatBalance})", testContext({document, URLSearchParams, TextEncoder, fetch: () => new Promise(() => {})}));
  const group = {categoryId: "c", categoryName: "Casa", parentId: null, parentName: null, amountMinor: -100};
  app.report([group], -100); assert.equal(document.getElementById("category-report-list").children[0].children[1].textContent, "- R$ 1,00");
  assert.equal(app.signed(-100), "- R$ 1,00");
  app.budgets([{categoryId: "c", categoryName: "Casa", parentId: null, parentName: null, amountMinor: 0, revision: 0}], [group], "2026-02");
  assert.match(document.getElementById("budget-list").children[0].children[0].textContent, /Gasto líquido - R\$ 1,00.*Diferença matemática para o limite R\$ 1,00/);
  app.budgets([{categoryId: "c", categoryName: "Casa", parentId: null, parentName: null, amountMinor: 99999999999, revision: 0}], [{...group, amountMinor: -Number.MAX_SAFE_INTEGER}], "2026-02");
  assert.match(document.getElementById("budget-list").children[0].children[0].textContent, /Diferença matemática para o limite R\$ 90\.072\.992\.547\.409,90/);
});

for (const changed of [false, true]) test(`confirmed lost refund requires deliberate new amount and ${changed ? "preserves edited" : "retains"} text`, async () => {
  const controls = new Map(), storage = new Map(); let writes = 0;
  function element() { return {value: "", hidden: false, listeners: {}, children: [], textContent: "", addEventListener(type, handler) { this.listeners[type] = handler; }, replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); }, setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}}; }
  const document = {getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); }, createElement() { return element(); }};
  const localStorage = {getItem: (k) => storage.get(k) || null, setItem: (k, v) => storage.set(k, v), removeItem: (k) => storage.delete(k)};
  const owner = "00000000-0000-4000-8000-000000000002", id = "00000000-0000-4000-8000-000000000001", original = "00000000-0000-4000-8000-000000000003";
  const fetch = async (url, options = {}) => {
    if (url === "/api/csrf") return {ok: true, json: async () => ({headerName: "X-CSRF", token: "synthetic"})};
    if (url.endsWith("/refund") && options.method === "PUT") { writes++; throw new Error("lost"); }
    if (url.startsWith("/api/ledger-operations/")) return {ok: true, json: async () => ({status: "APPLIED", action: "REFUND_CREATE"})};
    if (url.startsWith("/api/refunds/candidates?")) return {ok: true, json: async () => ({candidates: [{id: original, date: "2026-01-01", description: "synthetic", kind: "EXPENSE", amountMinor: 10000, refundedMinor: 3000, revision: 0}], more: false})};
    if (url.startsWith("/api/transactions?")) return {ok: true, json: async () => ({month: document.getElementById("month").value, currency: "BRL", ownerToken: owner, expensesMinor: -3000, incomeMinor: 0, transactions: [], refunds: [{id, originalId: original, date: "2026-02-01", originalDescription: "synthetic", amountMinor: 3000, originalDate: "2026-01-01", originalAmountMinor: 10000, originalKind: "EXPENSE", voided: false}], expensesByCategory: [{categoryId: null, categoryName: null, parentId: null, parentName: null, amountMinor: -3000}], budgets: []})};
    return new Promise(() => {});
  };
  const app = vm.runInContext(source + `\n;ledgerOwnerToken = '${owner}'; authenticated = true; ({load: loadMonth, candidates: loadRefundCandidates})`, testContext({document, URLSearchParams, TextEncoder, localStorage, fetch, crypto: {randomUUID: () => id, subtle: webcrypto.subtle}}));
  await new Promise((resolve) => setImmediate(resolve));
  await app.candidates(); document.getElementById("refund-original").value = original; document.getElementById("refund-date").value = "2026-02-01"; document.getElementById("refund-amount").value = "30,00";
  document.getElementById("refund-amount").listeners.input(); await document.getElementById("refund-submit").listeners.click();
  assert.equal(writes, 1, document.getElementById("refund-status").textContent); assert.match([...storage.values()][0], /^REFUND_CREATE:[0-9a-f-]+:[0-9a-f]{96}$/);
  if (changed) { document.getElementById("refund-amount").value = "20,00"; document.getElementById("refund-amount").listeners.input(); }
  await app.load(); await new Promise((resolve) => setImmediate(resolve));
  assert.equal(storage.size, 0); assert.equal(document.getElementById("refund-amount").value, changed ? "20,00" : "30,00");
  assert.equal(document.getElementById("refund-submit").disabled, true);
  assert.match(document.getElementById("refund-status").textContent, /anterior confirmado/);
  await document.getElementById("refund-submit").listeners.click(); assert.equal(writes, 1);
});

for (const action of ["REFUND_CREATE", "REFUND_DELETE"]) test(`lost ${action} hides monthly net across tabs until cancellation`, async () => {
  const storage = new Map(), callbacks = []; let canceled = false, removed;
  const owner = "00000000-0000-4000-8000-000000000002", id = "00000000-0000-4000-8000-000000000001";
  function element() { return {value: "", hidden: false, listeners: {}, children: [], textContent: "", addEventListener(type, handler) { this.listeners[type] = handler; }, replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); }, setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}}; }
  const localStorage = {getItem: (k) => storage.get(k) || null, setItem: (k, v) => storage.set(k, v), removeItem: (k) => { removed = storage.get(k); storage.delete(k); }};
  const fetch = async (url, options = {}) => {
    if (url === "/api/csrf") return {ok: true, json: async () => ({headerName: "X-CSRF", token: "synthetic"})};
    if (url.endsWith("/refund") && options.method === "PUT") throw new Error("lost");
    if (url.endsWith("/cancel")) { canceled = true; return {ok: true}; }
    if (url.startsWith("/api/ledger-operations/")) return canceled ? {ok: true, json: async () => ({status: "CANCELED", action: null})} : {ok: false, status: 404};
    if (url.startsWith("/api/transactions?")) return {ok: true, json: async () => ({month: new URLSearchParams(url.split("?")[1]).get("month"), currency: "BRL", ownerToken: owner, expensesMinor: -60, incomeMinor: 0, transactions: [], refunds: [], expensesByCategory: [{categoryId: null, categoryName: null, parentId: null, parentName: null, amountMinor: -60}], budgets: []})};
    return new Promise(() => {});
  };
  function make() {
    const controls = new Map(), document = {getElementById(key) { if (!controls.has(key)) controls.set(key, element()); return controls.get(key); }, createElement() { return element(); }};
    const window = {addEventListener(type, callback) { if (type === "storage") callbacks.push(callback); }};
    const app = vm.runInContext(source + `\n;ledgerOwnerToken = '${owner}'; ({write: writeLedgerOperation, load: loadMonth})`, testContext({document, window, URLSearchParams, TextEncoder, localStorage, fetch, crypto: {randomUUID: () => id, subtle: webcrypto.subtle}}));
    document.getElementById("month").value = "2026-02"; return {app, document};
  }
  const a = make(), b = make(); await new Promise((resolve) => setImmediate(resolve));
  const body = action === "REFUND_CREATE" ? {action, originalId: id, revision: 0, date: "2026-02-01", amountMinor: 60} : {action, refundId: id};
  await a.app.write(action, body);
  assert.match([...storage.values()][0], new RegExp(`^${action}:[0-9a-f-]+:[0-9a-f]{96}$`));
  for (const callback of callbacks) callback({key: `gastos-ledger-operation:${owner}`, oldValue: null, newValue: [...storage.values()][0]});
  await b.app.load(); assert.equal(b.document.getElementById("expenses").textContent, "—");
  await b.document.getElementById("ledger-cancel-pending").listeners.click();
  assert.equal(canceled, true); assert.ok(removed); assert.equal(storage.size, 0);
  for (const callback of callbacks) callback({key: `gastos-ledger-operation:${owner}`, oldValue: removed, newValue: null});
  await a.app.load(); assert.equal(a.document.getElementById("expenses").textContent, "- R$ 0,60");
});

function refundSelectionApp(page, overrides = {}) {
  let ready = false;
  const controls = new Map(), requests = [];
  function element() {
    return {
      value: "", hidden: false, disabled: false, listeners: {}, children: [], textContent: "", attributes: {}, open: false,
      addEventListener(type, handler) { this.listeners[type] = handler; },
      replaceChildren(...children) { this.children = children; },
      append(...children) { this.children.push(...children); },
      setAttribute(name, value) { this.attributes[name] = value; }, removeAttribute(name) { delete this.attributes[name]; }, getAttribute(name) { return this.attributes[name] ?? null; },
      showModal() { this.open = true; }, close() { this.open = false; },
      contains(node) { return this === node || this.children.some(child => child.contains(node)); },
      get isConnected() { return [...controls.values()].some(root => root.contains(this)); },
      reset() {}, focus() { document.activeElement = this; }, querySelector() { return {disabled: false}; },
      querySelectorAll() { return this.children.flatMap(child => [child, ...child.querySelectorAll()]); }
    };
  }
  const document = {
    getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); },
    createElement() { return element(); }
  };
  const fetch = async (url, options = {}) => {
    if (!url.startsWith("/api/refunds/candidates?")) {
      if (ready && overrides.fetch) return overrides.fetch(url, options);
      return new Promise(() => {});
    }
    requests.push({url, context: options.headers?.["X-Ledger-Context"]});
    return page(requests.length);
  };
  const app = vm.runInContext(source + `\n;ledgerOwnerToken = '${testOwnerToken}'; authenticated = true;
    ({load: loadRefundCandidates, month: loadMonth, logout: showLogin, pending: hideLedgerUntilResolved,
      write: writeLedgerOperation, owner: () => ledgerOwnerToken, aux: fetchLedger, categories: loadCategories,
      session: (id) => { authenticated = true; ledgerOwnerToken = invoiceOwnerToken = installmentOwnerToken = id; },
      installments: loadInstallments, invoices: loadInvoices,
      finance: writeFinance, purchase: writeInstallment, link: writeInstallmentLink})`,
    testContext({...overrides, document, fetch, URLSearchParams, TextEncoder}));
  ready = true;
  const control = (name) => document.getElementById("refund-" + name);
  const select = (id) => { control("original").value = id; control("original").listeners.change(); };
  return {app, control, select, requests, document};
}

function refundRows() {
  const prefix = "Despesa de teste " + "x".repeat(76);
  return [
    {id: "00000000-0000-4000-8000-000000000001", date: "2026-12-02", description: prefix + " A <teste>",
      kind: "EXPENSE", amountMinor: 10000, refundedMinor: 2525, revision: 0},
    {id: "00000000-0000-4000-8000-000000000002", date: "2026-12-03", description: prefix + " B",
      kind: "CARD_PURCHASE", amountMinor: 123456, refundedMinor: 123455, revision: 3}
  ];
}

test("refund selection shows full text and exact original, refunded and available cents", async () => {
  const rows = refundRows();
  const {app, control, select, requests} = refundSelectionApp(() => ({ok: true, json: async () => ({candidates: rows, more: false})}));
  await app.load();
  assert.equal(requests[0].context, testOwnerToken);
  assert.equal(control("selection").hidden, true);
  control("amount").listeners.input();
  assert.equal(control("submit").disabled, true);
  select(rows[0].id);
  assert.equal(control("selection").hidden, false);
  assert.equal(control("selection-description").textContent, rows[0].description);
  assert.equal(control("selection-date").textContent, "02/12/2026");
  assert.equal(control("selection-original").textContent, "R$ 100,00");
  assert.equal(control("selection-refunded").textContent, "R$ 25,25");
  assert.equal(control("selection-available").textContent, "R$ 74,75");
  select(rows[1].id);
  assert.equal(control("selection-description").textContent, rows[1].description);
  assert.equal(control("selection-date").textContent, "03/12/2026");
  assert.equal(control("selection-original").textContent, "R$ 1.234,56");
  assert.equal(control("selection-refunded").textContent, "R$ 1.234,55");
  assert.equal(control("selection-available").textContent, "R$ 0,01");
  select("");
  assert.equal(control("selection").hidden, true);
  assert.equal(control("submit").disabled, true);
  for (const field of ["description", "date", "original", "refunded", "available", "kind", "reference"]) {
    assert.equal(control("selection-" + field).textContent, "");
  }
});

test("refund selection clears before pagination, rejects incomplete or duplicate data, and forgets old totals", async () => {
  let finish;
  const rows = refundRows();
  const {app, control, select} = refundSelectionApp((attempt) => {
    if (attempt === 2) return new Promise((resolve) => { finish = resolve; });
    const result = attempt === 1 ? rows : attempt === 3 ? [rows[0], rows[0]]
      : [{...rows[0], refundedMinor: 4000}];
    return {ok: true, json: async () => ({candidates: result, more: true})};
  });
  await app.load(); select(rows[0].id);
  control("next").listeners.click();
  assert.equal(control("selection").hidden, true);
  assert.equal(control("original").children.length, 0);
  finish({ok: true, json: async () => ({candidates: [rows[0], {...rows[1], amountMinor: null}], more: false})});
  await new Promise((resolve) => setImmediate(resolve));
  for (let pass = 0; pass < 2; pass++) {
    if (pass) await app.load();
    assert.equal(control("original").children.length, 0);
    control("amount").listeners.input();
    assert.equal(control("submit").disabled, true);
    assert.equal(control("selection-description").textContent, "");
  }
  await app.load();
  assert.equal(control("selection").hidden, true);
  select(rows[0].id);
  assert.equal(control("selection-available").textContent, "R$ 60,00");
  app.pending();
  assert.equal(control("selection-description").textContent, "");
  assert.equal(control("selection").hidden, true);
});

test("refund selection cannot reappear after logout or a different ledger context", async () => {
  const rows = refundRows();
  for (const change of ["logout", "different"]) {
    let finish;
    const {app, control, select} = refundSelectionApp((attempt) => {
      if (attempt === 1) return {ok: true, json: async () => ({candidates: rows, more: true})};
      if (change === "different") return {ok: false, status: 412};
      return {ok: true, json: async () => new Promise((resolve) => { finish = resolve; })};
    });
    await app.load(); select(rows[0].id);
    const pending = app.load();
    if (change === "logout") {
      await new Promise((resolve) => setImmediate(resolve));
      app.logout();
      finish({candidates: rows, more: false});
    }
    await pending;
    assert.equal(control("original").children.length, 0);
    assert.equal(control("selection").hidden, true);
    assert.equal(control("selection-description").textContent, "");
    assert.equal(control("submit").disabled, true);
  }
});

test("refund draft is discarded if the month comes from a different signed-in user", async () => {
  const rows = refundRows();
  const {app, control, select, document, requests} = refundSelectionApp(
    () => ({ok: true, json: async () => ({candidates: rows, more: false})}),
    {fetch: async (url) => {
      if (!url.startsWith("/api/transactions?")) return new Promise(() => {});
      return {ok: true, json: async () => ({month: "2026-12", currency: "BRL", ownerToken: rows[1].id,
        expensesMinor: 0, incomeMinor: 0, transactions: [], refunds: [], expensesByCategory: [], budgets: []})};
    }});
  document.getElementById("month").value = "2026-12";
  await app.load(); select(rows[0].id);
  control("date").value = "2026-12-05"; control("amount").value = "10,00"; control("amount").listeners.input();
  assert.equal(control("submit").disabled, false);
  await app.month();
  assert.equal(app.owner(), null);
  assert.equal(requests.length, 1);
  assert.equal(control("date").value, "");
  assert.equal(control("amount").value, "");
  assert.equal(control("submit").disabled, true);
  assert.equal(control("selection").hidden, true);
  assert.match(document.getElementById("login-message").textContent, /sessão mudou/i);
});

test("refund selection distinguishes otherwise identical expenses and card purchases", async () => {
  const [a, b] = refundRows();
  const candidates = [a, {...a, id: b.id, kind: b.kind}];
  const {app, control, select} = refundSelectionApp(() => ({ok: true, json: async () => ({candidates, more: false})}));
  await app.load();
  for (const [index, kind] of ["Despesa", "Compra no cartão"].entries()) {
    select(candidates[index].id);
    assert.equal(control("selection-kind").textContent, kind);
    assert.equal(control("selection-reference").textContent, candidates[index].id);
    assert.ok(control("original").children[index + 1].textContent.includes(kind));
  }
});

test("the spending link has a light keyboard indicator on the dark card", () => {
  const styles = fs.readFileSync(path.join(__dirname, "../../main/resources/static/styles.css"), "utf8");
  assert.match(styles, /\.main-card a:focus-visible\s*\{[^}]*outline-color:\s*#fff\b/);
});

test("the month selector preserves keyboard focus and readable reference text", () => {
  const styles = fs.readFileSync(path.join(__dirname, "../../main/resources/static/styles.css"), "utf8");
  const rule = selector => styles.match(selector)?.[1] || "";
  const root = rule(/:root\s*\{([^}]*)\}/);
  const colors = new Map(Array.from(root.matchAll(/(--[\w-]+):\s*(#[0-9a-f]{6})/gi), match => [match[1], match[2]]));
  const month = rule(/\.month-control input\s*\{([^}]*)\}/);
  assert.ok(month);
  assert.doesNotMatch(month, /outline(?:-style|-width)?:\s*(?:none|0\b)/);
  assert.match(styles, /input:focus-visible[^{]*\{[^}]*outline:\s*[2-9]px solid/);
  const luminance = hex => {
    const rgb = hex.slice(1).match(/../g).map(channel => parseInt(channel, 16) / 255);
    const [r, g, b] = rgb.map(v => v <= 0.04045 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4);
    return r * 0.2126 + g * 0.7152 + b * 0.0722;
  };
  for (const selector of [/\.month-control span\s*\{([^}]*)\}/, /\.transaction-meta\s*\{([^}]*)\}/]) {
    const value = rule(selector).match(/(?:^|;)\s*color:\s*(?:var\((--[\w-]+)\)|(#[\da-f]{6}))/i);
    assert.ok(value);
    const color = value[2] || colors.get(value[1]);
    assert.ok(color);
    assert.ok(1.05 / (luminance(color) + 0.05) >= 4.5);
  }
});

test("refund selection uses a persistent live region before the fields and wraps the history", () => {
  const html = fs.readFileSync(path.join(__dirname, "../../main/resources/static/index.html"), "utf8");
  const styles = fs.readFileSync(path.join(__dirname, "../../main/resources/static/styles.css"), "utf8");
  assert.match(html, /id="refund-original"[^>]+aria-describedby="refund-selection-status"/);
  assert.match(html, /id="refund-selection-status" role="status" aria-atomic="true">\s*<div[^>]+id="refund-selection" hidden>/);
  assert.ok(html.indexOf('id="refund-selection"') < html.indexOf('id="refund-date"'));
  assert.match(styles, /#refund-list li span\s*\{[^}]*overflow-wrap:\s*anywhere/);
});

class February2027 extends Date {
  constructor() { super(2027, 1, 1); }
}

function ledgerSessionApp(handler, storage = new Map(), extra = {}) {
  const sent = [];
  const localStorage = {
    getItem: (k) => storage.get(k) || null,
    setItem: (k, v) => storage.set(k, v),
    removeItem: (k) => storage.delete(k)
  };
  const app = refundSelectionApp(() => ({ok: true, json: async () => ({candidates: refundRows(), more: false})}), {
    customAccountCommitment: true, localStorage, ...extra,
    fetch: async (url, options) => {
      if (url === "/api/csrf") {
        if (extra.beforeHeaders) await extra.beforeHeaders();
        return {ok: true, json: async () => ({headerName: "X-CSRF", token: "synthetic"})};
      }
      sent.push({url, method: options.method, context: options.headers?.["X-Ledger-Context"], csrf: options.headers?.["X-CSRF"]});
      if (url.includes("/refund-commitment?")) {
        return {ok: true, json: async () => ({commitment: "a".repeat(96)})};
      }
      if (url.startsWith("/api/transactions?")) {
        if (extra.monthResponse) return extra.monthResponse();
        const month = new URL(url, "http://localhost").searchParams.get("month");
        return {ok: true, json: async () => ({month, currency: "BRL", ownerToken: testOwnerToken,
          expensesMinor: 0, incomeMinor: 0, transactions: [], refunds: [], expensesByCategory: [], budgets: []})};
      }
      return handler(url, options);
    }
  });
  app.document.getElementById("month").value = "2026-12";
  app.document.getElementById("category-recovery").hidden = true;
  return {...app, sent, storage};
}

const testRefund = {action: "REFUND_CREATE", originalId: refundRows()[0].id, revision: 0, date: "2026-12-04", amountMinor: 1};

test("ledger context keeps a lost refund until its owner recovers the receipt", async () => {
  const key = "gastos-ledger-operation:" + testOwnerToken;
  const a = ledgerSessionApp(async (url, options) => {
    if (url.endsWith("/refund")) throw new Error("lost");
    if (url.endsWith("/cancel")) {
      return options.headers["X-Ledger-Context"] === testOwnerToken ? {ok: false, status: 412} : {ok: true, status: 204};
    }
    return new Promise(() => {});
  });
  assert.equal(await a.app.write(testRefund.action, testRefund), false);
  const saved = a.storage.get(key);
  assert.match(saved, /^REFUND_CREATE:/);
  await a.document.getElementById("ledger-cancel-pending").listeners.click();
  assert.equal(a.storage.get(key), saved);
  assert.equal(a.app.owner(), null);
  assert.match(a.document.getElementById("login-message").textContent, /sessão mudou/i);
  assert.equal(a.sent.length, 3);
  for (const request of a.sent) {
    assert.equal(request.context, testOwnerToken);
    assert.equal(request.csrf, "synthetic");
  }
  const back = ledgerSessionApp(async (url) => url.startsWith("/api/ledger-operations/")
    ? {ok: true, json: async () => ({status: "APPLIED", action: testRefund.action})}
    : new Promise(() => {}), a.storage);
  await back.app.month();
  assert.equal(back.storage.size, 0);
  assert.equal(back.sent.filter((request) => request.method === "PUT").length, 0);
  assert.ok(back.sent.some((request) => request.url.startsWith("/api/ledger-operations/")));
  assert.ok(back.sent.every((request) => request.context === testOwnerToken));
  assert.match(back.document.getElementById("form-message").textContent, /anterior confirmada/i);
});

for (const changedAt of ["write", "cancel", "receipt"]) {
  test(`ledger context preserves the original operation on session change at ${changedAt}`, async () => {
    const a = ledgerSessionApp(async (url) => {
      if (url.endsWith("/refund")) {
        if (changedAt === "receipt") throw new Error("lost");
        return {ok: false, status: changedAt === "write" ? 412 : 409};
      }
      if (url.startsWith("/api/ledger-operations/")) return {ok: false, status: 412};
      return new Promise(() => {});
    });
    assert.equal(await a.app.write(testRefund.action, testRefund), false);
    if (changedAt === "receipt") await a.app.month();
    assert.equal(a.app.owner(), null);
    assert.equal(a.storage.size, 1);
    assert.equal(a.sent.filter(({url}) => url.endsWith("/cancel")).length, changedAt === "cancel" ? 1 : 0);
    assert.ok(a.sent.every((request) => request.context === testOwnerToken));
  });
}

test("ledger context does not reuse an old payload if a lock resolves after logout", async () => {
  let run;
  const navigator = {locks: {request: (_key, _options, callback) => new Promise((resolve, reject) => {
    run = () => callback({}).then(resolve, reject);
  })}};
  const a = ledgerSessionApp(async () => ({ok: true, status: 204}), new Map(), {navigator});
  const pending = a.app.write(testRefund.action, testRefund);
  a.app.logout();
  await run();
  assert.equal(await pending, false);
  assert.deepEqual(a.sent, []);
  assert.equal(a.storage.size, 0);
});

test("a new login can load the current month after logout with an empty month", async () => {
  const months = [];
  const {document, app} = refundSelectionApp(() => ({ok: true, json: async () => ({candidates: [], more: false})}), {
    Date: February2027,
    fetch: async (url) => {
      if (url === "/api/csrf") return {ok: true, json: async () => ({headerName: "X-CSRF", token: "synthetic"})};
      if (url === "/login" || url === "/logout") return {ok: true, status: 204};
      if (!url.startsWith("/api/transactions?")) return {ok: false, status: 503};
      const month = new URL(url, "http://localhost").searchParams.get("month");
      months.push(month);
      if (month !== "2027-02") return {ok: false, status: 400};
      return {ok: true, json: async () => ({month, currency: "BRL", ownerToken: testOwnerToken,
        expensesMinor: 0, incomeMinor: 0, transactions: [], refunds: [], expensesByCategory: [], budgets: []})};
    }
  });
  const field = (id) => document.getElementById(id);
  field("month").value = "";
  field("account-kind").value = "WALLET";
  await field("logout").listeners.click();
  assert.equal(field("app-view").hidden, true);
  await field("login-form").listeners.submit({preventDefault() {}});
  assert.deepEqual(months, ["2027-02"]);
  assert.equal(field("month").value, "2027-02");
  assert.equal(field("account-kind").value, "ACCOUNT");
  assert.equal(app.owner(), testOwnerToken);
  assert.equal(field("app-view").hidden, false);
  assert.equal(field("login-view").hidden, true);
});

test("ledger context keeps the panel closed if the first month fails after login", async () => {
  const sent = [];
  const a = refundSelectionApp(() => ({}), {fetch: async (url) => {
    sent.push(url);
    if (url === "/api/csrf") return {ok: true, json: async () => ({headerName: "X-CSRF", token: "synthetic"})};
    if (url === "/login") return {ok: true, status: 204};
    return {ok: false, status: 500};
  }});
  a.app.logout();
  await a.document.getElementById("login-form").listeners.submit({preventDefault() {}});
  assert.equal(a.app.owner(), null);
  assert.equal(a.document.getElementById("app-view").hidden, true);
  assert.equal(a.document.getElementById("login-view").hidden, false);
  assert.match(a.document.getElementById("login-message").textContent, /carregar/);
  assert.ok(sent.some((url) => url.startsWith("/api/transactions?")));
  await assert.rejects(a.app.aux("/api/recurrences", {method: "POST"}));
  await assert.rejects(a.app.aux("/api/categories", {cache: "no-store"}));
  assert.ok(!sent.includes("/api/recurrences") && !sent.includes("/api/categories"));
});

test("ledger context removes previous category names on session change and failed refresh", async () => {
  let fail = false;
  const a = ledgerSessionApp(async (url) => {
    if (url === "/api/categories") {
      if (fail) return {ok: false, status: 500};
      return {ok: true, json: async () => [{id: "synthetic-owner-a", name: "Só do primeiro usuário", parentId: null}]};
    }
    return {ok: false, status: 412};
  });
  const options = () => a.document.getElementById("category-parent").children.map((e) => e.textContent);
  await a.app.categories();
  assert.ok(options().includes("Só do primeiro usuário"));
  fail = true;
  await a.app.categories();
  assert.ok(!options().includes("Só do primeiro usuário"));
  fail = false;
  await a.app.categories();
  assert.ok(options().includes("Só do primeiro usuário"));
  await a.app.aux("/api/accounts", {cache: "no-store"});
  assert.equal(a.app.owner(), null);
  assert.ok(!options().includes("Só do primeiro usuário"));
});

for (const action of ["purchase", "card", "link", "cancelCard", "cancelLink", "cancelLedger"]) {
  test(`ledger context ignores an old ${action} callback after login as another user`, async () => {
    let resume;
    const navigator = {locks: {request: (_name, _options, callback) => new Promise((resolve, reject) => {
      resume = () => callback({}).then(resolve, reject);
    })}};
    const later = refundRows()[1].id, id = refundRows()[0].id;
    const otherKeys = new Map([
      ["gastos-finance-operation:" + later, "CARD:" + id + ":" + "a".repeat(64)],
      ["gastos-installment-link:" + later, "PUT:" + id + ":" + "b".repeat(64)],
      ["gastos-ledger-operation:" + later, "DELETE:" + id + ":" + "c".repeat(64)]
    ]);
    if (action === "cancelLedger") otherKeys.set("gastos-ledger-operation:" + testOwnerToken, "DELETE:" + id + ":" + "d".repeat(64));
    const storage = action.startsWith("cancel") ? new Map(otherKeys) : new Map();
    const a = ledgerSessionApp(async () => ({ok: false, status: 404}), storage, {navigator});
    a.app.session(testOwnerToken);
    if (action === "cancelLedger") {
      await a.app.month();
      assert.equal(a.document.getElementById("ledger-cancel-pending").hidden, false);
      a.sent.length = 0;
    }
    const actions = {
      purchase: () => a.app.purchase({name: "synthetic", count: 2, totalMinor: 1000, firstDate: "2026-12-01"}),
      card: () => a.app.finance("CARD", null, {name: "synthetic"}),
      link: () => a.app.link("PUT", null, {planId: id, partNumber: 1, transactionId: id, transactionRevision: 0}),
      cancelCard: () => a.document.getElementById("invoice-cancel-pending").listeners.click(),
      cancelLink: () => a.document.getElementById("installment-abort").listeners.click(),
      cancelLedger: () => a.document.getElementById("ledger-cancel-pending").listeners.click()
    };
    const pending = actions[action]();
    assert.equal(typeof resume, "function");
    a.app.logout();
    a.app.session(later);
    await resume();
    await pending;
    assert.deepEqual(a.sent, []);
    assert.deepEqual(a.storage, action.startsWith("cancel") ? otherKeys : new Map());
  });
}

for (const area of ["installments", "invoices"]) {
  test(`ledger context rejects a delayed ${area} receipt after another owner signs in`, async () => {
    let resume;
    const navigator = {locks: {request: (_name, callback) => new Promise((resolve, reject) => {
      resume = () => callback({}).then(resolve, reject);
    })}};
    const isCard = area === "invoices";
    const id = refundRows()[0].id;
    const key = (isCard ? "gastos-finance-operation:" : "gastos-installment-link:") + testOwnerToken;
    const pending = (isCard ? "CARD:" : "PUT:") + id + ":" + "a".repeat(64);
    const plan = {id, requestId: id, name: "Primeiro dono", totalMinor: 100, count: 1, firstDate: "2026-12-02",
      active: true, revision: 0, parts: [{number: 1, amountMinor: 100, referenceDate: "2026-12-02", linkId: null}]};
    const a = ledgerSessionApp(async (url) => {
      if (url === "/api/installment-plans") return {ok: true, json: async () => ({
        currency: "BRL", ownerToken: testOwnerToken, plans: [plan]})};
      if (url === "/api/manual-invoices") return {ok: true, json: async () => ({
        currency: "BRL", ownerToken: testOwnerToken, cards: [{id, name: plan.name}], invoices: []})};
      return {ok: true, json: async () => ({status: "CARD"})};
    }, new Map([[key, pending]]), {navigator});
    const request = a.app[area]();
    await waitForTestCallback(() => resume);
    a.app.logout();
    a.app.session(refundRows()[1].id);
    await resume(); await request;
    assert.equal(a.storage.get(key), pending);
    assert.equal(a.document.getElementById(isCard ? "invoice-card" : "installment-list").children.length, 0);
  });
}

test("ledger context prevents a lost category parent from becoming a top-level write", async () => {
  let fail = false;
  const a = ledgerSessionApp(async (url) => {
    if (url === "/api/categories" && !fail) return {ok: true, json: async () => [
      {id: "root", name: "Principal de teste", parentId: null}]};
    return {ok: false, status: 500};
  });
  await a.app.categories();
  const parent = a.document.getElementById("category-parent");
  parent.value = "root";
  a.document.getElementById("category-name").value = "Subcategoria";
  fail = true;
  await a.app.categories();
  assert.equal(parent.disabled, true);
  await a.document.getElementById("category-form").listeners.submit({preventDefault() {}});
  assert.equal(a.sent.filter((r) => r.method === "PUT").length, 0);
  assert.match(a.document.getElementById("category-message").textContent, /atualize/i);
  fail = false;
  await a.app.categories();
  assert.equal(parent.disabled, false);
  assert.equal(parent.value, "root");
});

test("ledger context keeps an unreserved category pending until confirmed cancellation", async () => {
  const key = "gastos-ledger-operation:" + testOwnerToken;
  const pending = "CATEGORY_CREATE:" + refundRows()[0].id + ":" + "a".repeat(96);
  const a = ledgerSessionApp(async (url) => {
    if (url.endsWith("/cancel")) return {ok: true, status: 204};
    if (url.startsWith("/api/ledger-operations/")) return {ok: false, status: 404};
    return new Promise(() => {});
  }, new Map([[key, pending]]));
  const field = (id) => a.document.getElementById(id);
  field("category-name").value = "Subcategoria";
  await a.app.month();
  await new Promise((resolve) => setImmediate(resolve));
  assert.equal(field("category-recovery").hidden, false);
  assert.equal(field("category-recovery-retry").disabled, true);
  assert.match(field("category-recovery-status").textContent, /Cancelar operação não confirmada/);
  assert.match(field("category-recovery-status").textContent, /confirmação/);
  assert.doesNotMatch(field("form-message").textContent, /Repita os mesmos dados/);
  await field("category-form").listeners.submit({preventDefault() {}});
  assert.match(field("category-message").textContent, /Retomar categoria/);
  assert.equal(a.storage.get(key), pending);
  assert.equal(a.sent.filter((r) => r.method === "PUT").length, 0);
  assert.equal(field("ledger-cancel-pending").hidden, false);
  await field("ledger-cancel-pending").listeners.click();
  assert.equal(a.storage.has(key), false);
  assert.equal(field("category-name").value, "Subcategoria");
  assert.equal(field("category-recovery").hidden, true);
});

test("ledger context restarts incomplete startup when another tab resolves the pending receipt", async () => {
  const callbacks = [];
  const window = {addEventListener(type, cb) { if (type === "storage") callbacks.push(cb); }};
  const id = refundRows()[0].id;
  const key = "gastos-ledger-operation:" + testOwnerToken;
  const pending = "DELETE:" + id + ":" + "c".repeat(64);
  let release, receipts = 0;
  const a = ledgerSessionApp(async (url) => {
    if (!url.startsWith("/api/ledger-operations/")) return new Promise(() => {});
    receipts++;
    if (receipts === 1) return new Promise((resolve) => { release = resolve; });
    return {ok: true, json: async () => ({status: "APPLIED", action: "DELETE"})};
  }, new Map([[key, pending]]), {window, Date: February2027});
  a.app.logout();
  a.document.getElementById("login-view").hidden = true;
  const boot = a.app.month();
  await waitForTestCallback(() => release);
  a.storage.delete(key);
  for (const cb of callbacks) cb({key, oldValue: pending, newValue: null});
  release({ok: false, status: 404});
  await boot;
  await new Promise((resolve) => setImmediate(resolve));
  assert.equal(receipts, 2);
  assert.equal(a.document.getElementById("app-view").hidden, false);
  assert.equal(a.document.getElementById("login-view").hidden, true);
  assert.equal(a.document.getElementById("expenses").textContent, "R$ 0,00");
});

test("refund history distinguishes a voided record from a current refund", () => {
  const controls = new Map();
  function element() { return {value: "", hidden: false, listeners: {}, children: [], textContent: "", addEventListener(type, handler) { this.listeners[type] = handler; }, replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); }, setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}}; }
  const document = {getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); }, createElement() { return element(); }};
  const render = vm.runInContext(source + "\n;renderRefunds", testContext({document, URLSearchParams, TextEncoder, fetch: () => new Promise(() => {})}));
  const item = {id: "r", originalId: "o", date: "2026-02-01", originalDescription: "synthetic", amountMinor: 30, originalDate: "2026-01-01", originalAmountMinor: 100, originalKind: "EXPENSE", voided: true};
  render([item, {...item, id: "active", voided: false}]);
  const rows = document.getElementById("refund-list").children;
  assert.match(rows[0].children[0].textContent, /Desfeito, não afeta o total/);
  assert.equal(rows[0].children[1].hidden, true); assert.equal(rows[1].children[1].hidden, false);
});

function evolutionPanel(reply) {
  const requests = [];
  const {app, document} = ledgerSessionApp(async (url) => {
    if (!url.startsWith("/api/evolution?")) return new Promise(() => {});
    requests.push(url);
    const params = new URL(url, "http://localhost").searchParams;
    return reply(params.get("start"), params.get("end"));
  });
  const field = (id) => document.getElementById("evolution-" + id);
  return {app, requests, field, month: document.getElementById("month")};
}

function evolutionText(node) {
  return [node.textContent, ...node.children.map(evolutionText)].join(" ").trim();
}

test("evolution shortcuts use the reference month, keep the year bounds and leave a manual range alone", async () => {
  const {app, field, month, requests} = evolutionPanel(() => ({ok: false}));
  month.value = "2027-01";
  for (const [size, start] of [[3, "2026-11"], [6, "2026-08"], [12, "2026-02"]]) {
    await field(size).listeners.click();
    assert.equal(requests.at(-1), "/api/evolution?start=" + start + "&end=2027-01");
    assert.equal(field("start").value, start);
    assert.equal(field("end").value, "2027-01");
  }
  month.value = "9998-12";
  await app.month();
  assert.equal(requests.at(-1), "/api/evolution?start=9998-01&end=9998-12");
  month.value = "0001-02";
  await field(3).listeners.click();
  assert.equal(requests.length, 4);
  assert.match(field("status").textContent, /0001/);
  assert.equal(field("start").value, "");
  assert.equal(field("end").value, "0001-02");
  month.value = "0001-03";
  await field(3).listeners.click();
  assert.equal(requests.at(-1), "/api/evolution?start=0001-01&end=0001-03");
  field("start").value = "2025-05";
  field("end").value = "2025-06";
  field("end").listeners.input();
  await field("form").listeners.submit({preventDefault() {}});
  month.value = "2026-05";
  await app.month();
  assert.equal(requests.length, 7);
  assert.equal(requests.at(-1), "/api/evolution?start=2025-05&end=2025-06");
});

test("evolution resets a pending period when the reference changes during response parsing", async () => {
  let finish;
  const {month, field} = evolutionPanel((start, end) => ({ok: true, json: () => new Promise((resolve) => {
    finish = () => resolve({start, end, currency: "BRL", months: ["2026-10", "2026-11", "2026-12"].map((m) =>
      ({month: m, hasRecords: true, expensesMinor: "85", incomeMinor: "20"}))});
  })}));
  const previous = field(3).listeners.click();
  await waitForTestCallback(() => finish);
  month.value = "2027-01";
  month.listeners.input();
  finish();
  await previous;
  assert.equal(field("totals").hidden, true);
  assert.equal(field("list").children.length, 0);
  assert.match(field("status").textContent, /Mês alterado/);
});

test("evolution totals stay exact beyond long, count missing months and clear with the session", async () => {
  const {app, field} = evolutionPanel((start, end) => ({ok: true, json: async () => ({start, end, currency: "BRL", months: [
    {month: "2026-10", hasRecords: true, expensesMinor: "-9223372036854775808", incomeMinor: "9223372036854775807"},
    {month: "2026-11", hasRecords: false, expensesMinor: null, incomeMinor: null},
    {month: "2026-12", hasRecords: true, expensesMinor: "-1", incomeMinor: "2"}
  ]})}));
  await field(3).listeners.click();
  assert.equal(field("totals").hidden, false);
  assert.equal(field("expenses").textContent, "- R$ 92.233.720.368.547.758,09");
  assert.equal(field("income").textContent, "R$ 92.233.720.368.547.758,09");
  assert.match(field("status").textContent, /2 meses com registros.*1 mês sem registros/);
  assert.match(evolutionText(field("list").children[0]), /Estornos acima dos gastos/);
  assert.match(evolutionText(field("list").children[0]), /- R\$ 92\.233\.720\.368\.547\.758,08/);
  assert.doesNotMatch(evolutionText(field("list").children[1]), /R\$/);
  app.logout();
  assert.equal(field("totals").hidden, true);
  assert.equal(field("expenses").textContent, "");
  assert.equal(field("income").textContent, "");
});

test("evolution compares adjacent signed expenses exactly and never bridges a month without movements", async () => {
  const expenses = ["9223372036854775807", "-9223372036854775808", "-9223372036854775808", "0", null, "0", "-1", "-2"];
  const {app, field} = evolutionPanel((start, end) => ({ok: true, json: async () => ({
    start, end, currency: "BRL", months: expenses.map((expense, index) => ({
      month: `2026-${String(index + 5).padStart(2, "0")}`, hasRecords: expense !== null,
      expensesMinor: expense, incomeMinor: expense === null ? null : "0"
    }))
  })}));
  field("start").value = "2026-05";
  field("end").value = "2026-12";
  field("end").listeners.input();
  await field("form").listeners.submit({preventDefault() {}});
  const comparisons = () => field("list").children.map((row) =>
    row.children.find((child) => child.className === "evolution-comparison")?.textContent);
  assert.deepEqual(comparisons(), [
    undefined,
    "R$ 184.467.440.737.095.516,15 a menos que no mês anterior.",
    "Mesmo gasto líquido do mês anterior.",
    "R$ 92.233.720.368.547.758,08 a mais que no mês anterior.",
    "Comparação indisponível por falta de movimentos em um dos meses.",
    "Comparação indisponível por falta de movimentos em um dos meses.",
    "R$ 0,01 a menos que no mês anterior.",
    "R$ 0,01 a menos que no mês anterior."
  ]);
  field("start").value = "2026-06";
  field("start").listeners.input();
  assert.deepEqual(comparisons(), []);
  app.logout();
  assert.deepEqual(comparisons(), []);
});

test("evolution refuses malformed or incomplete months and never shows an empty period as zero", async () => {
  const row = {month: "2026-12", hasRecords: false, expensesMinor: null, incomeMinor: null};
  let months = [row];
  const {field} = evolutionPanel((start, end) => ({ok: true, json: async () => ({start, end, currency: "BRL", months})}));
  const submit = () => field("form").listeners.submit({preventDefault() {}});
  field("start").value = field("end").value = row.month;
  await submit();
  assert.match(field("status").textContent, /1 mês sem registros/);
  assert.equal(field("totals").hidden, true);
  const valid = {...row, hasRecords: true, expensesMinor: "10", incomeMinor: "100"};
  for (const invalid of [[], [{...row, expensesMinor: "0"}], [{...valid, month: "2026-11"}],
    [{...valid, incomeMinor: "-1"}], [{...valid, expensesMinor: "9223372036854775808"}], [{...valid, expensesMinor: 10}]]) {
    months = [valid];
    await submit();
    assert.equal(field("totals").hidden, false);
    months = invalid;
    await submit();
    assert.equal(field("totals").hidden, true);
    assert.equal(field("income").textContent, "");
    assert.equal(field("list").children.length, 0);
    assert.match(field("status").textContent, /inválid|fora do intervalo/);
  }
});

test("evolution ignores an older shortcut response after a manual query", async () => {
  let finish;
  const {field} = evolutionPanel((start, end) => {
    const response = {ok: true, json: async () => ({start, end, currency: "BRL",
      months: (start === end ? [end] : ["2026-10", "2026-11", "2026-12"]).map((month) =>
        ({month, hasRecords: true, expensesMinor: "37", incomeMinor: "10"}))})};
    return start === end ? response : new Promise((resolve) => { finish = () => resolve(response); });
  });
  const old = field(3).listeners.click();
  await waitForTestCallback(() => finish);
  field("start").value = "2026-12";
  field("start").listeners.change();
  await field("form").listeners.submit({preventDefault() {}});
  finish();
  await old;
  assert.equal(field("list").children.length, 1);
  assert.equal(field("expenses").textContent, "R$ 0,37");
  field("end").listeners.input();
  assert.equal(field("totals").hidden, true);
  assert.equal(field("expenses").textContent, "");
});

test("evolution validates ranges and formats large signed cent strings exactly", () => {
  const controls = new Map();
  function element() { return {value: "", hidden: false, listeners: {}, children: [], textContent: "", addEventListener(type, handler) { this.listeners[type] = handler; }, replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); }, setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}}; }
  const document = {getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); }, createElement() { return element(); }};
  const app = vm.runInContext(source + "\n;({months: evolutionMonths, amount: (...args) => evolutionAmount(evolutionCents(...args))})", testContext({document, URLSearchParams, TextEncoder, fetch: () => new Promise(() => {})}));
  assert.deepEqual(Array.from(app.months("2026-12", "2027-01")), ["2026-12", "2027-01"]);
  assert.deepEqual(Array.from(app.months("0001-01", "0001-01")), ["0001-01"]);
  assert.deepEqual(Array.from(app.months("9998-12", "9998-12")), ["9998-12"]);
  assert.throws(() => app.months("2026-01", "2027-01")); assert.throws(() => app.months("0000-12", "0001-01"));
  assert.equal(app.amount("9007299999909927"), "R$ 90.072.999.999.099,27");
  assert.equal(app.amount("-9007299999909927"), "- R$ 90.072.999.999.099,27");
  assert.throws(() => app.amount("9223372036854775808")); assert.throws(() => app.amount("-1", true));
});

for (const mode of ["window", "logout", "pending"]) test(`late evolution response is discarded after ${mode}`, async () => {
  const controls = new Map(), storage = new Map(); let finish;
  function element() { return {value: "", hidden: false, listeners: {}, children: [], textContent: "", addEventListener(type, handler) { this.listeners[type] = handler; }, replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); }, setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}}; }
  const document = {getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); }, createElement() { return element(); }};
  const localStorage = {getItem: (k) => storage.get(k) || null, setItem: (k, v) => storage.set(k, v), removeItem: (k) => storage.delete(k)};
  const owner = "00000000-0000-4000-8000-000000000002", id = "00000000-0000-4000-8000-000000000001";
  const fetch = async (url, options = {}) => {
    if (url === "/api/csrf") return {ok: true, json: async () => ({headerName: "X-CSRF", token: "synthetic"})};
    if (url.startsWith("/api/evolution?")) return new Promise((resolve) => { finish = resolve; });
    if (url.endsWith("/refund") && options.method === "PUT") throw new Error("lost");
    return new Promise(() => {});
  };
  const app = vm.runInContext(source + `\n;ledgerOwnerToken = '${owner}'; ({load: loadEvolution, logout: showLogin, write: writeLedgerOperation})`, testContext({document, URLSearchParams, TextEncoder, localStorage, fetch, crypto: {randomUUID: () => id, subtle: webcrypto.subtle}}));
  document.getElementById("evolution-start").value = "2026-01"; document.getElementById("evolution-end").value = "2026-01";
  const pending = app.load(); await waitForTestCallback(() => finish);
  if (mode === "window") { document.getElementById("evolution-end").value = "2026-02"; document.getElementById("evolution-end").listeners.input(); }
  if (mode === "logout") app.logout();
  if (mode === "pending") await app.write("REFUND_CREATE", {action: "REFUND_CREATE", originalId: id, revision: 0, date: "2026-01-01", amountMinor: 60});
  finish({ok: true, json: async () => ({start: "2026-01", end: "2026-01", currency: "BRL", months: [{month: "2026-01", hasRecords: true, expensesMinor: "100", incomeMinor: "0"}]})});
  await pending; assert.equal(document.getElementById("evolution-list").children.length, 0);
});

test("evolution displays absent records separately from a recorded zero", async () => {
  const controls = new Map();
  function element() { return {value: "", hidden: false, listeners: {}, children: [], textContent: "", addEventListener(type, handler) { this.listeners[type] = handler; }, replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); }, setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}}; }
  const document = {getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); }, createElement() { return element(); }};
  const owner = "00000000-0000-4000-8000-000000000002";
  const fetch = async (url) => url.startsWith("/api/evolution?") ? {ok: true, json: async () => ({start: "2026-01", end: "2026-02", currency: "BRL", months: [{month: "2026-01", hasRecords: false, expensesMinor: null, incomeMinor: null}, {month: "2026-02", hasRecords: true, expensesMinor: "0", incomeMinor: "0"}]})} : new Promise(() => {});
  const app = vm.runInContext(source + `\n;ledgerOwnerToken = '${owner}'; ({load: loadEvolution})`, testContext({document, URLSearchParams, TextEncoder, fetch}));
  document.getElementById("evolution-start").value = "2026-01"; document.getElementById("evolution-end").value = "2026-02";
  await app.load(); const rows = document.getElementById("evolution-list").children;
  assert.match(evolutionText(rows[0]), /Sem movimentos ativos registrados/);
  assert.match(evolutionText(rows[1]), /Gasto líquido R\$ 0,00 Receita R\$ 0,00/);
  assert.equal(document.getElementById("evolution-expenses").textContent, "R$ 0,00");
  assert.equal(document.getElementById("evolution-income").textContent, "R$ 0,00");
});

test("other tab pending operation hides evolution immediately", async () => {
  const controls = new Map(), callbacks = {}, storage = new Map();
  function element() { return {value: "", hidden: false, listeners: {}, children: [], textContent: "", addEventListener(type, handler) { this.listeners[type] = handler; }, replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); }, setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}}; }
  const document = {getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); }, createElement() { return element(); }};
  const localStorage = {getItem: (k) => storage.get(k) || null, setItem: (k, v) => storage.set(k, v), removeItem: (k) => storage.delete(k)};
  const window = {addEventListener(type, cb) { (callbacks[type] ||= []).push(cb); }};
  const owner = "00000000-0000-4000-8000-000000000002", id = "00000000-0000-4000-8000-000000000001";
  const fetch = async (url) => url.startsWith("/api/evolution?") ? {ok: true, json: async () => ({start: "2026-01", end: "2026-01", currency: "BRL", months: [{month: "2026-01", hasRecords: true, expensesMinor: "100", incomeMinor: "0"}]})} : new Promise(() => {});
  const app = vm.runInContext(source + `\n;ledgerOwnerToken = '${owner}'; ({load: loadEvolution})`, testContext({document, window, localStorage, URLSearchParams, TextEncoder, fetch}));
  document.getElementById("evolution-start").value = "2026-01"; document.getElementById("evolution-end").value = "2026-01"; await app.load();
  assert.equal(document.getElementById("evolution-list").children.length, 1);
  const key = `gastos-ledger-operation:${owner}`, pending = `REFUND_CREATE:${id}:${"a".repeat(96)}`; storage.set(key, pending);
  for (const cb of callbacks.storage || []) cb({key, oldValue: null, newValue: pending});
  assert.equal(document.getElementById("evolution-list").children.length, 0); await app.load();
  assert.equal(document.getElementById("evolution-totals").hidden, true);
  assert.equal(document.getElementById("evolution-expenses").textContent, "");
  assert.match(document.getElementById("evolution-status").textContent, /indisponível/);
});

for (const failed of [false, true]) test(`superseded ledger refresh ends evolution loading state after ${failed ? "failure" : "response"}`, async () => {
  const controls = new Map(); let finish;
  function element() { return {value: "", hidden: false, listeners: {}, children: [], textContent: "", addEventListener(type, handler) { this.listeners[type] = handler; }, replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); }, setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}}; }
  const document = {getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); }, createElement() { return element(); }};
  const owner = "00000000-0000-4000-8000-000000000002";
  const fetch = async (url) => url.startsWith("/api/evolution?") ? new Promise((resolve, reject) => { finish = failed ? () => reject(new Error("offline")) : resolve; }) : new Promise(() => {});
  const app = vm.runInContext(source + `\n;ledgerOwnerToken = '${owner}'; ({load: loadEvolution, bump: () => requestVersion++})`, testContext({document, URLSearchParams, TextEncoder, fetch}));
  document.getElementById("evolution-start").value = "2026-01"; document.getElementById("evolution-end").value = "2026-01";
  const pending = app.load(); await waitForTestCallback(() => finish);
  app.bump(); finish({ok: true, json: async () => ({})}); await pending;
  assert.match(document.getElementById("evolution-status").textContent, /não confirmada/); assert.equal(document.getElementById("evolution-list").children.length, 0);
});

test("evolution is submitted as a form and refund help and cancellation are discoverable", () => {
  const html = fs.readFileSync(path.join(__dirname, "../../main/resources/static/index.html"), "utf8");
  assert.match(html, /<form[^>]*id="evolution-form"/);
  assert.match(html, /id="refund-amount"[^>]*aria-describedby="refund-amount-help"/);
  assert.match(html, /href="#add-heading"/);
  assert.match(html, /class="refund-controls"/);
});

test("submitting the evolution form prevents navigation and validates the period", async () => {
  let prevented = false;
  document.getElementById("evolution-start").value = "2026-12";
  document.getElementById("evolution-end").value = "2026-01";
  await document.getElementById("evolution-form").listeners.submit({preventDefault() { prevented = true; }});
  assert.equal(prevented, true);
  assert.match(document.getElementById("evolution-status").textContent, /período em ordem/);
});


async function goalDraftPanel(revision = "0", cancelConfirmed = true) {
  const original = {id:"10000000-0000-4000-8000-000000000001", name:"Original", targetMinor:"100", deadline:null,
    progressMinor:null, progressDate:null, archived:false, revision, currency:"BRL"};
  const pending = [], writes = [], reads = [], receipts = new Map();
  let current = original, receipt = null, lists = 0, noWrite = false;
  const goalStorageListeners = [];
  const {document, app, storage} = ledgerSessionApp(async (url, options) => {
    if (url === "/api/goals") {
      lists++;
      return {ok:true, json:async () => [current]};
    }
    if (url.includes("/goal-commitment?")) {
      const digest = createHmac("sha256", "synthetic-test-key").update(options.body).digest("hex");
      return {ok:true, json:async () => ({commitment:"0".repeat(32) + digest})};
    }
    if (url.endsWith("/goal") && options.method === "PUT") {
      writes.push(JSON.parse(options.body));
      if (noWrite) return {ok:false, status:503};
      return new Promise((resolve, reject) => pending.push({resolve, reject}));
    }
    if (url.endsWith("/cancel")) return {ok:cancelConfirmed, status:cancelConfirmed ? 204 : 409};
    if (url.startsWith("/api/ledger-operations/")) {
      const id = url.split("/").at(-1);
      reads.push(id);
      const result = receipts.get(id) || receipt;
      if (result?.missing) return {ok:false, status:404};
      if (result) return {ok:true, json:async () => result};
    }
    return {ok:false, status:503};
  }, new Map(), {
    window:{addEventListener(type, listener) { if (type === "storage") goalStorageListeners.push(listener); }},
    crypto:{randomUUID:() => webcrypto.randomUUID()}
  });
  const get = name => document.getElementById("goal-" + name);
  get("form").reset = () => {
    for (const f of ["name","target","deadline","progress","progress-date"]) get(f).value = "";
  };
  const type = (field, value) => {
    get(field).value = value;
    get(field).listeners.input();
  };
  const edit = () => get("list").children[0].children[1].listeners.click();
  const submit = () => get("form").listeners.submit({preventDefault() {}});
  const begin = async () => {
    const done = submit();
    await waitForTestCallback(() => pending.length === 1);
    const {resolve, reject} = pending.shift();
    return {done, confirm: () => resolve({ok:true, status:204}),
      refuse: () => resolve({ok:false, status:409}), lose: () => reject(new Error("synthetic lost reply"))};
  };
  const refresh = async () => {
    const before = lists;
    await app.month();
    await waitForTestCallback(() => lists > before && get("list").children.length === 1);
  };
  await refresh();
  return {get, type, edit, submit, begin, writes, storage, refresh, reads, logout:app.logout,
    reload:app.month, cancel:document.getElementById("ledger-cancel-pending"),
    async expectNoWrite() {
      const before = writes.length;
      noWrite = true;
      try { await submit(); } finally { noWrite = false; }
      assert.equal(writes.length, before);
    },
    otherTab(newValue) {
      const key = "gastos-ledger-operation:" + testOwnerToken;
      const oldValue = storage.get(key) || null;
      if (newValue) storage.set(key, newValue);
      else storage.delete(key);
      for (const listener of goalStorageListeners) listener({key, oldValue, newValue});
    },
    receiptFor: (id, value) => receipts.set(id, value),
    server: (name, next) => { current = {...original, name, revision:next}; },
    receipt: value => { receipt = value; }};
}

for (const revision of ["0", "9007199254740993"]) {
  test("a continued goal edit uses only its confirmed revision " + revision, async () => {
    const panel = await goalDraftPanel(revision);
    panel.edit();
    panel.type("name", "Segunda");
    const first = await panel.begin();
    panel.type("name", "Terceira");
    panel.type("target", "");
    const next = String(BigInt(revision) + 1n);
    panel.server("Segunda", next);
    first.confirm();
    await first.done;
    assert.equal(panel.get("name").value, "Terceira");
    assert.equal(panel.get("target").value, "");
    panel.type("target", "1,00");
    const second = await panel.begin();
    assert.equal(panel.writes[1].revision, next);
    assert.equal(panel.writes[1].name, "Terceira");
    second.confirm();
    await second.done;
    assert.equal(panel.get("name").value, "");
  });
}

for (const field of ["deadline", "progress-date"]) {
  test("goal confirmation keeps a partially typed " + field, async () => {
    const panel = await goalDraftPanel();
    panel.edit();
    panel.type("name", "Segunda");
    const first = await panel.begin();
    panel.get(field).validity = {badInput:true};
    panel.type(field, "");
    panel.server("Segunda", "1");
    first.confirm();
    await first.done;
    assert.equal(panel.get("name").value, "Segunda");
    assert.equal(panel.get("submit").textContent, "Salvar meta");
    panel.get(field).validity = {badInput:false};
    panel.type(field, "2026-12-05");
    if (field === "progress-date") panel.type("progress", "0,50");
    const next = await panel.begin();
    assert.equal(panel.writes[1].revision, "1");
    assert.equal(panel.writes[1][field === "deadline" ? "deadline" : "progressDate"], "2026-12-05");
    next.confirm();
    await next.done;
  });
}

for (const viaReceipt of [false, true]) {
  for (const [field, value] of [["name", "Segunda "], ["target", "1,0"]]) {
    test("goal edit keeps raw " + field + (viaReceipt ? " on receipt" : " on direct confirmation"), async () => {
      const panel = await goalDraftPanel();
      panel.edit();
      panel.type("name", "Segunda");
      const first = await panel.begin();
      panel.type(field, value);
      panel.server("Segunda", "1");
      if (viaReceipt) {
        first.lose();
        await first.done;
        panel.receipt({status:"APPLIED", action:"GOAL_UPDATE"});
        await panel.refresh();
      } else {
        first.confirm();
        await first.done;
      }
      assert.equal(panel.get(field).value, value);
      assert.equal(panel.get("submit").textContent, "Salvar meta");
      panel.type(field, value + (field === "name" ? "parte" : "5"));
      const next = await panel.begin();
      assert.equal(panel.writes[1].revision, "1");
      assert.equal(panel.writes[1].targetMinor, field === "name" ? "100" : "105");
      next.confirm();
      await next.done;
    });
  }
}

test("formatting alone does not authorize a duplicate goal creation", async () => {
  const panel = await goalDraftPanel();
  panel.type("name", "Primeira");
  panel.type("target", "1,00");
  const first = await panel.begin();
  panel.type("name", "Primeira ");
  panel.type("target", "1,0");
  first.confirm();
  await first.done;
  assert.equal(panel.get("target").value, "1,0");
  await panel.submit();
  assert.equal(panel.writes.length, 1);
  assert.match(panel.get("status").textContent, /Altere/);
});

for (const viaReceipt of [false, true]) {
  test("a late change event cannot repeat the same goal after " + (viaReceipt ? "a receipt" : "a response"), async () => {
    const panel = await goalDraftPanel();
    panel.type("name", "Primeira");
    panel.type("target", "1,00");
    const first = await panel.begin();
    panel.type("target", "1,0");
    if (viaReceipt) {
      first.lose();
      await first.done;
      panel.receipt({status:"APPLIED", action:"GOAL_CREATE"});
      await panel.refresh();
    } else {
      first.confirm();
      await first.done;
    }
    panel.get("target").listeners.change();
    await panel.expectNoWrite();
    panel.type("name", "Primeira ");
    await panel.expectNoWrite();
    panel.type("target", "1,05");
    const next = await panel.begin();
    assert.equal(panel.writes[1].targetMinor, "105");
    next.confirm();
    await next.done;
  });
}

for (const editing of [false, true]) {
  for (const otherCleared of [false, true]) {
    test("a lost goal " + (editing ? "edit" : "creation") + " keeps its receipt after another tab "
      + (otherCleared ? "finishes" : "starts") + " a second operation", async () => {
      const panel = await goalDraftPanel("7");
      if (editing) panel.edit();
      panel.type("name", "Segunda");
      panel.type("target", "1,00");
      const first = await panel.begin();
      if (editing) panel.type("name", "Terceira");
      first.lose();
      await first.done;
      const firstId = [...panel.storage.values()][0].split(":")[1];
      const otherId = "00000000-0000-4000-8000-000000000051";
      panel.receiptFor(firstId, {status:"APPLIED", action:editing ? "GOAL_UPDATE" : "GOAL_CREATE"});
      panel.receiptFor(otherId, {status:"APPLIED", action:"GOAL_UPDATE"});
      panel.otherTab(null);
      panel.otherTab("GOAL_UPDATE:" + otherId + ":" + "a".repeat(96));
      if (otherCleared) panel.otherTab(null);
      panel.server("Outra aba", "9");
      await panel.refresh();
      assert.deepEqual(panel.reads.sort(), [firstId, otherId].sort());
      assert.equal(panel.storage.size, 0);
      if (editing) {
        const second = await panel.begin();
        assert.equal(panel.writes[1].revision, "8");
        assert.equal(panel.writes[1].name, "Terceira");
        second.confirm();
        await second.done;
      } else {
        await panel.expectNoWrite();
      }
    });
  }
}

test("a lost goal cannot be overwritten before the storage event arrives", async () => {
  const panel = await goalDraftPanel();
  panel.type("name", "Primeira");
  panel.type("target", "1,00");
  const first = await panel.begin();
  first.lose();
  await first.done;
  panel.storage.clear();
  await panel.expectNoWrite();
  panel.receipt({status:"APPLIED", action:"GOAL_CREATE"});
  await panel.refresh();
  await panel.expectNoWrite();
});

for (const status of ["CANCELED", "APPLIED"]) {
  test("a missing local goal receipt waits for recovery before " + status, async () => {
    const panel = await goalDraftPanel("7");
    panel.edit();
    panel.type("name", "Segunda");
    const first = await panel.begin();
    panel.type("name", "Terceira");
    first.lose();
    await first.done;
    const firstId = [...panel.storage.values()][0].split(":")[1];
    panel.storage.clear();
    panel.receiptFor(firstId, {missing:true});
    await panel.reload();
    assert.deepEqual(panel.reads, [firstId]);
    assert.equal(panel.cancel.hidden, true);
    assert.equal(panel.get("name").value, "Terceira");
    await panel.expectNoWrite();
    panel.receiptFor(firstId, {status, action:"GOAL_UPDATE"});
    await panel.refresh();
    const next = await panel.begin();
    assert.equal(panel.writes[1].revision, status === "APPLIED" ? "8" : "7");
    next.confirm();
    await next.done;
  });
}

test("a retried goal update confirms the reopened edit after a missing receipt", async () => {
  const panel = await goalDraftPanel("7");
  panel.edit();
  panel.type("name", "Segunda");
  const first = await panel.begin();
  const pending = [...panel.storage.values()][0];
  first.lose();
  await first.done;
  panel.receipt({missing:true});
  panel.server("Original", "7");
  await panel.refresh();
  panel.get("cancel-edit").listeners.click();
  panel.edit();
  panel.type("name", "Segunda");
  const retry = await panel.begin();
  assert.equal([...panel.storage.values()][0], pending);
  panel.type("name", "Terceira");
  panel.server("Segunda", "8");
  retry.confirm();
  await retry.done;
  assert.equal(panel.get("name").value, "Terceira");
  const next = await panel.begin();
  assert.deepEqual(panel.writes.map(item => item.revision), ["7", "7", "8"]);
  assert.equal(panel.writes[2].name, "Terceira");
  next.confirm();
  await next.done;
});

test("a goal draft does not silently adopt a later revision saved in another tab", async () => {
  const panel = await goalDraftPanel();
  panel.edit();
  panel.type("name", "Segunda");
  const first = await panel.begin();
  panel.type("name", "Terceira");
  panel.server("Outra aba", "2");
  first.confirm();
  await first.done;
  const second = await panel.begin();
  assert.equal(panel.writes[1].revision, "1");
  second.refuse();
  await second.done;
  assert.equal(panel.get("name").value, "Terceira");
  assert.equal(panel.storage.size, 0);
  assert.doesNotMatch(panel.get("status").textContent, /cancele a operação pendente/);
  assert.match(panel.get("status").textContent, /rejeitad|alterada|conflito/i);
  await waitForTestCallback(() => panel.get("list").children.length === 1);
  assert.match(panel.get("status").textContent, /rejeitad|alterada|conflito/i);
});

test("a goal receipt resumes a continued edit without storing form contents", async () => {
  const panel = await goalDraftPanel();
  panel.edit();
  panel.type("name", "Segunda");
  const first = await panel.begin();
  panel.type("name", "Terceira");
  first.lose();
  await first.done;
  assert.equal(panel.storage.size, 1);
  assert.doesNotMatch([...panel.storage.values()].join(""), /Segunda|Terceira/);
  panel.server("Segunda", "1");
  panel.receipt({status:"APPLIED", action:"GOAL_UPDATE"});
  await panel.refresh();
  assert.equal(panel.storage.size, 0);
  const second = await panel.begin();
  assert.equal(panel.writes[1].revision, "1");
  assert.equal(panel.writes[1].name, "Terceira");
  second.confirm();
  await second.done;
});

test("a canceled receipt keeps the original revision and the new draft", async () => {
  const panel = await goalDraftPanel();
  panel.edit();
  panel.type("name", "Segunda");
  const first = await panel.begin();
  panel.type("name", "Terceira");
  first.lose();
  await first.done;
  panel.receipt({status:"CANCELED"});
  await panel.refresh();
  const second = await panel.begin();
  assert.equal(panel.writes[1].revision, "0");
  assert.equal(panel.writes[1].name, "Terceira");
  second.confirm();
  await second.done;
});

test("clearing a goal form while saving leaves its replacement in creation mode", async () => {
  const panel = await goalDraftPanel();
  panel.edit();
  panel.type("name", "Segunda");
  const first = await panel.begin();
  panel.get("cancel-edit").listeners.click();
  panel.type("name", "Nova");
  panel.type("target", "2,00");
  first.confirm();
  await first.done;
  assert.equal(panel.get("name").value, "Nova");
  const second = await panel.begin();
  assert.equal(panel.writes[1].action, "GOAL_CREATE");
  second.confirm();
  await second.done;
});

test("a new goal typed during creation can be sent without an extra edit", async () => {
  const panel = await goalDraftPanel();
  panel.type("name", "Primeira");
  panel.type("target", "1,00");
  const first = await panel.begin();
  panel.type("name", "Segunda");
  first.confirm();
  await first.done;
  assert.equal(panel.get("name").value, "Segunda");
  assert.doesNotMatch(panel.get("status").textContent, /Altere/);
  const second = await panel.begin();
  assert.equal(panel.writes[1].name, "Segunda");
  second.confirm();
  await second.done;
  await panel.submit();
  assert.equal(panel.writes.length, 2);
  assert.match(panel.get("status").textContent, /Altere/);
});

test("a recovered creation preserves the following goal but blocks an unchanged duplicate", async () => {
  for (const changed of [true, false]) {
    const panel = await goalDraftPanel();
    panel.type("name", "Primeira");
    panel.type("target", "1,00");
    const first = await panel.begin();
    if (changed) panel.type("name", "Segunda");
    first.lose();
    await first.done;
    assert.equal(panel.storage.size, 1);
    panel.receipt({status:"APPLIED", action:"GOAL_CREATE"});
    await panel.refresh();
    assert.equal(panel.storage.size, 0);
    if (changed) {
      const second = await panel.begin();
      assert.equal(panel.writes[1].name, "Segunda");
      second.confirm();
      await second.done;
    } else {
      await panel.submit();
      assert.equal(panel.writes.length, 1);
      assert.match(panel.get("status").textContent, /Altere/);
    }
  }
});

test("a conflict without a confirmed cancellation stays pending", async () => {
  const panel = await goalDraftPanel("0", false);
  panel.edit();
  panel.type("name", "Segunda");
  const first = await panel.begin();
  panel.type("name", "Terceira");
  first.refuse();
  await first.done;
  assert.equal(panel.storage.size, 1);
  assert.equal(panel.get("name").value, "Terceira");
  assert.match(panel.get("status").textContent, /pendente/);
  assert.doesNotMatch(panel.get("status").textContent, /rejeitada/i);
});

test("a goal response after logout cannot restore the draft or its revision", async () => {
  const panel = await goalDraftPanel();
  panel.edit();
  panel.type("name", "Segunda");
  const first = await panel.begin();
  panel.type("name", "Terceira");
  panel.logout();
  first.confirm();
  await first.done;
  assert.equal(panel.get("name").value, "");
  assert.equal(panel.get("submit").textContent, "Adicionar meta");
  assert.equal(panel.get("list").children.length, 0);
});

test("goal cents preserve exact values above Number and distinguish zero", () => {
  const parse = vm.runInContext("goalCents", context);
  assert.equal(parse("90071992547409,93", false), "9007199254740993");
  assert.equal(parse("0", true), "0");
  assert.throws(() => parse("0", false));
  assert.throws(() => parse("92233720368547758,08", false));
  assert.throws(() => parse("1,001", true));
});

test("late goal response after logout cannot show the previous owner's goals", async () => {
  const controls = new Map(); let finish;
  function element() { return {value:"", hidden:false, textContent:"", children:[], listeners:{}, addEventListener(t,h){this.listeners[t]=h;}, replaceChildren(...c){this.children=c;}, append(...c){this.children.push(...c);}, setAttribute(){}, focus(){}, reset(){}, querySelector(){return {disabled:false};}}; }
  const document = {getElementById(id){if(!controls.has(id))controls.set(id,element());return controls.get(id);}, createElement(){return element();}};
  const fetch = url => url === "/api/goals" ? new Promise(resolve => {finish=resolve;}) : new Promise(() => {});
  const isolated = testContext({document, fetch, console, URLSearchParams});
  const app = vm.runInContext(source + "\n;ledgerOwnerToken='00000000-0000-4000-8000-000000000099'; ({load:loadGoals, logout:showLogin})", isolated);
  const pending = app.load(); app.logout(); finish({ok:true,json:async()=>[{id:"a",name:"synthetic",currency:"BRL",targetMinor:"1",progressMinor:null,revision:"0"}]}); await pending;
  assert.equal(document.getElementById("goal-list").children.length, 0);
});

test("goal editing preserves unsaved fields when another edit or archive is requested", async () => {
  const controls = new Map();
  function element() { return {value:"", hidden:false, textContent:"", children:[], listeners:{}, addEventListener(t,h){this.listeners[t]=h;}, replaceChildren(...c){this.children=c;}, append(...c){this.children.push(...c);}, setAttribute(){}, focus(){}, reset(){}, querySelector(){return {disabled:false};}}; }
  const document = {getElementById(id){if(!controls.has(id))controls.set(id,element());return controls.get(id);}, createElement(){return element();}};
  const item = id => ({id,name:id,currency:"BRL",targetMinor:"100",deadline:null,progressMinor:null,progressDate:null,archived:false,revision:"0"});
  const fetch = async url => url === "/api/goals" ? {ok:true,json:async()=>[item("a"),item("b")]} : new Promise(() => {});
  const isolated = testContext({document, fetch, console, URLSearchParams});
  const app = vm.runInContext(source + "\n;ledgerOwnerToken='00000000-0000-4000-8000-000000000099'; ({load:loadGoals, confirmed:()=>{goalCreateReady=false;}, ready:()=>goalCreateReady})", isolated);
  await app.load(); const rows=document.getElementById("goal-list").children;
  for (const id of ["goal-name", "goal-target", "goal-deadline", "goal-progress", "goal-progress-date"]) {
    for (const event of ["input", "change"]) {
      app.confirmed(); const field=document.getElementById(id); field.value="rascunho"; field.listeners[event]();
      assert.equal(app.ready(),true,`${id} ${event} marca alteração`);
      rows[0].children[1].listeners.click(); assert.equal(field.value,"rascunho",`${id} preservado`); field.value="";
    }
  }
  document.getElementById("goal-name").value="novo rascunho"; rows[0].children[1].listeners.click();
  assert.equal(document.getElementById("goal-name").value,"novo rascunho");
  document.getElementById("goal-name").value="";
  rows[0].children[1].listeners.click(); document.getElementById("goal-name").value="texto não salvo";
  rows[1].children[1].listeners.click(); rows[1].children[2].listeners.click();
  assert.equal(document.getElementById("goal-name").value,"texto não salvo");
  assert.match(document.getElementById("goal-status").textContent,/edição em andamento/);
});

test("pending goal edit exposes only explicitly unconfirmed candidates for retry", async () => {
  const controls = new Map(), storage = new Map(), owner="00000000-0000-4000-8000-000000000099";
  function element() { return {value:"", hidden:false, textContent:"", children:[], listeners:{}, addEventListener(t,h){this.listeners[t]=h;}, replaceChildren(...c){this.children=c;}, append(...c){this.children.push(...c);}, setAttribute(){}, focus(){}, reset(){}, querySelector(){return {disabled:false};}}; }
  const document = {getElementById(id){if(!controls.has(id))controls.set(id,element());return controls.get(id);}, createElement(){return element();}};
  const localStorage={getItem:k=>storage.get(k)||null,setItem:(k,v)=>storage.set(k,v),removeItem:k=>storage.delete(k)};
  storage.set(`gastos-ledger-operation:${owner}`,`GOAL_UPDATE:00000000-0000-4000-8000-000000000001:${"a".repeat(96)}`);
  const fetch=async url=>url === "/api/goals" ? ({ok:true,json:async()=>[{id:"a",name:"sintetica",currency:"BRL",targetMinor:"100",deadline:null,progressMinor:null,progressDate:null,archived:false,revision:"0"}]}) : new Promise(()=>{});
  const isolated=testContext({document,localStorage,fetch,console,URLSearchParams});
  const app=vm.runInContext(source+`\n;ledgerOwnerToken='${owner}'; ({load:loadGoals})`,isolated);
  await app.load(true);
  assert.equal(document.getElementById("goal-list").children.length,1, document.getElementById("goal-status").textContent);
  assert.match(document.getElementById("goal-status").textContent,/não confirmados/);
});

test("lost goal create retains authenticated commitment and refuses a changed amount", async () => {
  const controls=new Map(), storage=new Map(); let writes=0;
  function element(){return {value:"",hidden:false,textContent:"",children:[],listeners:{},addEventListener(t,h){this.listeners[t]=h;},replaceChildren(...c){this.children=c;},append(...c){this.children.push(...c);},setAttribute(){},focus(){},reset(){},querySelector(){return {disabled:false};}};}
  const document={getElementById(id){if(!controls.has(id))controls.set(id,element());return controls.get(id);},createElement(){return element();}};
  const localStorage={getItem:k=>storage.get(k)||null,setItem:(k,v)=>storage.set(k,v),removeItem:k=>storage.delete(k)};
  const fetch=async(url,options={})=>{if(url==="/api/csrf")return {ok:true,json:async()=>({headerName:"X-CSRF",token:"synthetic"})}; if(options.method==="PUT"){writes++;throw new Error("lost");} return new Promise(()=>{});};
  const owner="00000000-0000-4000-8000-000000000099";
  const isolated=testContext({document,localStorage,fetch,console,URLSearchParams});
  const app=vm.runInContext(source+`\n;ledgerOwnerToken='${owner}'; ({write:writeLedgerOperation})`,isolated);
  const body={action:"GOAL_CREATE",name:"synthetic",targetMinor:"100",deadline:null,progressMinor:null,progressDate:null,archived:false};
  await app.write("GOAL_CREATE",body);
  assert.match([...storage.values()][0],/^GOAL_CREATE:[0-9a-f-]{36}:[0-9a-f]{96}$/);
  await assert.rejects(app.write("GOAL_CREATE",{...body,targetMinor:"200"}),/mesmos dados/);
  assert.equal(writes,1);
});

test("goal history renders exact values and UTC, then changes pages", async () => {
  const controls=new Map(), requests=[];
  function el(){return {value:"",hidden:false,textContent:"",children:[],listeners:{},addEventListener(t,h){this.listeners[t]=h;},replaceChildren(...c){this.children=c;},append(...c){this.children.push(...c);},setAttribute(){},focus(){},reset(){},querySelector(){return {disabled:false};}};}
  const document={getElementById(id){if(!controls.has(id))controls.set(id,el());return controls.get(id);},createElement(){return el();}};
  const row={revision:"2",name:"synthetic",targetMinor:"9007199254740993",deadline:null,progressMinor:"0",progressDate:"2026-12-05",archived:true,recordedAt:"2026-12-05T12:00:00Z",currency:"BRL"};
  const fetch=async url=>{if(typeof url==="string" && url.includes("/history")){requests.push(url);return {ok:true,json:async()=>({items:[row],nextBefore:requests.length===1?"2":null})};}return new Promise(()=>{});};
  const isolated=testContext({document,fetch,console,URLSearchParams});
  const app=vm.runInContext(source+"\n;ledgerOwnerToken='00000000-0000-4000-8000-000000000099'; goalHistoryId='synthetic-id'; ({load:loadGoalHistory})",isolated);
  await app.load(); assert.match(document.getElementById("goal-history-list").children[0].textContent,/90\.071\.992\.547\.409,93/); assert.match(document.getElementById("goal-history-list").children[0].textContent,/UTC.*progresso manual R\$ 0,00.*arquivada/);
  await document.getElementById("goal-history-next").listeners.click();
  assert.match(requests[1],/before=2/);
});

function goalHistoryFocusPanel() {
  const controls = new Map(), goalRequests = [], historyRequests = [], focusChanges = [];
  function element() {
    return {
      value: "", hidden: false, textContent: "", children: [], listeners: {}, attributes: {},
      addEventListener(type, handler) { this.listeners[type] = handler; },
      replaceChildren(...children) { this.children = children; }, append(...children) { this.children.push(...children); },
      contains(child) { return this === child || this.children.some(node => node.contains(child)); },
      get isConnected() { return [...controls.values()].some(node => node.contains(this)); },
      focus() { document.activeElement = this; focusChanges.push(this); },
      setAttribute(key, value) { this.attributes[key] = value; }, getAttribute(key) { return this.attributes[key] ?? null; },
      hasAttribute(key) { return Object.hasOwn(this.attributes, key); }, reset() {}, querySelector() { return {disabled: false}; }
    };
  }
  const document = {getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); }, createElement: element};
  const field = id => document.getElementById(id);
  field("goal-history").hidden = true;
  field("goal-history").append(...["heading", "prev", "next", "close"].map(id => field("goal-history-" + id)));
  const fetch = url => url === "/api/goals" ? new Promise(resolve => goalRequests.push(resolve))
    : url.includes("/history") ? new Promise(resolve => historyRequests.push(resolve)) : new Promise(() => {});
  const app = vm.runInContext(source + `\n;ledgerOwnerToken='${testOwnerToken}'; ({load:loadGoals, logout:showLogin})`, testContext({document, fetch, console, URLSearchParams}));
  const goals = ["one", "two"].map(id => ({id, name:id, currency:"BRL", targetMinor:"100", revision:"1", deadline:null, progressMinor:null, progressDate:null, archived:false}));
  const resolveGoals = () => goalRequests.shift()({ok:true, json:async () => goals});
  const resolveHistory = (nextBefore = null) => historyRequests.shift()({ok:true, json:async () => ({items:[], nextBefore})});
  const trigger = index => field("goal-list").children[index].children[3];
  return {app, document, field, trigger, resolveGoals, resolveHistory, focusChanges};
}

test("goal history moves focus when opened and returns to the matching trigger when closed", async () => {
  const {app, document, field, trigger, resolveGoals, resolveHistory} = goalHistoryFocusPanel();
  const loaded = app.load(); resolveGoals(); await loaded;
  const selected = trigger(1); selected.focus();
  const history = selected.listeners.click();
  assert.equal(document.activeElement, field("goal-history-heading"));
  field("goal-name").focus();
  resolveHistory("1"); await history;
  assert.equal(document.activeElement, field("goal-name"));
  field("goal-history-next").focus();
  field("goal-history-next").listeners.click();
  assert.equal(document.activeElement, field("goal-history-heading"));
  field("goal-history-close").focus(); field("goal-history-close").listeners.click();
  assert.equal(document.activeElement, selected);
  assert.equal(field("goal-history").hidden, true);
  resolveHistory(); await new Promise(resolve => setImmediate(resolve));
  assert.equal(document.activeElement, selected);
  assert.equal(field("goal-history").hidden, true);
});

test("refreshing goals and logging out invalidate in-flight history without stealing unrelated focus", async () => {
  const {app, document, field, trigger, resolveGoals, resolveHistory, focusChanges} = goalHistoryFocusPanel();
  const loaded = app.load(); resolveGoals(); await loaded;
  const refresh = app.load();
  const oldTrigger = trigger(0);
  const oldPage = oldTrigger.listeners.click();
  resolveGoals(); await refresh;
  assert.equal(oldTrigger.isConnected, false);
  assert.equal(document.activeElement, field("goal-heading"));
  assert.equal(field("goal-history").hidden, true);
  const secondPage = trigger(1).listeners.click();
  resolveHistory(); await oldPage;
  assert.equal(document.activeElement, field("goal-history-heading"));
  field("month").focus();
  const again = app.load(); resolveGoals(); await again;
  resolveHistory(); await secondPage;
  assert.equal(document.activeElement, field("month"));
  const thirdRefresh = app.load();
  const openedDuringRefresh = trigger(1);
  const thirdPage = openedDuringRefresh.listeners.click();
  field("goal-history-close").listeners.click();
  assert.equal(document.activeElement, openedDuringRefresh);
  resolveGoals(); await thirdRefresh;
  assert.equal(openedDuringRefresh.isConnected, false);
  assert.equal(document.activeElement, trigger(1));
  resolveHistory(); await thirdPage;
  assert.equal(document.activeElement, trigger(1));
  const lastPage = trigger(0).listeners.click();
  const changes = focusChanges.length;
  app.logout(); resolveHistory(); await lastPage;
  assert.equal(focusChanges.length, changes);
  assert.equal(field("goal-history").hidden, true);
});

test("pending operation and logout discard late goal history", async () => {
  for (const reason of ["pending","logout","switch"]) {
    const controls=new Map(); let finish;
    function el(){return {value:"",hidden:false,textContent:"",children:[],listeners:{},addEventListener(t,h){this.listeners[t]=h;},replaceChildren(...c){this.children=c;},append(...c){this.children.push(...c);},setAttribute(){},focus(){},reset(){},querySelector(){return {disabled:false};}};}
    const document={getElementById(id){if(!controls.has(id))controls.set(id,el());return controls.get(id);},createElement(){return el();}};
    const fetch=url=>typeof url==="string"&&url.includes("/history") ? new Promise(resolve=>{finish=resolve;}) : new Promise(()=>{});
    const isolated=testContext({document,fetch,console,URLSearchParams});
    const app=vm.runInContext(source+"\n;ledgerOwnerToken='00000000-0000-4000-8000-000000000099'; goalHistoryId='one'; ({load:loadGoalHistory, hide:hideLedgerUntilResolved, logout:showLogin, change:()=>{goalHistoryId='two';clearGoalHistory();}})",isolated);
    const pending=app.load(); if(reason==="pending")app.hide(); else if(reason==="logout")app.logout(); else app.change();
    finish({ok:true,json:async()=>({items:[{revision:"0",name:"synthetic",targetMinor:"1",deadline:null,progressMinor:null,progressDate:null,archived:false,recordedAt:"2026-12-05T12:00:00Z",currency:"BRL"}],nextBefore:null})}); await pending;
    assert.equal(document.getElementById("goal-history").hidden,true,reason); assert.equal(document.getElementById("goal-history-list").children.length,0,reason);
  }
});

test("goal history stays hidden while a separate invoice operation is unresolved", async () => {
  const controls=new Map(), storage=new Map(), token="00000000-0000-4000-8000-000000000099"; let calls=0;
  function el(){return {value:"",hidden:false,textContent:"",children:[],listeners:{},addEventListener(t,h){this.listeners[t]=h;},replaceChildren(...c){this.children=c;},append(...c){this.children.push(...c);},setAttribute(){},focus(){},reset(){},querySelector(){return {disabled:false};}};}
  const document={getElementById(id){if(!controls.has(id))controls.set(id,el());return controls.get(id);},createElement(){return el();}};
  const localStorage={getItem:k=>storage.get(k)||null,setItem:(k,v)=>storage.set(k,v),removeItem:k=>storage.delete(k)};
  const fetch=()=>{calls++;return new Promise(()=>{});};
  const isolated=testContext({document,localStorage,fetch,console,URLSearchParams});
  const app=vm.runInContext(source+`\n;ledgerOwnerToken='${token}';invoiceOwnerToken=null;installmentOwnerToken=null;goalHistoryId='goal';({load:loadGoalHistory})`,isolated);
  const before=calls;
  for (const prefix of ["gastos-finance-operation", "gastos-installment-pending", "gastos-installment-link"]) {
    storage.set(`${prefix}:${token}`,"pending"); await app.load(); assert.equal(calls,before,prefix); assert.equal(document.getElementById("goal-history").hidden,true,prefix); storage.delete(`${prefix}:${token}`);
  }
});

test("goal history blocks category mutations and an uncertain recurrence in this session", async () => {
  const controls=new Map(); let calls=0;
  function el(){return {value:"",hidden:false,textContent:"",children:[],listeners:{},addEventListener(t,h){this.listeners[t]=h;},replaceChildren(...c){this.children=c;},append(...c){this.children.push(...c);},setAttribute(){},focus(){},reset(){},querySelector(){return {disabled:false};}};}
  const document={getElementById(id){if(!controls.has(id))controls.set(id,el());return controls.get(id);},createElement(){return el();}};
  const fetch=()=>{calls++;return new Promise(()=>{});};
  const isolated=testContext({document,fetch,console,URLSearchParams});
  const app=vm.runInContext(source+"\n;ledgerOwnerToken='00000000-0000-4000-8000-000000000099';goalHistoryId='goal';({load:loadGoalHistory, category:()=>pendingParents.add('synthetic'), recurrence:()=>{pendingParents.clear();recurrenceOutcomeUnknown=true;}})",isolated);
  const before=calls; app.category(); await app.load(); assert.equal(calls,before); assert.equal(document.getElementById("goal-history").hidden,true);
  app.recurrence(); await app.load(); assert.equal(calls,before); assert.equal(document.getElementById("goal-history").hidden,true);
});

test("starting a category mutation invalidates an earlier goal history response", async () => {
  const controls=new Map(); let finish;
  function el(){return {value:"",hidden:false,textContent:"",children:[],listeners:{},addEventListener(t,h){this.listeners[t]=h;},replaceChildren(...c){this.children=c;},append(...c){this.children.push(...c);},setAttribute(){},focus(){},reset(){},querySelector(){return {disabled:false};}};}
  const document={getElementById(id){if(!controls.has(id))controls.set(id,el());return controls.get(id);},createElement(){return el();}};
  const fetch=url=>typeof url==="string"&&url.includes("/history") ? new Promise(resolve=>{finish=resolve;}) : new Promise(()=>{});
  const isolated=testContext({document,fetch,console,URLSearchParams});
  const app=vm.runInContext(source+"\n;ledgerOwnerToken='00000000-0000-4000-8000-000000000099';goalHistoryId='goal';({load:loadGoalHistory, change:changeCategory})",isolated);
  const pending=app.load(); app.change("/api/categories", "POST", {name:"synthetic"});
  finish({ok:true,json:async()=>({items:[],nextBefore:null})}); await pending;
  assert.equal(document.getElementById("goal-history").hidden,true);
  assert.equal(document.getElementById("goal-history-list").children.length,0);
});

test("lost category response keeps goal history unavailable, but a definite rejection does not", async () => {
  for (const failure of ["network", "rejection"]) {
    const controls=new Map();
    function el(){return {value:"",hidden:false,textContent:"",children:[],listeners:{},addEventListener(t,h){this.listeners[t]=h;},replaceChildren(...c){this.children=c;},append(...c){this.children.push(...c);},setAttribute(){},focus(){},reset(){},querySelector(){return {disabled:false};}};}
    const document={getElementById(id){if(!controls.has(id))controls.set(id,el());return controls.get(id);},createElement(){return el();}};
    const fetch=async url=>{if(url==="/api/csrf")return {ok:true,json:async()=>({headerName:"X-CSRF",token:"synthetic"})}; if(url==="/api/categories"){if(failure==="network")throw new Error("lost");return {ok:false,status:409};} return new Promise(()=>{});};
    const isolated=testContext({document,fetch,console,URLSearchParams});
    const app=vm.runInContext(source+"\n;ledgerOwnerToken='00000000-0000-4000-8000-000000000099';({change:changeCategory,blocked:goalHistoryBlocked})",isolated);
    await app.change("/api/categories","PUT",{name:"synthetic"});
    assert.equal(app.blocked(),failure==="network",failure);
  }
});

test("lost budget response keeps goal history unavailable, but a definite rejection does not", async () => {
  for (const failure of ["network", "rejection"]) {
    const controls=new Map();
    function el(){return {value:"",hidden:false,textContent:"",children:[],listeners:{},addEventListener(t,h){this.listeners[t]=h;},replaceChildren(...c){this.children=c;},append(...c){this.children.push(...c);},setAttribute(){},focus(){},reset(){},querySelector(){return {disabled:false};}};}
    const document={getElementById(id){if(!controls.has(id))controls.set(id,el());return controls.get(id);},createElement(){return el();}};
    let canceled = false;
    const fetch = async url => {
      if (url === "/api/csrf") return {ok:true, json:async () => ({headerName:"X-CSRF", token:"synthetic"})};
      if (url.endsWith("/budget-reservation")) return {ok:true, status:204};
      if (url.endsWith("/budget")) {
        if (failure === "network") throw new Error("lost");
        return {ok:false, status:409};
      }
      if (url.endsWith("/cancel")) { canceled = true; return {ok:true, status:204}; }
      if (canceled && url.startsWith("/api/transactions?")) return {ok:false, status:503};
      return new Promise(() => {});
    };
    const isolated=testContext({document,fetch,console,URLSearchParams});
    const app=vm.runInContext(source+"\n;ledgerOwnerToken='00000000-0000-4000-8000-000000000099';({save:saveBudget,blocked:goalHistoryBlocked})",isolated);
    await app.save("2026-12","00000000-0000-4000-8000-000000000001",100,0);
    assert.equal(canceled, failure === "rejection");
    assert.equal(app.blocked(),failure==="network",failure);
  }
});

test("lost budget reservation recovers after reload without overwriting new input", async () => {
  const storage=new Map(), owner="00000000-0000-4000-8000-000000000099", category="00000000-0000-4000-8000-000000000001"; let saved, first=true;
  const localStorage={getItem:k=>storage.get(k)||null,setItem:(k,v)=>storage.set(k,v),removeItem:k=>storage.delete(k)};
  function element(){return {value:"",hidden:false,textContent:"",children:[],listeners:{},addEventListener(t,h){this.listeners[t]=h;},replaceChildren(...c){this.children=c;},append(...c){this.children.push(...c);},setAttribute(){},focus(){},reset(){},querySelector(){return {disabled:false};}};}
  const fetch=async(url,options={})=>{if(url==="/api/csrf")return {ok:true,json:async()=>({headerName:"X-CSRF",token:"synthetic"})}; if(typeof url==="string" && url.endsWith("/budget-reservation")){if(options.method==="PUT"){saved=JSON.parse(options.body);if(first){first=false;throw new Error("lost");}return {ok:true,status:204};} return {ok:true,json:async()=>saved};} if(typeof url==="string"&&url.endsWith("/budget"))return {ok:true,status:204}; return new Promise(()=>{});};
  function make(){const controls=new Map(),document={getElementById(id){if(!controls.has(id))controls.set(id,element());return controls.get(id);},createElement(){return element();}}; const isolated=testContext({document,localStorage,fetch,console,URLSearchParams}); const app=vm.runInContext(source+`\n;ledgerOwnerToken='${owner}';({write:writeLedgerOperation,load:loadBudgetReservation})`,isolated);return {app,document};}
  const body={month:"2026-12",categoryId:category,amountMinor:200,revision:0};
  let a=make(); await a.app.write("BUDGET_SET",body);
  assert.match([...storage.values()][0],/^BUDGET_SET:/); assert.doesNotMatch([...storage.values()][0],/200/);
  let b=make(); b.document.getElementById("budget-recovery-action").value="set"; await b.app.load();
  assert.equal(b.document.getElementById("budget-recovery-amount").value,"2,00");
  b.document.getElementById("budget-recovery-amount").value="3,00"; b.document.getElementById("budget-recovery-amount").listeners.input(); await b.app.load();
  assert.equal(b.document.getElementById("budget-recovery-amount").value,"3,00");
  await assert.rejects(b.app.write("BUDGET_SET",{...body,amountMinor:300}),/mesmos dados/);
  assert.equal(await b.app.write("BUDGET_SET",body),true); assert.equal(storage.size,0);
});

test("logout during budget commitment cannot reserve or write under another session", async () => {
  const controls=new Map(), storage=new Map(); let finish, writes=0;
  function el(){return {value:"",hidden:false,textContent:"",children:[],listeners:{},addEventListener(t,h){this.listeners[t]=h;},replaceChildren(...c){this.children=c;},append(...c){this.children.push(...c);},setAttribute(){},focus(){},reset(){},querySelector(){return {disabled:false};}};}
  const document={getElementById(id){if(!controls.has(id))controls.set(id,el());return controls.get(id);},createElement(){return el();}};
  const localStorage={getItem:k=>storage.get(k)||null,setItem:(k,v)=>storage.set(k,v),removeItem:k=>storage.delete(k)};
  const fetch=async(url,options={})=>{if(url==="/api/csrf")return {ok:true,json:async()=>({headerName:"X-CSRF",token:"synthetic"})}; if(typeof url==="string"&&url.includes("budget-commitment"))return new Promise(resolve=>{finish=resolve;}); if(options.method==="PUT")writes++;return new Promise(()=>{});};
  const isolated=testContext({document,localStorage,fetch,console,URLSearchParams,customAccountCommitment:true});
  const app=vm.runInContext(source+"\n;ledgerOwnerToken='00000000-0000-4000-8000-000000000099';({write:writeLedgerOperation,logout:showLogin})",isolated);
  const promise=app.write("BUDGET_SET",{month:"2026-12",categoryId:"00000000-0000-4000-8000-000000000001",amountMinor:200,revision:0});
  while(!finish) await new Promise(resolve=>setImmediate(resolve)); app.logout(); finish({ok:true,json:async()=>({commitment:"a".repeat(96)})});
  await assert.rejects(promise,/Sessão alterada/); assert.equal(writes,0); assert.equal(storage.size,0);
});

test("two tabs serialize budget submission and cannot replace a pending payload", async () => {
  const storage=new Map(), owner="00000000-0000-4000-8000-000000000099", category="00000000-0000-4000-8000-000000000001"; let finish, locked=false;
  const localStorage={getItem:k=>storage.get(k)||null,setItem:(k,v)=>storage.set(k,v),removeItem:k=>storage.delete(k)};
  const navigator={locks:{request:async(_name,opts,cb)=>{const fn=cb||opts;if(locked)return fn(null);locked=true;try{return await fn({});}finally{locked=false;}}}};
  function element(){return {value:"",hidden:false,textContent:"",children:[],listeners:{},addEventListener(t,h){this.listeners[t]=h;},replaceChildren(...c){this.children=c;},append(...c){this.children.push(...c);},setAttribute(){},focus(){},reset(){},querySelector(){return {disabled:false};}};}
  const fetch=async(url,options={})=>{if(url==="/api/csrf")return {ok:true,json:async()=>({headerName:"X-CSRF",token:"synthetic"})};if(typeof url==="string"&&url.endsWith("/budget-reservation")&&options.method==="PUT")return new Promise((resolve,reject)=>{finish=reject;});return new Promise(()=>{});};
  function make(){const controls=new Map(),document={getElementById(id){if(!controls.has(id))controls.set(id,element());return controls.get(id);},createElement(){return element();}};const isolated=testContext({document,localStorage,navigator,fetch,console,URLSearchParams});return vm.runInContext(source+`\n;ledgerOwnerToken='${owner}';({write:writeLedgerOperation})`,isolated);}
  const body={month:"2026-12",categoryId:category,amountMinor:200,revision:0}, a=make(), b=make();
  const first=a.write("BUDGET_SET",body); while(!finish)await new Promise(resolve=>setImmediate(resolve));
  await assert.rejects(b.write("BUDGET_SET",{...body,amountMinor:300}),/Outra aba/); finish(new Error("lost")); await first;
  await assert.rejects(b.write("BUDGET_SET",{...body,amountMinor:300}),/mesmos dados/); assert.match([...storage.values()][0],/^BUDGET_SET:/);
});

test("category reservation survives lost response and preserves an unrelated draft", async () => {
  const storage=new Map(), owner="00000000-0000-4000-8000-000000000099"; let saved, first=true;
  const localStorage={getItem:k=>storage.get(k)||null,setItem:(k,v)=>storage.set(k,v),removeItem:k=>storage.delete(k)};
  function el(){return {value:"",hidden:false,textContent:"",children:[],listeners:{},addEventListener(t,h){this.listeners[t]=h;},replaceChildren(...c){this.children=c;},append(...c){this.children.push(...c);},setAttribute(){},focus(){},reset(){},querySelector(){return {disabled:false};}};}
  const fetch=async(url,opts={})=>{if(url==="/api/csrf")return {ok:true,json:async()=>({headerName:"X-CSRF",token:"synthetic"})};if(typeof url==="string"&&url.endsWith("/category-reservation")){if(opts.method==="PUT"){saved=JSON.parse(opts.body);if(first){first=false;throw new Error("lost");}return {ok:true,status:204};}return {ok:true,json:async()=>saved};}if(typeof url==="string"&&url.endsWith("/category"))return {ok:true,status:204};return new Promise(()=>{});};
  function make(){const controls=new Map(),document={getElementById(id){if(!controls.has(id))controls.set(id,el());return controls.get(id);},createElement(){return el();}};const ctx=testContext({document,localStorage,fetch,console,URLSearchParams});return {document,app:vm.runInContext(source+`\n;ledgerOwnerToken='${owner}';({write:writeLedgerOperation,load:loadCategoryReservation})`,ctx)};}
  const body={action:"CATEGORY_CREATE",categoryId:null,revision:null,name:"synthetic",parentId:null};
  let a=make(); await a.app.write(body.action,body); assert.match([...storage.values()][0],/^CATEGORY_CREATE:/); assert.doesNotMatch([...storage.values()][0],/synthetic/);
  let b=make(); b.document.getElementById("category-name").value="new draft"; await b.app.load();
  assert.equal(b.document.getElementById("category-name").value,"new draft"); assert.match(b.document.getElementById("category-recovery-details").textContent,/synthetic/);
  await assert.rejects(b.app.write(body.action,{...body,name:"different"}),/mesmos dados/); assert.equal(await b.app.write(body.action,body),true);
});

test("rejected category operation reports a conclusive rejection", async () => {
  const controls=new Map();
  function el(){return {value:"",hidden:false,textContent:"",children:[],listeners:{},addEventListener(t,h){this.listeners[t]=h;},replaceChildren(...c){this.children=c;},append(...c){this.children.push(...c);},setAttribute(){},focus(){},reset(){},querySelector(){return {disabled:false};}};}
  const document={getElementById(id){if(!controls.has(id))controls.set(id,el());return controls.get(id);},createElement(){return el();}};
  const fetch=async(url,opts={})=>{if(url==="/api/csrf")return {ok:true,json:async()=>({headerName:"X-CSRF",token:"synthetic"})};if(typeof url==="string"&&url.endsWith("/category-reservation"))return {ok:false,status:409};if(typeof url==="string"&&url.endsWith("/cancel"))return {ok:true,status:204};return new Promise(()=>{});};
  const ctx=testContext({document,fetch,console,URLSearchParams});const app=vm.runInContext(source+"\n;ledgerOwnerToken='00000000-0000-4000-8000-000000000099';({write:writeCategory})",ctx);
  await app.write({action:"CATEGORY_CREATE",categoryId:null,revision:null,name:"synthetic",parentId:null});
  assert.match(document.getElementById("category-message").textContent,/rejeitada/);
});

async function categoryDraftPanel({rejectSecond = false} = {}) {
  const reads = [];
  const roots = [1, 2].map(i => ({id:"00000000-0000-4000-8000-00000000004" + i,
    name:"Grupo " + i, parentId:null, revision:0}));
  const writes = [];
  let finish, status = "APPLIED", registered = false;
  const {document, app, storage} = ledgerSessionApp(async (url, options) => {
    if (url === "/api/categories") {
      const child = {id:"00000000-0000-4000-8000-000000000043", name:"Transporte", parentId:roots[0].id, revision:0};
      return {ok:true, json:async () => registered ? [...roots, child] : roots};
    }
    if (url.includes("/category-commitment?")) {
      const digest = createHmac("sha256", "synthetic-key").update(options.body).digest("hex");
      return {ok:true, json:async () => ({commitment:"0".repeat(32) + digest})};
    }
    if (url.endsWith("/category-reservation")) {
      if (options.method === "PUT") return {ok:true, status:204};
      return {ok:true, json:async () => writes[0]};
    }
    if (url.endsWith("/category")) {
      writes.push(JSON.parse(options.body));
      if (writes.length === 1) return new Promise((resolve, reject) => { finish = {resolve, reject}; });
      if (rejectSecond && writes.length === 2) return {ok:false, status:409};
      return {ok:true, status:204};
    }
    if (url.endsWith("/cancel")) return {ok:true, status:204};
    if (url.startsWith("/api/ledger-operations/") && status) {
      reads.push(url);
      if (status === "RESERVED") return {ok:false, status:404};
      registered = status === "APPLIED";
      return {ok:true, json:async () => ({status, action:status === "APPLIED" ? "CATEGORY_CREATE" : null})};
    }
    return {ok:false, status:503};
  });
  const get = field => document.getElementById("category-" + field);
  const change = (field, value) => {
    get(field).value = value;
    get(field).listeners.change();
  };
  const submit = () => get("form").listeners.submit({preventDefault() {}});
  await app.categories();
  change("name", "Transporte");
  change("parent", roots[0].id);
  const done = submit();
  await waitForTestCallback(() => finish);
  const recover = async (result = "APPLIED", cleared = false) => {
    finish.reject(new Error("lost reply"));
    await done;
    assert.equal(storage.size, 1);
    assert.doesNotMatch([...storage.values()].join(""), /Transporte|Lazer/);
    status = result;
    if (cleared) storage.clear();
    await app.month();
    if (status === "RESERVED") await waitForTestCallback(() => get("recovery-details").textContent.includes("Transporte"));
    else if (status) await ready();
  };
  const ready = () => waitForTestCallback(() => get("list").children.length === roots.length + Number(registered));
  const refresh = async () => {
    await app.month();
    await ready();
  };
  return {get, change, submit, writes, roots, reads, recover, storage, refresh, logout:app.logout,
    removeSaved: () => { registered = false; },
    confirm: async () => {
      registered = true;
      finish.resolve({ok:true, status:204});
      await done;
      if (app.owner()) await ready();
    }};
}

for (const name of ["Transporte", "Transporte ", "Lazer"]) {
  test("category receipt retries the reservation without adopting the draft " + JSON.stringify(name), async () => {
    const panel = await categoryDraftPanel();
    panel.change("name", name);
    await panel.recover("RESERVED");
    assert.equal(panel.writes.length, 1);
    assert.equal(panel.get("recovery-retry").disabled, false);
    await panel.get("recovery-retry").listeners.click();
    assert.equal(panel.writes.length, 2);
    assert.deepEqual(panel.writes[1], panel.writes[0]);
    assert.equal(panel.storage.size, 0);
    assert.equal(panel.get("name").value, name === "Transporte" ? "" : name);
  });
}

for (const confirmation of ["confirm", "recover"]) {
  test("category " + confirmation + " compares the submitted pair after undoing a change", async () => {
    const panel = await categoryDraftPanel();
    panel.change("name", "Lazer");
    await panel[confirmation]();
    panel.change("name", " Transporte ");
    await panel.submit();
    assert.equal(panel.writes.length, 1);
    assert.match(panel.get("message").textContent, /Altere/);
    panel.change("name", "Lazer");
    await panel.submit();
    assert.equal(panel.writes.length, 2);
  });

  test("category " + confirmation + " keeps a space typed while waiting for the result", async () => {
    const panel = await categoryDraftPanel();
    panel.change("name", "Transporte ");
    await panel[confirmation]();
    assert.equal(panel.get("name").value, "Transporte ");
    panel.change("name", "Transporte ");
    await panel.submit();
    assert.equal(panel.writes.length, 1);
    panel.change("name", "Transporte local");
    await panel.submit();
    assert.equal(panel.writes.length, 2);
  });
}

test("category receipt allows recreating a deleted category after the catalog refresh", async () => {
  const panel = await categoryDraftPanel();
  await panel.recover();
  panel.removeSaved();
  await panel.refresh();
  panel.change("name", "Transporte");
  await panel.submit();
  assert.equal(panel.writes.length, 2);
});

test("category receipt still checks the local operation after another tab clears storage", async () => {
  const panel = await categoryDraftPanel();
  panel.change("name", "Lazer");
  await panel.recover("APPLIED", true);
  assert.equal(panel.reads.length, 1);
  assert.equal(panel.get("name").value, "Lazer");
  await panel.submit();
  assert.equal(panel.writes.length, 2);
});

test("category receipt allows correcting a rejected duplicate under a different parent", async () => {
  const panel = await categoryDraftPanel({rejectSecond:true});
  const secondParent = panel.roots[1].id;
  panel.change("parent", secondParent);
  await panel.recover();
  await panel.submit();
  assert.equal(panel.writes.length, 2);
  assert.equal(panel.storage.size, 0);
  assert.match(panel.get("message").textContent, /rejeitada/);
  await panel.refresh();
  assert.equal(panel.get("parent").value, secondParent);
  assert.equal(panel.get("name").value, "Transporte");
  panel.change("name", "Lazer");
  await panel.submit();
  assert.equal(panel.writes.length, 3);
  assert.equal(panel.writes[2].parentId, secondParent);
  assert.equal(panel.writes[2].name, "Lazer");
});

for (const field of ["name", "parent"]) {
  test("category receipt accepts the next draft after changing only " + field, async () => {
    const panel = await categoryDraftPanel();
    const value = field === "name" ? "Lazer" : panel.roots[1].id;
    panel.change(field, value);
    await panel.recover();
    assert.equal(panel.get(field).value, value);
    assert.equal(panel.writes.length, 1);
    assert.equal(panel.storage.size, 0);
    await panel.submit();
    assert.equal(panel.writes.length, 2);
    assert.equal(panel.writes[1].name, field === "name" ? "Lazer" : "Transporte");
    assert.equal(panel.writes[1].parentId, field === "parent" ? value : panel.roots[0].id);
  });
}

test("category receipt still protects against repeating the same trimmed data", async () => {
  const panel = await categoryDraftPanel();
  panel.change("name", " Transporte ");
  await panel.recover();
  await panel.submit();
  assert.equal(panel.writes.length, 1);
  assert.match(panel.get("message").textContent, /Altere/);
});

test("category receipt does not confirm a canceled or uncertain creation", async () => {
  for (const status of ["CANCELED", null]) {
    const panel = await categoryDraftPanel();
    panel.change("name", "Lazer");
    await panel.recover(status);
    assert.equal(panel.get("name").value, "Lazer");
    assert.equal(panel.storage.size, status ? 0 : 1);
    await panel.submit();
    assert.equal(panel.writes.length, status ? 2 : 1);
  }
});

test("category receipt cannot restore a form after logout", async () => {
  const panel = await categoryDraftPanel();
  panel.change("name", "Lazer");
  panel.logout();
  await panel.confirm();
  assert.equal(panel.get("name").value, "");
  assert.equal(panel.get("parent").value, "");
  assert.equal(panel.get("list").children.length, 0);
});

test("category creation confirmation preserves fields edited during submission", async () => {
  const controls=new Map();let finish;
  function el(){return {value:"",hidden:false,textContent:"",children:[],listeners:{},addEventListener(t,h){this.listeners[t]=h;},replaceChildren(...c){this.children=c;},append(...c){this.children.push(...c);},setAttribute(){},focus(){},reset(){},querySelector(){return {disabled:false};}};}
  const document={getElementById(id){if(!controls.has(id))controls.set(id,el());return controls.get(id);},createElement(){return el();}};
  const fetch=async(url,opts={})=>{if(url==="/api/csrf")return {ok:true,json:async()=>({headerName:"X-CSRF",token:"synthetic"})};if(typeof url==="string"&&url.endsWith("/category-reservation"))return {ok:true,status:204};if(typeof url==="string"&&url.endsWith("/category"))return new Promise(resolve=>{finish=resolve;});return new Promise(()=>{});};
  const ctx=testContext({document,fetch,console,URLSearchParams});const app=vm.runInContext(source+"\n;ledgerOwnerToken='00000000-0000-4000-8000-000000000099';({write:writeCategory})",ctx);
  document.getElementById("category-name").value="synthetic";
  const pending=app.write({action:"CATEGORY_CREATE",categoryId:null,revision:null,name:"synthetic",parentId:null});while(!finish)await new Promise(resolve=>setImmediate(resolve));
  document.getElementById("category-name").value="new draft";finish({ok:true,status:204});await new Promise(resolve=>setImmediate(resolve));
  assert.equal(document.getElementById("category-name").value,"new draft");
});

test("logout during category commitment cannot reserve in a later session", async () => {
  const controls=new Map(),storage=new Map();let finish,writes=0;
  function el(){return {value:"",hidden:false,textContent:"",children:[],listeners:{},addEventListener(t,h){this.listeners[t]=h;},replaceChildren(...c){this.children=c;},append(...c){this.children.push(...c);},setAttribute(){},focus(){},reset(){},querySelector(){return {disabled:false};}};}
  const document={getElementById(id){if(!controls.has(id))controls.set(id,el());return controls.get(id);},createElement(){return el();}};
  const localStorage={getItem:k=>storage.get(k)||null,setItem:(k,v)=>storage.set(k,v),removeItem:k=>storage.delete(k)};
  const fetch=async(url,opts={})=>{if(url==="/api/csrf")return {ok:true,json:async()=>({headerName:"X-CSRF",token:"synthetic"})};if(typeof url==="string"&&url.includes("category-commitment"))return new Promise(resolve=>{finish=resolve;});if(opts.method==="PUT")writes++;return new Promise(()=>{});};
  const ctx=testContext({document,localStorage,fetch,console,URLSearchParams,customAccountCommitment:true});
  const app=vm.runInContext(source+"\n;ledgerOwnerToken='00000000-0000-4000-8000-000000000099';({write:writeLedgerOperation,logout:showLogin})",ctx);
  const promise=app.write("CATEGORY_CREATE",{action:"CATEGORY_CREATE",categoryId:null,revision:null,name:"synthetic",parentId:null});
  while(!finish)await new Promise(resolve=>setImmediate(resolve));app.logout();finish({ok:true,json:async()=>({commitment:"a".repeat(96)})});
  await assert.rejects(promise,/Sessão alterada/);assert.equal(writes,0);assert.equal(storage.size,0);
});

test("two tabs serialize category creation and reject altered pending input", async () => {
  const storage=new Map(),owner="00000000-0000-4000-8000-000000000099";let finish,locked=false;
  const localStorage={getItem:k=>storage.get(k)||null,setItem:(k,v)=>storage.set(k,v),removeItem:k=>storage.delete(k)};
  const navigator={locks:{request:async(_name,opts,cb)=>{const fn=cb||opts;if(locked)return fn(null);locked=true;try{return await fn({});}finally{locked=false;}}}};
  function el(){return {value:"",hidden:false,textContent:"",children:[],listeners:{},addEventListener(t,h){this.listeners[t]=h;},replaceChildren(...c){this.children=c;},append(...c){this.children.push(...c);},setAttribute(){},focus(){},reset(){},querySelector(){return {disabled:false};}};}
  const fetch=async(url,opts={})=>{if(url==="/api/csrf")return {ok:true,json:async()=>({headerName:"X-CSRF",token:"synthetic"})};if(typeof url==="string"&&url.endsWith("/category-reservation")&&opts.method==="PUT")return new Promise((resolve,reject)=>{finish=reject;});return new Promise(()=>{});};
  function make(){const controls=new Map(),document={getElementById(id){if(!controls.has(id))controls.set(id,el());return controls.get(id);},createElement(){return el();}};const ctx=testContext({document,localStorage,navigator,fetch,console,URLSearchParams});return vm.runInContext(source+`\n;ledgerOwnerToken='${owner}';({write:writeLedgerOperation})`,ctx);}
  const body={action:"CATEGORY_CREATE",categoryId:null,revision:null,name:"synthetic",parentId:null},a=make(),b=make();
  const first=a.write(body.action,body);while(!finish)await new Promise(resolve=>setImmediate(resolve));
  await assert.rejects(b.write(body.action,{...body,name:"other"}),/Outra aba/);finish(new Error("lost"));await first;
  await assert.rejects(b.write(body.action,{...body,name:"other"}),/mesmos dados/);assert.match([...storage.values()][0],/^CATEGORY_CREATE:/);
});

test("a different conclusive receipt releases the collided key without erasing the draft", async () => {
  const controls=new Map(), storage=new Map(), owner="00000000-0000-4000-8000-000000000099", id="00000000-0000-4000-8000-000000000001";
  function el(){return {value:"",hidden:false,textContent:"",children:[],listeners:{},addEventListener(t,h){this.listeners[t]=h;},replaceChildren(...c){this.children=c;},append(...c){this.children.push(...c);},setAttribute(){},focus(){},reset(){},querySelector(){return {disabled:false};}};}
  const document={getElementById(key){if(!controls.has(key))controls.set(key,el());return controls.get(key);},createElement(){return el();}};
  const localStorage={getItem:k=>storage.get(k)||null,setItem:(k,v)=>storage.set(k,v),removeItem:k=>storage.delete(k)};
  storage.set(`gastos-ledger-operation:${owner}`,`CATEGORY_CREATE:${id}:${"a".repeat(96)}`);
  document.getElementById("category-name").value="rascunho sintético";
  const fetch=async url=>{if(typeof url==="string"&&url.startsWith("/api/transactions?"))return {ok:true,json:async()=>({month:"2026-12",currency:"BRL",ownerToken:owner,expensesMinor:0,incomeMinor:0,transactions:[],expensesByCategory:[],budgets:[]})};if(url===`/api/ledger-operations/${id}`)return {ok:true,json:async()=>({status:"APPLIED",action:"CREATE"})};return new Promise(()=>{});};
  const ctx=testContext({document,localStorage,fetch,console,URLSearchParams});const app=vm.runInContext(source+"\n;({load:loadMonth})",ctx);
  document.getElementById("month").value="2026-12";
  await app.load(); assert.equal(storage.size,0);assert.equal(document.getElementById("category-name").value,"rascunho sintético");
  assert.match(document.getElementById("form-message").textContent,/já usado por outra operação/);
});

function consultationHarness() {
  const controls = new Map(); let created = 0;
  function element() {
    return {value: "", hidden: false, disabled: false, listeners: {}, children: [], textContent: "",
      addEventListener(type, handler) { this.listeners[type] = handler; },
      replaceChildren(...children) { this.children = children; },
      append(...children) { this.children.push(...children); },
      setAttribute() {}, focus() {}, querySelector() { return {disabled: false}; }, reset() {}};
  }
  const document = {getElementById(id) { if (!controls.has(id)) controls.set(id, element()); return controls.get(id); },
    createElement() { created++; return element(); }};
  const isolated = testContext({document, fetch: () => new Promise(() => {}), URLSearchParams});
  const app = vm.runInContext(source + `
    ({assignmentFilter, suspendAssignmentFilters, clearTransactionFilters, applyTransactionFilters, renderTransactions, showLogin,
      setRows(rows) { monthTransactions = rows; },
      setCatalogs(a, c) { accounts = a; categories = c; byId("filter-account").disabled = false; byId("filter-category").disabled = false; },
      setMonth(m) { filterMonth = m; },
      suspended(id) { return suspendedFilters.get(id); }})
  `, isolated);
  return {app, get: id => document.getElementById(id), count: () => created};
}

for (const id of ["filter-account", "filter-category"]) test(`${id} survives unavailable catalogs until restored or cleared`, () => {
  const {app, get} = consultationHarness();
  app.setRows([]); app.setMonth("2026-01");
  const entries = [{id: "synthetic-a", name: "A"}];
  const refresh = values => app.assignmentFilter(id, values, e => e.name, "Todas", "Nenhuma");
  refresh(entries); get(id).value = "synthetic-a";
  refresh(null);
  assert.equal(get(id).disabled, true);
  assert.equal(app.suspended(id), "synthetic-a");
  assert.equal(get("filter-summary").hidden, true);
  refresh(entries); assert.equal(get(id).value, "synthetic-a");
  app.suspendAssignmentFilters(); refresh(null); app.clearTransactionFilters();
  assert.doesNotMatch(get(id).children[0].textContent, /suspenso/);
  refresh(entries);
  assert.equal(get(id).value, ""); assert.equal(app.suspended(id), undefined);
  get(id).value = "synthetic-a"; app.suspendAssignmentFilters(); refresh(null);
  refresh([{id: "synthetic-b", name: "B"}]); assert.equal(get(id).value, "");
});

test("search reuses rows within a catalog version and rebuilds after catalog changes", () => {
  const {app, get, count} = consultationHarness();
  const rows = Array.from({length: 250}, (_, i) => ({id: String(i), description: "Synthetic " + i,
    date: "2026-01-01", kind: "EXPENSE", status: "CONFIRMED", revision: 0, amountMinor: 100,
    accountId: null, categoryId: null}));
  app.setMonth("2026-01"); app.setRows(rows); app.setCatalogs([], []);
  app.applyTransactionFilters();
  const first = get("transaction-list").children[0], second = get("transaction-list").children[1], before = count();
  get("search-transactions").value = "Synthetic 1"; app.applyTransactionFilters();
  assert.equal(get("transaction-list").children[0], second);
  assert.equal(get("transaction-list").children.length, 111);
  assert.equal(get("filter-spending").textContent, "R$ 111,00");
  assert.equal(count(), before);
  get("search-transactions").value = ""; app.applyTransactionFilters();
  assert.equal(get("transaction-list").children[0], first);
  assert.equal(get("transaction-list").children.length, 250);
  assert.ok(before >= 250 * 12);
  assert.equal(count(), before);
  app.setCatalogs([], []); app.applyTransactionFilters();
  assert.notEqual(get("transaction-list").children[0], first);
  assert.ok(count() > before);
});

test("changing month and signing out clear suspended selections", () => {
  const {app, get} = consultationHarness();
  const entries = [{id: "synthetic-a", name: "A"}];
  for (const id of ["filter-account", "filter-category"]) {
    app.setRows([]); app.setMonth("2026-01");
    const refresh = values => app.assignmentFilter(id, values, e => e.name, "Todas", "Nenhuma");
    refresh(entries); get(id).value = "synthetic-a"; app.suspendAssignmentFilters(); refresh(null);
    app.clearTransactionFilters(); app.setMonth("2026-02"); refresh(entries);
    assert.equal(get(id).value, "");
    get(id).value = "synthetic-a"; app.suspendAssignmentFilters(); refresh(null);
    app.showLogin(); app.setRows([]); refresh(entries);
    assert.equal(get(id).value, ""); assert.equal(app.suspended(id), undefined);
  }
});

test("available filters still summarize while an assignment filter is suspended", () => {
  const {app, get} = consultationHarness();
  app.setMonth("2026-01");
  app.setRows(["Café", "Chá"].map((description, i) => ({id: String(i), description, date: "2026-01-01",
    kind: "EXPENSE", status: "CONFIRMED", revision: 0, amountMinor: 100, accountId: "a", categoryId: null})));
  app.setCatalogs([], []);
  app.assignmentFilter("filter-account", [{id: "a"}], () => "A", "Todas", "Nenhuma");
  get("filter-account").value = "a";
  app.assignmentFilter("filter-account", null, () => "A", "Todas", "Nenhuma");
  assert.match(get("filter-account").children[0].textContent, /suspenso/);
  get("search-transactions").value = "cafe"; app.applyTransactionFilters();
  assert.equal(get("filter-summary").hidden, false);
  assert.equal(get("filter-spending").textContent, "R$ 1,00");
  assert.match(get("filter-note").textContent, /suspensos/);
});
