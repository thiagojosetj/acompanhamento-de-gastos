/* Offline pocket only. The authenticated application always uses the network. */
"use strict";

const CACHE_NAME = "clara-bolso-v2";
const OWN_CACHE = /^clara-bolso-v[0-9]+$/;
const NETWORK_TIMEOUT_MS = 4000;
const ASSETS = new Map([
  ["/bolso.html", ["text/html"]],
  ["/bolso.css", ["text/css"]],
  ["/bolso.js", ["text/javascript", "application/javascript"]],
  ["/clara-pocket-store.js", ["text/javascript", "application/javascript"]]
]);

function assetRequest(path) {
  return new Request(new URL(path, self.location.origin), {
    method: "GET", credentials: "omit", cache: "no-store", redirect: "error", mode: "same-origin"
  });
}

function validAsset(response, path) {
  const mime = response?.headers.get("Content-Type")?.split(";")[0].trim().toLowerCase();
  return response?.status === 200 && !response.redirected
    && response.url === new URL(path, self.location.origin).href && ASSETS.get(path).includes(mime);
}

async function completeCache() {
  if (!await caches.has(CACHE_NAME)) return false;
  const cache = await caches.open(CACHE_NAME);
  if ((await cache.keys()).length !== ASSETS.size) return false;
  for (const path of ASSETS.keys()) {
    const response = await cache.match(assetRequest(path));
    if (!validAsset(response, path) || !(await response.clone().arrayBuffer()).byteLength) return false;
  }
  return true;
}

let repairInProgress;
function repairAssets() {
  if (!repairInProgress) {
    repairInProgress = (async () => {
      const missing = [];
      // Keep the original handle. A late download must never reopen a cache that
      // another tab removed after the setup request timed out or was cancelled.
      const cache = await caches.open(CACHE_NAME);
      for (const request of await cache.keys()) {
        if (![...ASSETS.keys()].some(path => request.url === new URL(path, self.location.origin).href))
          throw new Error("Unexpected cache entry");
      }
      for (const path of ASSETS.keys()) {
        const response = await cache.match(assetRequest(path));
        if (!validAsset(response, path) || !(await response.clone().arrayBuffer()).byteLength) missing.push(path);
      }
      const downloaded = await Promise.all(missing.map(async path => {
        const request = assetRequest(path);
        const controller = new AbortController();
        const timer = setTimeout(() => controller.abort(), 12000);
        try {
          const response = await fetch(request, {signal: controller.signal, credentials: "omit", cache: "no-store", redirect: "error"});
          if (!validAsset(response, path) || !(await response.clone().arrayBuffer()).byteLength)
            throw new Error("Offline asset unavailable");
          return [request, response];
        } finally { clearTimeout(timer); }
      }));
      // Preserve valid entries even if a later write fails.
      for (const [request, response] of downloaded) {
        const path = new URL(request.url).pathname;
        const existing = await cache.match(request);
        if (!validAsset(existing, path) || !(await existing.clone().arrayBuffer()).byteLength)
          await cache.put(request, response);
      }
      if (!await completeCache()) throw new Error("Offline cache incomplete");
    })().finally(() => { repairInProgress = null; });
  }
  return repairInProgress;
}

async function installAssets() {
  // An update must be able to activate even when the old cache was evicted.
  // Leave recovery to the explicit setup request after activation.
  if (self.registration?.active && !await caches.has("clara-bolso-v1") && !await completeCache()) return;
  // Version names are immutable. An existing complete cache belongs to that version.
  // Never overwrite it while a worker of that version could still be serving clients.
  if (await caches.has(CACHE_NAME)) {
    if (await completeCache()) return;
    // A fresh registration can recover an orphaned cache after explicit setup.
    // Never repair an active version as a side effect of an update.
    if (!self.registration?.active) return repairAssets();
    throw new Error("Offline cache incomplete");
  }
  const downloaded = await Promise.all(Array.from(ASSETS.keys(), async path => {
    const request = assetRequest(path), response = await fetch(request);
    if (!validAsset(response, path) || !(await response.clone().arrayBuffer()).byteLength)
      throw new Error("Offline asset unavailable");
    return [request, response];
  }));
  // Fetch and verify every file before publishing even the first entry. A failed
  // write discards this version; older versions are untouched until activation.
  try {
    const cache = await caches.open(CACHE_NAME);
    for (const [request, response] of downloaded) await cache.put(request, response);
  } catch (error) {
    await caches.delete(CACHE_NAME);
    throw error;
  }
}

async function pocketResponse(path) {
  if (await caches.has(CACHE_NAME)) {
    const response = await (await caches.open(CACHE_NAME)).match(assetRequest(path));
    if (validAsset(response, path)) return response;
  }
  return new Response("Modo offline indisponível. Acesse novamente quando houver conexão.", {
    status: 503, headers: {"Content-Type": "text/plain; charset=UTF-8", "Cache-Control": "no-store"}
  });
}

async function networkFirst(request) {
  const controller = new AbortController();
  let timer;
  try {
    return await Promise.race([
      fetch(request, {signal: controller.signal, cache: "no-store"}),
      new Promise((_, reject) => {
        timer = setTimeout(() => {
          controller.abort();
          reject(new Error("Network timeout"));
        }, NETWORK_TIMEOUT_MS);
      })
    ]);
  } catch {
    return pocketResponse("/bolso.html");
  } finally {
    clearTimeout(timer);
  }
}

self.addEventListener("install", event => event.waitUntil(installAssets()));

self.addEventListener("message", event => {
  const source = event.source;
  if (event.origin !== self.location.origin || source?.type !== "window"
      || ![self.location.origin + "/", self.location.origin + "/index.html"].includes(source.url?.split("#")[0])
      || !event.data || Object.keys(event.data).length !== 1
      || event.ports?.length !== 1) return;
  const port = event.ports[0];
  if (event.data.type === "CLARA_CHECK_VERSION") {
    event.waitUntil(Promise.resolve().then(() => port.postMessage({type: CACHE_NAME, ok: true})));
    return;
  }
  if (event.data.type !== "CLARA_REPAIR_V1") return;
  event.waitUntil(repairAssets().then(() => port.postMessage({type: "CLARA_REPAIRED_V1", ok: true}),
    () => port.postMessage({type: "CLARA_REPAIRED_V1", ok: false})));
});

self.addEventListener("activate", event => event.waitUntil((async () => {
  for (const name of await caches.keys()) {
    if (name !== CACHE_NAME && OWN_CACHE.test(name)) await caches.delete(name);
  }
  await self.clients.claim();
})()));

self.addEventListener("fetch", event => {
  const request = event.request;
  if (request.method !== "GET") return;
  const url = new URL(request.url);
  if (url.origin !== self.location.origin || url.href !== self.location.origin + url.pathname) return;
  if (ASSETS.has(url.pathname)) {
    event.respondWith(pocketResponse(url.pathname));
  } else if (request.mode === "navigate" && (url.pathname === "/" || url.pathname === "/index.html")) {
    event.respondWith(networkFirst(request));
  }
});
