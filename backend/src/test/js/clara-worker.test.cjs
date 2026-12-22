const assert = require("node:assert/strict");
const test = require("node:test");
const vm = require("node:vm");
const fs = require("node:fs");
const path = require("node:path");
const worker = fs.readFileSync(path.join(__dirname, "../../main/resources/static/clara-worker.js"), "utf8");
const origin = "https://clara.example";
const version = "clara-bolso-v1";
const assets = new Map([
  ["/bolso.html", "text/html"], ["/bolso.css", "text/css"],
  ["/bolso.js", "text/javascript"], ["/clara-pocket-store.js", "application/javascript"]
]);

function assetResponse(url, options = {}) {
  const response = new Response(options.body ?? "public static synthetic", {
    status: options.status ?? 200,
    headers: {"Content-Type": options.mime ?? assets.get(new URL(url).pathname) ?? "text/html"}
  });
  Object.defineProperty(response, "url", {value: options.url ?? url});
  Object.defineProperty(response, "redirected", {value: options.redirected ?? false});
  return response;
}

function harness({download, navigation, failPut = -1, existing = []} = {}) {
  const handlers = {}, calls = [], stores = new Map(existing.map(name => [name, new Map()]));
  let claimed = 0, writes = 0;
  const caches = {
    async has(name) { return stores.has(name); },
    async open(name) {
      if (!stores.has(name)) stores.set(name, new Map());
      const entries = stores.get(name);
      return {
        async keys() { return Array.from(entries.keys(), url => new Request(url)); },
        async match(request) { return entries.get(request.url); },
        async put(request, response) {
          if (++writes === failPut) throw new Error("disk full");
          entries.set(request.url, response);
        }
      };
    },
    async keys() { return [...stores.keys()]; },
    async delete(name) { return stores.delete(name); }
  };
  let timeout, timeoutMs;
  const context = {
    self: {location: {origin}, addEventListener(name, listener) { handlers[name] = listener; },
      clients: {async claim() { claimed++; }}},
    caches, Request, Response, URL, AbortController,
    fetch(request, options) {
      calls.push({request, options});
      if (options) return navigation?.(request, options) ?? Promise.resolve(assetResponse(request.url));
      return download?.(request) ?? Promise.resolve(assetResponse(request.url));
    },
    setTimeout(callback, ms) { timeout = callback; timeoutMs = ms; return 1; },
    clearTimeout() { timeout = null; }
  };
  vm.runInNewContext(worker, context);
  function life(name) {
    let promise;
    handlers[name]({waitUntil(value) { promise = value; }});
    return promise;
  }
  function route(url, {method = "GET", mode = "navigate"} = {}) {
    let response;
    handlers.fetch({request: {method, mode, url: url.startsWith("/") ? origin + url : url},
      respondWith(value) { response = value; }});
    return response;
  }
  return {calls, stores, life, route, claimed: () => claimed, timeout: () => timeout?.(), timeoutMs: () => timeoutMs};
}

test("install prefetches exactly four public resources, then activation removes only older owned versions", async () => {
  const sw = harness({existing: ["clara-bolso-v0", "another-cache", "clara-bolso-v1-other"]});
  await sw.life("install");
  assert.deepEqual(sw.calls.map(call => call.request.url), [...assets.keys()].map(key => origin + key));
  for (const {request} of sw.calls) {
    assert.equal(request.credentials, "omit");
    assert.equal(request.cache, "no-store");
    assert.equal(request.redirect, "error");
    assert.equal(request.mode, "same-origin");
  }
  assert.equal(sw.stores.get(version).size, 4);
  assert.ok(sw.stores.has("clara-bolso-v0"));
  await sw.life("activate");
  assert.deepEqual([...sw.stores.keys()].sort(), ["another-cache", version, "clara-bolso-v1-other"].sort());
  assert.equal(sw.claimed(), 1);
});

test("install rejects HTTP errors, redirect, unexpected origin, wrong MIME and empty asset before publishing", async () => {
  for (const invalid of [{status: 401}, {status: 206}, {redirected: true}, {url: "https://other.example/bolso.css"},
      {mime: "text/html"}, {body: ""}]) {
    const sw = harness({existing: ["clara-bolso-v0"], download(request) {
      return Promise.resolve(assetResponse(request.url, request.url.endsWith("bolso.css") ? invalid : {}));
    }});
    await assert.rejects(sw.life("install"));
    assert.deepEqual([...sw.stores.keys()], ["clara-bolso-v0"]);
  }
  const disconnected = harness({existing: ["clara-bolso-v0"], download: () => Promise.reject(new Error("offline"))});
  await assert.rejects(disconnected.life("install"));
  assert.deepEqual([...disconnected.stores.keys()], ["clara-bolso-v0"]);
});

test("cache write failure removes only unfinished new version", async () => {
  const sw = harness({existing: ["clara-bolso-v0", "personal-other-app"], failPut: 3});
  await assert.rejects(sw.life("install"));
  assert.deepEqual([...sw.stores.keys()], ["clara-bolso-v0", "personal-other-app"]);
});

test("same version reuse does not overwrite a complete cache or delete partial state", async () => {
  const sw = harness();
  await sw.life("install");
  const original = sw.stores.get(version).get(origin + "/bolso.html");
  await sw.life("install");
  assert.equal(sw.calls.length, 4);
  assert.equal(sw.stores.get(version).get(origin + "/bolso.html"), original);
  sw.stores.get(version).delete(origin + "/bolso.js");
  await assert.rejects(sw.life("install"));
  assert.equal(sw.stores.get(version).size, 3);
  assert.equal(sw.calls.length, 4);
});

test("only four exact asset paths use the cache; all other requests are untouched", async () => {
  const sw = harness();
  await sw.life("install");
  for (const key of assets.keys()) {
    assert.equal(await sw.route(key, {mode: "same-origin"}), sw.stores.get(version).get(origin + key));
  }
  for (const url of ["/api/transactions", "/api/csrf", "/login", "/logout", "/styles.css", "/app.js",
      "/bolso.html?session=synthetic", "/bolso.js?", "/?x=1", "/index.html?x=1", "/other", "/bolso.html/",
      "https://other.example/bolso.html", "/clara-worker.js"]) {
    assert.equal(sw.route(url), undefined, url);
  }
  assert.equal(sw.route("/", {mode: "cors"}), undefined);
  assert.equal(sw.route("/index.html", {mode: "same-origin"}), undefined);
  for (const method of ["POST", "HEAD", "PUT"]) {
    assert.equal(sw.route("/", {method}), undefined);
    assert.equal(sw.route("/bolso.html", {method}), undefined);
  }
  assert.equal(sw.calls.length, 4);
  sw.stores.delete(version);
  assert.equal((await sw.route("/bolso.html")).status, 503);
  assert.equal(sw.stores.has(version), false);
});

test("navigation is network-first and never substitutes fallback for HTTP errors", async () => {
  for (const status of [200, 401, 403, 500]) {
    const sw = harness({navigation: request => Promise.resolve(assetResponse(request.url, {status, body:"network"}))});
    await sw.life("install");
    const response = await sw.route("/index.html");
    assert.equal(response.status, status);
    assert.equal(await response.text(), "network");
    assert.equal(sw.calls.at(-1).options.cache, "no-store");
    assert.equal(sw.stores.get(version).size, 4);
  }
});

test("network exception and timeout use only the installed pocket page", async () => {
  const failed = harness({navigation: () => Promise.reject(new Error("offline"))});
  await failed.life("install");
  assert.equal(await failed.route("/"), failed.stores.get(version).get(origin + "/bolso.html"));
  const timed = harness({navigation: () => new Promise(() => {})});
  await timed.life("install");
  const pending = timed.route("/");
  assert.equal(timed.timeoutMs(), 4000);
  timed.timeout();
  assert.equal(await pending, timed.stores.get(version).get(origin + "/bolso.html"));
  assert.equal(timed.calls.at(-1).options.signal.aborted, true);
});
