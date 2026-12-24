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
    await page.getByRole("link", {name: "Abra o roteiro interativo para usar os bancos no celular"}).click();
    assert.equal(page.url(), setup);

    const checks = page.getByRole("checkbox");
    const total = await checks.count();
    const summary = page.getByRole("status");
    const next = page.getByRole("button", {name: "Ver próxima etapa"});
    const reset = page.getByRole("button", {name: "Limpar marcações"});
    const count = async expected => {
      assert.equal(await summary.textContent(), `${expected} de ${total} conferências marcadas`);
      assert.equal(await page.locator("input:checked").count(), expected);
      assert.equal(await page.locator("progress").evaluate(element => element.value), expected);
    };
    assert.equal(total, 12);
    assert.equal(await page.locator("form, input:not([type=checkbox]), textarea, [contenteditable]").count(), 0);
    await count(0);
    assert.equal(await reset.isDisabled(), true);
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
    await count(1);
    assert.match(await page.textContent("#next-action"), /JDK 21/);

    const popupPromise = page.waitForEvent("popup");
    await page.getByRole("link", {name: "Abrir prévia fictícia (nova guia)"}).tap();
    const popup = await popupPromise;
    await popup.getByRole("heading", {level: 1}).waitFor();
    assert.equal(popup.url(), rehearsal);
    await popup.close();
    await count(1);

    for (let index = 1; index < 5; index++) await checks.nth(index).check();
    for (const [bank, title, reading] of [["btg", "BTG", "do BTG"], ["rico", "Rico", "da Rico"], ["xp", "XP Banking", "da XP Banking"]]) {
      assert.ok((await page.textContent("#next-action")).includes(title));
      await next.click();
      assert.equal(await page.evaluate(() => document.activeElement.id), bank);
      await page.locator(`input[data-step=${bank}]`).first().check();
      assert.ok((await page.textContent("#next-action")).includes(`leitura ${reading}`));
      await page.locator(`input[data-step=${bank}]`).last().check();
    }
    await checks.last().check();
    await count(total);
    assert.match(await page.textContent("#next-action"), /marcou todas/);
    assert.equal(await next.isVisible(), false);
    await checks.nth(2).uncheck();
    await count(total - 1);
    assert.match(await page.textContent("#next-action"), /rede privada/);
    assert.equal(await next.isVisible(), true);
    assert.equal(page.url(), setup);

    await reset.click();
    await count(0);
    assert.equal(await page.evaluate(() => document.activeElement.id), "next-step");
    await checks.first().check();
    await page.reload();
    await count(0);
    await checks.first().check();
    await page.getByRole("link", {name: "Voltar ao guia do Windows", exact: true}).click();
    await page.goBack();
    await count(0);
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
