/* Exercise the actual package pages offline with an isolated browser profile. */
"use strict";
const assert = require("node:assert/strict");
const {execFileSync} = require("node:child_process");
const {copyFileSync, mkdtempSync, rmSync} = require("node:fs");
const {tmpdir} = require("node:os");
const {join} = require("node:path");
const {pathToFileURL} = require("node:url");
const {chromium} = require("playwright");

async function verify(folder) {
  const start = pathToFileURL(join(folder, "00-Comece-aqui.html")).href;
  const setup = pathToFileURL(join(folder, "Configurar-Celular.html")).href;
  const rehearsal = pathToFileURL(join(folder, "Testar-Bancos.html")).href;
  const browser = await chromium.launch(process.platform === "win32" ? {channel: "msedge"} : {});
  try {
    const context = await browser.newContext({offline: true, serviceWorkers: "block", hasTouch: true,
      viewport: {width: 320, height: 720}, locale: "pt-BR"});
    const errors = [];
    context.on("request", request => {
      if (![start, setup, rehearsal].includes(request.url())) errors.push("requisição inesperada");
    });
    // Fail immediately if the checklist ever tries to persist a value or start a background request.
    await context.addInitScript(url => {
      if (location.href !== url) return;
      const blocked = () => { throw Error("Roteiro tentou usar rede ou armazenamento"); };
      for (const method of ["getItem", "setItem", "removeItem", "clear"]) Storage.prototype[method] = blocked;
      Object.defineProperty(window, "indexedDB", {get: blocked});
      Object.defineProperty(window, "caches", {get: blocked});
      Object.defineProperty(document, "cookie", {get: blocked, set: blocked});
      window.fetch = blocked;
      window.XMLHttpRequest = blocked;
    }, setup);
    const page = await context.newPage();
    page.setDefaultTimeout(5000);
    page.on("pageerror", error => errors.push(error.message));
    page.on("console", message => { if (message.type() === "error") errors.push(message.type()); });
    await page.goto(start);
    assert.match(await page.locator("body").textContent(),
      /consulte o lançamento fictício.*Volte ao perfil pessoal.*recuperação em destino novo.*original intacto.*Abrir-Bancos-Celular\.cmd.*certificado antes do login/s);
    await page.getByRole("link", {name: "Abra o roteiro interativo para usar os bancos no celular"}).click();
    assert.equal(page.url(), setup);

    const checks = page.locator("input[data-step]");
    const choices = page.locator("input[data-bank]");
    const personal = page.locator('input[data-step="pessoal"]');
    const bankChecks = page.locator(".bank input[data-step]");
    const combined = page.locator('input[data-step="combinado"]');
    const summary = page.getByRole("status");
    const next = page.getByRole("button", {name: "Ver próxima etapa"});
    const reset = page.getByRole("button", {name: "Limpar marcações"});
    const count = async (expected, total, selected = 0) => {
      const scope = selected ? "" : " de preparação";
      assert.equal(await summary.textContent(), `${expected} de ${total} conferências${scope} marcadas`);
      assert.equal(await page.locator("input[data-step]:checked").count(), expected);
      assert.equal(await page.locator("input[data-bank]:checked").count(), selected);
      assert.equal(await page.locator("progress").evaluate(element => element.value), expected);
      assert.equal(await page.locator("progress").evaluate(element => element.max), total);
    };
    assert.equal(await checks.count(), 14);
    assert.equal(await choices.count(), 3);
    assert.equal(await page.locator("form, input:not([type=checkbox]), textarea, [contenteditable]").count(), 0);
    await count(0, 6);
    assert.equal(await reset.isDisabled(), true);
    assert.equal(await personal.isDisabled(), true);
    assert.equal(await combined.isDisabled(), true);
    for (const width of [320, 360, 390, 768, 1280]) {
      await page.setViewportSize({width, height: 800});
      assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), `${width} px`);
    }

    await page.setViewportSize({width: 320, height: 720});
    await next.focus();
    await page.keyboard.press("Enter");
    assert.equal(await page.evaluate(() => document.activeElement.id), "ensaio");
    await page.keyboard.press("Tab");
    assert.equal(await page.evaluate(() => document.activeElement.textContent.trim()), "Abrir prévia fictícia (nova guia)");
    await page.keyboard.press("Tab");
    await page.keyboard.press("Space");
    await count(1, 6);
    assert.match(await page.textContent("#next-action"), /JDK 21/);

    const popupPromise = page.waitForEvent("popup");
    await page.getByRole("link", {name: "Abrir prévia fictícia (nova guia)"}).tap();
    const popup = await popupPromise;
    await popup.getByRole("heading", {level: 1}).waitFor();
    assert.equal(popup.url(), rehearsal);
    await popup.close();
    await count(1, 6);

    for (let index = 1; index < 5; index++) await checks.nth(index).check();
    await count(5, 6);
    assert.match(await page.textContent("#next-action"), /Saia no telefone/);
    await next.click();
    assert.equal(await page.evaluate(() => document.activeElement.id), "encerrar");
    await page.locator('input[data-step="encerrar"]').check();
    await count(6, 6);
    assert.match(await page.textContent("#next-action"), /Escolha pelo menos um banco/);
    assert.equal(await combined.isDisabled(), true);
    await next.click();
    assert.equal(await page.evaluate(() => document.activeElement.id), "banks-title");
    assert.match(await page.locator('#acesso + p').textContent(), /exclusivamente dados fictícios/);
    assert.match(await page.locator('#acesso + p').textContent(), /perfil separado de testes/);
    assert.match(await page.locator('#acesso').locator('..').textContent(), /certificado.*login.*lançamento fictício/s);
    assert.match(await page.locator('#encerrar').locator('..').textContent(), /Sair.*tela de login.*Enter.*nova janela privada.*indisponível.*captura offline/s);
    assert.match(await page.getByText("Verificar-Bancos.cmd", {exact: true}).locator("..").textContent(), /Opcional/);

    const banks = [["btg", "BTG", "do BTG"], ["rico", "Rico", "da Rico"], ["xp", "XP Banking", "da XP Banking"]];
    for (const [index, [bank, title, reading]] of banks.entries()) {
      await page.locator(`input[data-bank=${bank}]`).check();
      assert.equal(await combined.isDisabled(), true);
      if (index === 0) {
        await count(6, 10, 1);
        assert.equal(await page.locator(".bank input[data-step]:enabled").count(), 0);
        assert.match(await page.textContent("#next-action"), /perfil pessoal.*recuperação/);
        await next.click();
        assert.equal(await page.evaluate(() => document.activeElement.id), "pessoal");
        await personal.check();
      }
      await count(7 + index * 2, 10 + index * 2, index + 1);
      assert.ok((await page.textContent("#next-action")).includes(title));
      await next.click();
      assert.equal(await page.evaluate(() => document.activeElement.id), bank);
      await page.locator(`input[data-step=${bank}]`).first().check();
      assert.ok((await page.textContent("#next-action")).includes(`leitura ${reading}`));
      await page.locator(`input[data-step=${bank}]`).last().check();
      assert.equal(await combined.isEnabled(), true);
      await next.click();
      assert.equal(await page.evaluate(() => document.activeElement.id), "combinado");
      await combined.check();
      await count(10 + index * 2, 10 + index * 2, index + 1);
      assert.match(await page.textContent("#next-action"), /marcou todas/);
      assert.equal(await next.isVisible(), false);
    }
    await page.locator('input[data-bank=rico]').uncheck();
    await count(11, 12, 2);
    assert.equal(await page.locator('input[data-step=rico]:checked').count(), 0);
    assert.equal(await combined.isChecked(), false);
    await page.locator('input[data-bank=rico]').check();
    assert.equal(await combined.isDisabled(), true);
    await personal.uncheck();
    await count(6, 14, 3);
    assert.equal(await page.locator(".bank input[data-step]:enabled").count(), 0);
    await personal.check();
    await bankChecks.first().check();
    await checks.nth(2).uncheck();
    await count(5, 14, 3);
    assert.equal(await personal.isDisabled(), true);
    assert.equal(await bankChecks.first().isDisabled(), true);
    assert.match(await page.textContent("#next-action"), /rede privada/);
    assert.equal(await next.isVisible(), true);
    assert.equal(page.url(), setup);

    await reset.click();
    await count(0, 6);
    assert.equal(await page.evaluate(() => document.activeElement.id), "next-step");
    await checks.first().check();
    await choices.first().check();
    await page.reload();
    await count(0, 6);
    await checks.first().check();
    await page.getByRole("link", {name: "Voltar ao guia do Windows", exact: true}).click();
    await page.goBack();
    await count(0, 6);
    assert.deepEqual(errors, []);
    console.log("Roteiro offline aprovado. Checklist, recomendações, prévia, navegação por teclado, recarga e cinco larguras conferidos.");
  } finally {
    await browser.close();
  }
}

async function run() {
  const folder = mkdtempSync(join(tmpdir(), "clara-roteiro-"));
  try {
    for (const name of ["00-Comece-aqui.html", "Configurar-Celular.html"]) copyFileSync(join(__dirname, name), join(folder, name));
    execFileSync(process.execPath, [join(__dirname, "../review/banks/build.cjs"), join(folder, "Testar-Bancos.html")]);
    await verify(folder);
  } finally {
    rmSync(folder, {recursive: true, force: true});
  }
}

run().catch(error => { console.error(error); process.exitCode = 1; });
