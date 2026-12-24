const test = require("node:test");
const assert = require("node:assert/strict");
const {createHash} = require("node:crypto");
const {Script} = require("node:vm");
const {build} = require("../../../../scripts/review/banks/build.cjs");

test("ensaio bancário gera página autônoma com os controles reais e política de rede fechada", () => {
  const html = build();
  const scripts = Array.from(html.matchAll(/<script>([\s\S]*?)<\/script>/g));
  assert.equal(scripts.length, 1);
  const code = scripts[0][1];
  assert.doesNotThrow(() => new Script(code));
  const digest = createHash("sha256").update(code).digest("base64");
  assert.ok(html.includes("default-src 'none'; script-src 'sha256-" + digest + "'"));
  assert.ok(html.includes("connect-src 'none'"));
  assert.doesNotMatch(html, /@@\w+@@|\s(?:src|href|action)=|<form\b|type="password"/i);
  assert.doesNotMatch(code, /\b(?:localStorage|sessionStorage|indexedDB|sendBeacon|XMLHttpRequest|WebSocket)\b/);
  for (const id of ["passport-panel","passport-results","passport-agenda","passport-next-attempt",
    "ofx-actions","ofx-rows","ofx-pending-only","ofx-prepare","csv-input"]) {
    assert.equal(html.split('id="' + id + '"').length, 2, id);
  }
});
