/* Offline pocket only. The authenticated application always uses the network. */
"use strict";

const CACHE_NAME = "clara-bolso-v1";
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

async function installAssets() {
  // Version names are immutable. An existing complete cache belongs to that version.
  // Never overwrite it while a worker of that version could still be serving clients.
  if (await caches.has(CACHE_NAME)) {
    const existing = await caches.open(CACHE_NAME);
    if ((await existing.keys()).length !== ASSETS.size) throw new Error("Offline cache incomplete");
    for (const path of ASSETS.keys()) {
      if (!validAsset(await existing.match(assetRequest(path)), path)) throw new Error("Offline cache incomplete");
    }
    return;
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
