/* Build a standalone rehearsal. Read only the checked-in panel, never a diary or user settings. */
"use strict";
const fs = require("node:fs");
const path = require("node:path");
const {createHash} = require("node:crypto");
const web = path.resolve(__dirname, "../../../backend/src/main/resources/static");
function read(dir, name) {
  return fs.readFileSync(path.join(dir, name), "utf8").replace(/\r\n/g, "\n");
}
function block(source, begin, end) {
  const start = source.indexOf(begin);
  const finish = source.indexOf(end, start + begin.length);
  if (start < 0 || finish < 0 || start !== source.lastIndexOf(begin)) throw Error("Trecho do painel mudou. Confira " + begin);
  return source.slice(start, finish);
}
function build() {
  const html = read(web, "index.html");
  const panel = block(html, '<section class="categories-panel passport-panel"', "</section>") + "</section>";
  const review = block(html, '<div id="ofx-actions"', "</section>");
  const controls = block(read(web, "app.js"), "function clearOfx(", "const sheetErrors =");
  const loader = 'await import("/ofx-review.js")';
  const bank = read(web, "passport-ui.js");
  if (bank.split(loader).length !== 2) throw Error("Confira o carregamento do módulo de revisão.");
  const client = bank.replace(loader, "await Promise.resolve(globalThis.ClaraOfxReview)");
  const script = [
    '"use strict";',
    read(web, "ofx-review.js"),
    "(() => {",
    controls,
    "function loadBankPanel(Date, globalThis) {",
    client,
    "return globalThis.ClaraPassportUI; }",
    read(__dirname, "session.js"),
    "})();"
  ].join("\n");
  if (/<\/script|\b(?:fetch|import|XMLHttpRequest|WebSocket|EventSource|sendBeacon)\s*\(/i.test(script)) {
    throw Error("Verifique a autonomia do ensaio antes de gerar a página.");
  }
  const hash = createHash("sha256").update(script).digest("base64");
  const parts = {panel, review, hash, script};
  return read(__dirname, "page.html").replace(/@@(panel|review|hash|script)@@/g, (_, key) => parts[key]);
}
if (require.main === module) {
  const file = process.argv[2];
  if (process.argv.length !== 3 || !file.endsWith(".html")) throw Error("Informe um novo arquivo .html de saída.");
  fs.writeFileSync(file, build(), {encoding:"utf8", flag:"wx"});
}
module.exports = {build};
