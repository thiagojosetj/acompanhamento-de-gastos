/* Run against the actual standalone file with Playwright and networking disabled. */
"use strict";
const assert = require("node:assert/strict");
const {pathToFileURL} = require("node:url");
const {chromium} = require("playwright");

async function verify(file) {
  const browser = await chromium.launch(process.platform === "win32" ? {channel:"msedge"} : {});
  const url = pathToFileURL(file).href;
  try {
    const context = await browser.newContext({offline:true, hasTouch:true, isMobile:true,
      serviceWorkers:"block", viewport:{width:360,height:800}, locale:"pt-BR"});
    const page = await context.newPage();
    page.setDefaultTimeout(5000);
    const unexpected = [];
    page.on("request", request => { if (request.url() !== url) unexpected.push("request"); });
    page.on("pageerror", error => unexpected.push(error.name));
    page.on("console", msg => { if (msg.type() === "error") unexpected.push("console"); });
    const visible = selector => page.locator(selector).waitFor();
    const contains = async (selector, value) => {
      await page.locator(selector).filter({hasText:value}).first().waitFor();
    };
    await page.goto(url);
    await contains("#passport-next-attempt", "Leitura automática prevista");
    assert.equal(await page.textContent("#reads"), "1");
    assert.equal(await page.locator("#passport-results section").count(), 3);
    for (const width of [320,360,390,768,1280]) {
      await page.setViewportSize({width,height:800});
      assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth));
    }
    await page.setViewportSize({width:320,height:720});
    await page.tap("#accounts");
    assert.equal(await page.evaluate(() => document.activeElement.id), "passport-results");
    await page.tap("#back");
    assert.equal(await page.evaluate(() => document.activeElement.id), "scenario");
    await page.tap("#passport-status");
    assert.equal(await page.textContent("#reads"), "1");
    await page.tap("#advance");
    await contains("#reads", "2");
    await contains("#passport-next-attempt", "Sem tentativa prevista");
    await page.tap("#advance");
    await contains("#passport-message", "encerrada");
    assert.equal(await page.textContent("#reads"), "2");
    for (const [key, message] of [["btg","item escolhido"],["rico","renove a autorização"],
      ["xp","Aguarde alguns minutos"],["all","Aguarde alguns minutos"]]) {
      await page.selectOption("#scenario", key);
      await contains("#passport-results .passport-warning", message);
      await contains("#passport-message", key === "all" ? "Nenhuma instituição" : "Leitura parcial");
      assert.equal(await page.locator("#passport-results button").count(), key === "all" ? 0 : 2);
    }
    await page.selectOption("#scenario", "products");
    await contains("#passport-message", "Confira os produtos no Passport");
    const sections = page.locator("#passport-results .passport-source");
    await contains("#passport-results .passport-source:first-child", "Nenhuma conta ou cartão informado");
    assert.match(await sections.nth(1).innerText(), /Nenhum movimento confirmado/);
    assert.equal(await sections.nth(2).locator("button").count(), 1);
    assert.equal(await page.locator("#passport-results button").count(), 1);
    await page.selectOption("#scenario", "ok");
    await page.locator("#passport-results button").first().tap();
    await visible("#ofx-kind-0");
    await page.selectOption("#ofx-kind-0", "EXPENSE");
    await page.check("#ofx-pending-only");
    assert.equal(await page.locator("#ofx-rows li:visible").count(), 1);
    await page.selectOption("#ofx-kind-1", "SKIP");
    await page.tap("#ofx-prepare");
    await contains("#rows", "72,90");
    assert.equal(await page.locator("#rows li").count(), 1);
    await page.locator("#passport-results button").last().tap();
    await contains("#ofx-source", "XP Banking");
    await page.tap("#withdraw");
    await contains("#passport-message", "encerrada");
    assert.equal(await page.locator("#ofx-rows li").count(), 0);
    assert.equal(await page.isVisible("#review"), false);
    assert.equal(await page.textContent("#passport-results"), "");
    await contains("#rows", "72,90");
    await page.tap("#restart");
    assert.equal(await page.locator("#rows li").count(), 0);
    assert.equal(await page.textContent("#reads"), "1");
    assert.deepEqual(unexpected, []);
    console.log("Ensaio offline aprovado em cinco larguras. Consulta, avanço, falhas, revisão e revogação conferidos.");
  } finally {
    await browser.close();
  }
}
verify(process.argv[2]).catch(error => { console.error(error.name, error.stack.match(/verify\.cjs:\d+:\d+/g)); process.exitCode=1; });
