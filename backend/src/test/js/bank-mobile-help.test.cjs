const test = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");

const html = fs.readFileSync(path.join(__dirname, "../../main/resources/static/index.html"), "utf8");

function guide(id) {
  const start = html.indexOf(`<details id="${id}"`);
  assert.ok(start >= 0);
  const end = html.indexOf("</details>", start);
  assert.ok(end > start);
  const content = html.slice(start, end);
  assert.match(content, /^<details [^>]*>\s*<summary>[^<]+<\/summary>/);
  assert.doesNotMatch(content, /\sopen\b|<(?:input|form|button|script|a)\b|\son\w+=/i);
  assert.match(content, /chaves do Passport somente na janela do iniciador no PC/);
  assert.match(content, /HTTPS.*certificado.*Pare se houver alerta/);
  return content;
}

test("a ajuda antes de entrar distingue a prévia do roteiro e fica fora do formulário", () => {
  const login = guide("bank-mobile-login-help");
  assert.ok(html.indexOf(login) > html.indexOf("</form>"));
  assert.ok(html.indexOf(login) < html.indexOf('id="app-view"'));
  assert.match(login, /offline.*Testar-Bancos\.html.*fictícios.*Configurar-Celular\.html/);
});

test("o painel separa o ensaio privado da consulta pessoal pelo celular", () => {
  const panel = guide("bank-mobile-help");
  assert.ok(html.indexOf(panel) > html.indexOf('id="app-view"'));
  assert.match(panel, /Abrir-Celular\.cmd.*Abrir-Bancos\.cmd.*só no PC/);
  assert.match(panel, /perfil separado.*dados fictícios.*perfil pessoal.*recuperação em destino novo.*Abrir-Bancos-Celular\.cmd.*Autorize separadamente/s);
});
