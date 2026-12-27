"use strict";

const assert = require("node:assert/strict");
const { readFileSync } = require("node:fs");
const { join } = require("node:path");
const { chromium } = require("playwright");

const { port, password } = JSON.parse(readFileSync(0, "utf8"));
assert.ok(Number.isInteger(port) && port > 0 && port < 65536);
assert.ok(typeof password === "string" && password.length > 30);
const host = "http://127.0.0.1:" + port;

function example() {
  const guide = readFileSync(join(__dirname, "../../README.md"), "utf8").replace(/\r\n/g, "\n");
  const csv = guide.match(/^```csv\n([\s\S]+?)\n```$/m);
  assert.ok(csv);
  assert.equal(csv[1].split("\n").length, 6);
  return csv[1];
}

async function selectMonth(page, value) {
  await page.locator("#month").evaluate((field, month) => {
    field.value = month;
    field.dispatchEvent(new Event("input", { bubbles: true }));
    field.dispatchEvent(new Event("change", { bubbles: true }));
  }, value);
}

async function expectText(page, selector, text) {
  await page.waitForFunction(([key, expected]) => {
    const node = document.querySelector(key);
    return node?.textContent.replace(/\s/g, " ").includes(expected);
  }, [selector, text]);
}

async function expectValue(page, selector, expected) {
  await page.waitForFunction(([key, text]) =>
    document.querySelector(key)?.textContent.trim().replace(/\s/g, " ") === text, [selector, expected]);
}

async function checkWidth(page) {
  assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth));
}

async function checkRetypedEntry(page) {
  const other = await page.context().newPage();
  const errors = [];
  other.setDefaultTimeout(15000);
  other.on("pageerror", error => errors.push(error.name));
  other.on("response", response => { if (response.status() >= 500) errors.push(response.status()); });
  const endpoint = host + "/api/transactions";
  let submissions = 0, stored, key;
  const count = request => {
    if (request.method() === "POST" && request.url() === endpoint) submissions++;
  };
  page.context().on("request", count);
  try {
    await page.route(endpoint, async route => {
      key = await route.request().headerValue("Idempotency-Key");
      const response = await route.fetch({ maxRedirects: 0 });
      stored = response.status();
      await route.abort();
    }, { times: 1 });
    const description = "Marcador de ensaio";
    await page.fill("#date", "2026-11-14");
    await page.fill("#description", description);
    await page.fill("#amount", "1,00");
    await page.click("#submit-entry");
    await expectText(page, "#form-message", "Resultado não confirmado");
    assert.equal(stored, 201);
    assert.ok(key);
    const receipt = host + "/api/ledger-operations/" + key;
    const [observed] = await Promise.all([other.waitForResponse(receipt), other.goto(host)]);
    assert.equal(observed.status(), 200);
    await expectText(page, "#form-message", "outra aba");
    await page.fill("#amount", "1,0");
    await page.fill("#amount", "1,00");
    const [confirmed] = await Promise.all([page.waitForResponse(receipt), page.click("#refresh-month")]);
    assert.equal(confirmed.status(), 200);
    await expectText(page, "#form-message", "Operação anterior confirmada");
    await expectValue(page, "#expenses", "R$ 47,50");
    assert.equal(await page.inputValue("#description"), description);
    assert.equal(await page.inputValue("#amount"), "1,00");
    assert.equal(await page.inputValue("#date"), "2026-11-14");
    await expectValue(page, "#cancel-edit", "Descartar rascunho");
    await page.click("#cancel-edit");
    assert.equal(await page.inputValue("#amount"), "");
    assert.equal(submissions, 1);
    assert.deepEqual(errors, []);
    await checkWidth(page);
  } finally {
    page.context().off("request", count);
    await other.close();
  }
}

async function checkNewEntryDraft(page) {
  await page.setViewportSize({ width: 320, height: 840 });
  const edit = page.getByRole("button", { name: "Editar Caderno", exact: true });
  const draft = { description: "Rascunho fictício", amount: "12,", kind: "INCOME", date: "2026-06-23" };
  for (const [id, value] of Object.entries(draft)) {
    if (id === "kind") await page.selectOption("#kind", value);
    else await page.fill("#" + id, value);
  }
  const home = page.getByRole("link", { name: "Clara, início", exact: true });
  await home.click();
  await expectValue(page, "#entry-shortcut", "Continuar rascunho");
  await page.click("#entry-shortcut");
  assert.equal(await page.evaluate(() => document.activeElement.id), "description");
  await edit.click();
  await expectText(page, "#form-message", "rascunho");
  for (const [id, value] of Object.entries(draft)) assert.equal(await page.inputValue("#" + id), value);
  await expectValue(page, "#cancel-edit", "Descartar rascunho");
  await checkWidth(page);
  await page.click("#cancel-edit");
  assert.ok(await page.isHidden("#cancel-edit"));
  assert.equal(await page.inputValue("#description"), "");
  assert.equal(await page.inputValue("#amount"), "");
  assert.equal(await page.inputValue("#kind"), "EXPENSE");
  await edit.click();
  assert.equal(await page.inputValue("#description"), "Caderno");
  await home.click();
  await expectValue(page, "#entry-shortcut", "Continuar edição");
  await page.click("#entry-shortcut");
  assert.equal(await page.inputValue("#description"), "Caderno");
  await expectValue(page, "#cancel-edit", "Cancelar edição");
  await page.click("#cancel-edit");
  await expectValue(page, "#entry-shortcut", "Adicionar lançamento");
  assert.equal(await page.locator("#transaction-list > li").count(), 5);
  await expectValue(page, "#expenses", "R$ 47,50");
}

async function checkAccounts(page, expected) {
  const amounts = await page.locator("#account-report-list > li").evaluateAll(items =>
    items.map(row => [row.querySelector("span").textContent, row.querySelector("strong").textContent]));
  assert.equal(amounts.length, Object.keys(expected).length);
  assert.deepEqual(Object.fromEntries(amounts), expected);
}

async function checkSectionRequests(context) {
  const page = await context.newPage();
  const counts = {refunds: 0, transfers: 0};
  page.on("request", request => {
    const path = new URL(request.url()).pathname;
    if (path === "/api/refunds/candidates") counts.refunds++;
    if (path === "/api/transfers") counts.transfers++;
  });
  try {
    await page.goto(host);
    await expectText(page, "#expenses", "R$");
    await expectText(page, "#refund-status", "ao se aproximar");
    await expectText(page, "#transfer-status", "ao se aproximar");
    assert.deepEqual(counts, {refunds: 0, transfers: 0});

    await page.locator("#refund-heading").scrollIntoViewIfNeeded();
    await page.waitForSelector("#refund-original option", {state: "attached"});
    assert.deepEqual(counts, {refunds: 1, transfers: 0});
    await page.locator("#transfer-heading").evaluate(node => node.focus({preventScroll: true}));
    await page.waitForSelector("#transfer-first option", {state: "attached"});
    await page.locator("#transfer-heading").scrollIntoViewIfNeeded();
    await page.focus("#refund-heading");
    await page.focus("#transfer-heading");
    assert.deepEqual(counts, {refunds: 1, transfers: 1});
  } finally {
    await page.close();
  }
}

async function checkSandbox(page) {
  await page.setViewportSize({width: 320, height: 850});
  await page.click("#sandbox-status");
  await expectText(page, "#sandbox-mode", "Demonstração local");
  assert.ok(await page.isHidden("#sandbox-query"));
  await page.click("#sandbox-consent");
  await page.click("#sandbox-query");
  await expectText(page, "#sandbox-results", "47,50");
  await expectText(page, "#sandbox-results", "Pendente");
  await expectText(page, "#sandbox-results", "R$ 0,00");
  await expectText(page, "#sandbox-results", "não informado");
  assert.equal(await page.locator(".sandbox-account").count(), 2);
  await expectText(page, ".sandbox-account:nth-child(2)", "Conta bancária");
  await expectText(page, ".sandbox-account:nth-child(2)", "Crédito");
  await expectText(page, ".sandbox-account:nth-child(3)", "Cartão de crédito");
  await expectText(page, ".sandbox-account:nth-child(3)", "Débito · Pendente");
  await expectText(page, ".sandbox-account:nth-child(3)", "Tipo de movimento não informado");
  await expectText(page, "#sandbox-message", "Somente leitura até");
  await checkWidth(page);
  await page.route("**/api/sandbox/query", route => route.fulfill({json: {
    mode: "DEMO", lastUpdatedAt: "2026-06-30T12:00:00Z",
    accounts: [{number: 1, type: null, balanceMinor: null, currency: null, movements: []}]
  }}));
  try {
    await page.click("#sandbox-query");
    await expectText(page, "#sandbox-results", "Conta de tipo não informado");
  } finally {
    await page.unroute("**/api/sandbox/query");
  }
  await page.route("**/api/sandbox/query", route => route.fulfill({status: 409}));
  try {
    await page.click("#sandbox-query");
    await expectText(page, "#sandbox-message", "Consulta indisponível");
    await expectText(page, "#sandbox-message", "Verifique a autorização");
    assert.ok(await page.isVisible("#sandbox-revoke"));
    assert.equal(await page.textContent("#sandbox-results"), "");
  } finally {
    await page.unroute("**/api/sandbox/query");
  }
  await page.click("#sandbox-revoke");
  await expectText(page, "#sandbox-message", "revogada");
  assert.equal(await page.textContent("#sandbox-results"), "");
  assert.ok(await page.isHidden("#sandbox-query"));
  await page.click("#sandbox-consent");
  await page.route("**/api/sandbox/query", route => route.fulfill({status: 403}));
  try {
    await page.click("#sandbox-query");
    await expectText(page, "#sandbox-message", "Leitura não autorizada");
    assert.ok(await page.isHidden("#sandbox-query"));
  } finally {
    await page.unroute("**/api/sandbox/query");
  }
  await page.click("#sandbox-status");
  await page.click("#sandbox-query");
  await expectText(page, "#sandbox-results", "47,50");
  // Exercise the persisted history events deterministically even when automation disables BFCache.
  await page.evaluate(() => {
    window.dispatchEvent(new PageTransitionEvent("pagehide", {persisted: true}));
    if (!document.documentElement.hidden) throw Error("Painel exposto ao suspender.");
    window.dispatchEvent(new PageTransitionEvent("pageshow", {persisted: true}));
  });
  await page.waitForSelector("#expenses");
  await expectText(page, "#sandbox-results", "47,50");
  const other = await page.context().newPage();
  const historyPage = await page.context().newPage();
  const historyErrors = [];
  historyPage.on("pageerror", error => historyErrors.push(error.name));
  try {
    await historyPage.addInitScript(() => {
      window.addEventListener("pageshow", event => {
        window.testHistory = !event.persisted ? "reload" : document.documentElement.hidden ? "guarded" : "exposed";
      }, true);
    });
    await historyPage.goto(host);
    await expectText(historyPage, "#expenses", "R$");
    await historyPage.goto(host + "/bolso.html");
    await returnToLedger(historyPage, "#app-view");
    await expectText(historyPage, "#expenses", "R$");
    await historyPage.goto(host + "/bolso.html");
    await other.addInitScript(() => {
      Object.defineProperty(window, "BroadcastChannel", {value: undefined});
    });
    await other.goto(host);
    await expectText(other, "#expenses", "R$");
    await other.click("#logout");
    await other.waitForSelector("#username");
    await page.waitForSelector("#username");
    assert.equal(await page.textContent("#sandbox-results"), "");
    await returnToLedger(historyPage, "#login-view");
    assert.ok(await historyPage.isHidden("#app-view"));
    assert.equal(await historyPage.locator("#transaction-list > li").count(), 0);
    assert.deepEqual(historyErrors, []);

    // Reverse the direction: only the receiving tab lacks BroadcastChannel.
    await page.fill("#username", "qa-ui");
    await page.fill("#password", password);
    await page.press("#password", "Enter");
    await expectText(page, "#expenses", "R$");
    await other.reload();
    await expectText(other, "#expenses", "R$");
    await page.click("#logout");
    await page.waitForSelector("#username");
    await other.waitForSelector("#username");
    assert.equal(await other.textContent("#expenses"), "—");
  } finally {
    await historyPage.close();
    await other.close();
  }
  await page.fill("#username", "qa-ui");
  await page.fill("#password", password);
  await page.press("#password", "Enter");
  await expectText(page, "#expenses", "R$");
}

async function returnToLedger(page, target) {
  await page.evaluate(() => history.back());
  await page.waitForURL(host + "/", {waitUntil: "commit"});
  await page.waitForSelector(target);
  const mode = await page.evaluate(() => window.testHistory);
  assert.ok(mode === "reload" || mode === "guarded");
  console.log("Histórico do painel conferido com " + (mode === "guarded" ? "restauração nativa." : "recarga."));
}

async function checkMobileNavigation(page) {
  const viewport = page.viewportSize();
  await page.setViewportSize({width: 390, height: 844});
  try {
    const nav = page.locator("#mobile-nav");
    await nav.waitFor({state:"visible"});
    for (const width of [320, 360, 390]) {
      await page.setViewportSize({width, height: 740});
      await page.evaluate(() => window.scrollTo({top:0, behavior:"instant"}));
      const bar = await nav.boundingBox();
      for (const id of ["expenses", "income", "month", "entry-shortcut"]) {
        const box = await page.locator("#" + id).boundingBox();
        assert.ok(box && box.y >= 0 && box.y + box.height < bar.y, id + " must be visible on first screen");
      }
      await checkWidth(page);
    }
    assert.equal(await nav.locator("a").count(), 5);
    await nav.locator('[data-mobile-destination="mais"]').click();
    assert.equal(await page.locator("#more-sections").evaluate(el => el.open), true);
    await nav.locator('[data-mobile-destination="adicionar"]').click();
    assert.equal(await page.locator("#description").evaluate(el => el === document.activeElement), true);
    assert.equal(await nav.isVisible(), false);
    await page.locator("#description").blur();
    await nav.waitFor({state:"visible"});
    await nav.locator('[data-mobile-destination="lancamentos"]').click();
    assert.equal(await page.locator("#transactions-heading").evaluate(el => el === document.activeElement), true);
    await nav.locator('[data-mobile-destination="extrato"]').click();
    assert.equal(await page.locator("#ofx-heading").evaluate(el => el === document.activeElement), true);
    await nav.locator('[data-mobile-destination="inicio"]').click();
    assert.equal(await page.locator("#overview-heading").evaluate(el => el === document.activeElement), true);
  } finally {
    if (viewport) await page.setViewportSize(viewport);
  }
}

async function checkFilters(page) {
  await checkMobileNavigation(page);
  const rows = page.locator("#transaction-list > li");
  await selectMonth(page, "2025-12");
  await expectValue(page, "#expenses", "R$ 75,00");
  await expectValue(page, "#income", "R$ 100,00");
  await checkAccounts(page, {
    "Conta · Principal fictícia": "R$ 45,00",
    "Carteira · Dinheiro fictício": "R$ 20,00",
    "Sem conta informada": "R$ 10,00",
  });
  await expectText(page, "#balance-coverage", "1 de 2");
  await page.getByRole("button", {name: "Informar saldo de Principal fictícia", exact: true}).click();
  await expectValue(page, "#balance-account-name", "Principal fictícia");
  assert.equal(await page.evaluate(() => document.activeElement.id), "balance-amount");
  assert.equal(await page.inputValue("#balance-amount"), "0,00");
  await page.fill("#balance-amount", "25,90");
  await page.click("#balance-sign");
  await page.fill("#balance-date", "");
  await page.click("#balance-submit");
  assert.equal(await page.inputValue("#balance-amount"), "-25,90");
  await page.getByRole("button", {name: "Informar saldo de Dinheiro fictício", exact: true}).click();
  await expectText(page, "#balance-message", "Conclua ou descarte");
  assert.equal(await page.inputValue("#balance-amount"), "-25,90");
  const balanceViewport = page.viewportSize();
  await page.setViewportSize({ width: 320, height: balanceViewport.height });
  await checkWidth(page);
  await page.setViewportSize(balanceViewport);
  await page.click("#balance-cancel");
  assert.ok(await page.isHidden("#balance-form"));
  assert.equal(await page.evaluate(() => document.activeElement.id), "accounts-heading");
  const accountButton = page.getByRole("button", {name: "Informar saldo de Principal fictícia", exact: true});
  await accountButton.click();
  await page.fill("#balance-amount", "25,90");
  await page.click("#balance-sign");
  await page.fill("#balance-date", "2025-12-04");
  await page.click("#balance-submit");
  await page.locator("#balance-form").waitFor({state: "hidden"});
  await page.getByText("Saldo informado manualmente em 04/12/2025", {exact: false}).first().waitFor();
  await accountButton.click();
  assert.equal(await page.inputValue("#balance-amount"), "-25,90");
  assert.equal(await page.inputValue("#balance-date"), "2025-12-04");
  await page.click("#balance-cancel");
  await expectText(page, "#due-count", "2 faturas");
  await expectText(page, "#due-detail", "06/12/2025");
  await expectText(page, "#due-detail", "1 sem valor");
  await expectText(page, "#invoice-due-summary", "R$ 0,00 · 1 de 2 faturas com valor · soma parcial");
  await expectText(page, "#budget-list", "Acima do limite em R$ 5,00");
  await expectValue(page, "#budget-alert-summary", "Categorias: 1 acima do limite · 0 no limite · Excesso total R$ 5,00");
  await page.click("#budget-alert-above");
  assert.equal(await page.locator("#budget-filter-above").getAttribute("aria-pressed"), "true");
  assert.equal(await page.locator("#budget-filter-above").evaluate(button => button === document.activeElement), true);
  assert.ok(await page.isHidden("#budget-alert-at"));
  await page.click("#budget-filter-all");
  const viewport = page.viewportSize();
  await page.setViewportSize({ width: 320, height: viewport.height });
  await checkWidth(page);
  await page.setViewportSize(viewport);
  await page.waitForFunction(() => document.querySelector("#filter-category").options.length === 8);
  const labels = await page.locator("#filter-category option").allTextContents();
  assert.equal(labels.length, new Set(labels).size);
  assert.ok(labels.includes('Subcategoria · "Materiais" em "Casa / Obras"'));
  assert.ok(labels.includes('Subcategoria · "Obras / Materiais" em "Casa"'));
  assert.equal(await rows.count(), 5);
  assert.doesNotMatch(await page.locator("#transaction-list").innerText(), /Invisível/);
  await checkWidth(page);
  await page.focus("#previous-month");
  await page.keyboard.press("Tab");
  const visible = await page.locator("#month").evaluate(field => {
    const style = getComputedStyle(field);
    return document.activeElement === field && style.outlineStyle !== "none" && parseFloat(style.outlineWidth) >= 2;
  });
  assert.ok(visible);

  await page.selectOption("#filter-kind", "EXPENSE");
  assert.equal(await rows.count(), 2);
  await expectValue(page, "#filter-spending", "R$ 55,00");
  await expectValue(page, "#filter-income", "—");
  await checkWidth(page);
  await page.selectOption("#filter-category", "20000000-0000-0000-0000-000000000001");
  assert.equal(await rows.count(), 1);
  await page.click("#clear-filters");
  await page.selectOption("#filter-category", "none");
  assert.equal(await rows.count(), 4);
  await page.click("#clear-filters");
  await page.selectOption("#filter-account", "10000000-0000-0000-0000-000000000002");
  assert.equal(await rows.count(), 1);
  assert.match(await rows.first().innerText(), /Bilhete/);
  await page.click("#clear-filters");
  const coffee = await rows.filter({hasText: "Café"}).elementHandle();
  await page.fill("#search-transactions", "cafe");
  assert.equal(await rows.count(), 1);
  assert.ok(await coffee.evaluate(row => row === document.querySelector("#transaction-list > li")));
  await coffee.dispose();
  await page.selectOption("#filter-kind", "EXPENSE");
  await page.selectOption("#filter-account", "10000000-0000-0000-0000-000000000001");
  await page.selectOption("#filter-category", "20000000-0000-0000-0000-000000000001");
  assert.equal(await rows.count(), 1);
  assert.match(await rows.first().innerText(), /Café/);
  await expectValue(page, "#filter-spending", "R$ 45,00");
  await expectValue(page, "#expenses", "R$ 75,00");
  const account = await page.inputValue("#filter-account");
  await page.route(host + "/api/accounts", route => route.abort("failed"), {times: 1});
  await page.click("#refresh-month");
  await expectText(page, "#filter-account", "filtro suspenso");
  await expectText(page, "#filter-note", "suspensos");
  assert.ok(await page.isDisabled("#filter-account"));
  assert.ok(await rows.first().locator("select").nth(1).isDisabled());
  await expectValue(page, "#filter-spending", "R$ 45,00");
  await page.click("#refresh-month");
  await page.waitForFunction(id => document.querySelector("#filter-account").value === id, account);
  assert.ok(await rows.first().locator("select").nth(1).isEnabled());
  await expectValue(page, "#filter-spending", "R$ 45,00");
  await page.route(host + "/api/accounts", route => route.abort("failed"), {times: 1});
  await page.click("#refresh-month");
  await expectText(page, "#filter-account", "filtro suspenso");
  await page.click("#clear-filters");
  await expectValue(page, "#filter-account", "Contas indisponíveis");
  await page.click("#refresh-month");
  await page.waitForFunction(() => ["account", "category"].every(type => !document.querySelector("#filter-" + type).disabled));
  assert.equal(await page.inputValue("#filter-account"), "");
  assert.ok(await page.isHidden("#filter-summary"));
  assert.equal(await rows.count(), 5);
  await page.selectOption("#filter-account", "none");
  await page.selectOption("#filter-category", "none");
  assert.equal(await rows.count(), 3);
  await expectValue(page, "#filter-spending", "R$ 10,00");
  await expectValue(page, "#filter-income", "R$ 100,00");
}

async function checkCategoryReceipt(page) {
  const submit = page.getByRole("button", { name: "Adicionar categoria", exact: true });
  let stored;
  await page.route(host + "/api/ledger-operations/*/category", async route => {
    const response = await route.fetch({ maxRedirects: 0 });
    stored = response.status();
    await route.abort();
  }, { times: 1 });
  await page.fill("#category-name", "Passagens fictícias");
  await submit.click();
  await expectText(page, "#category-message", "Resultado não confirmado");
  assert.equal(stored, 204);
  await page.fill("#category-name", "Livros fictícios");
  await page.click("#refresh-month");
  await expectText(page, "#category-list", "Passagens fictícias");
  await expectText(page, "#category-message", "rascunho");
  assert.equal(await page.inputValue("#category-name"), "Livros fictícios");
  assert.ok(await page.isHidden("#ledger-cancel-pending"));
  await page.fill("#category-name", "Passagens fictícias ");
  await submit.click();
  await expectText(page, "#category-message", "já cadastrada");
  assert.equal(await page.inputValue("#category-name"), "Passagens fictícias ");
  await page.fill("#category-name", "Livros fictícios");
  await submit.click();
  await expectText(page, "#category-list", "Livros fictícios");
  assert.equal(await page.inputValue("#category-name"), "");
  for (const name of ["Passagens fictícias", "Livros fictícios"]) {
    assert.equal(await page.locator("#category-list > li").locator("span").filter({ hasText: name }).count(), 1);
  }
  await checkWidth(page);
}

async function checkTransferPaging(page) {
  const first = "31000000-0000-4000-8000-000000000201";
  const second = "31000000-0000-4000-8000-000000000001";
  await page.focus("#transfer-heading");
  await page.selectOption("#transfer-first", first);
  let release;
  const hold = new Promise(resolve => { release = resolve; });
  await page.route("**/api/transfers?candidateOffset=200&linkOffset=0", async route => {
    await hold;
    await route.continue();
  }, {times: 1});
  try {
    await page.click("#transfer-candidates-next");
    assert.ok(await page.isDisabled("#transfer-first"));
    assert.ok(await page.isDisabled("#transfer-second"));
    assert.ok(await page.isDisabled("#transfer-link"));
  } finally {
    release();
  }
  await page.selectOption("#transfer-second", second);
  assert.equal(await page.inputValue("#transfer-first"), first);
  await page.click("#transfer-link");
  const link = page.locator("#transfer-list > li").filter({hasText: first});
  await link.waitFor();
  assert.match(await link.innerText(), /Transferência fictícia 1 /);
  assert.match(await link.innerText(), /R\$\s63,20/);
  await link.getByRole("button", {name:"Desfazer vínculo"}).click();
  await page.waitForFunction(() => document.querySelector("#transfer-list").childElementCount === 0
    && !document.querySelector("#transfer-candidates-next").disabled);
  await page.selectOption("#transfer-first", first);
  await checkWidth(page);
}

async function checkTransition(page) {
  let release;
  const hold = new Promise(resolve => { release = resolve; });
  await page.route(host + "/api/accounts", async route => {
    await hold;
    await route.continue();
  }, { times: 1 });
  const account = page.locator("#transaction-list > li select").nth(1);
  try {
    await page.click("#next-month");
    await expectValue(page, "#expenses", "- R$ 29,00");
    assert.ok(await page.isDisabled("#filter-account"));
    assert.ok(await account.isDisabled());
  } finally {
    release();
  }
  await page.waitForFunction(() => !document.querySelector("#filter-account").disabled);
  assert.ok(await account.isEnabled());
  await checkAccounts(page, {
    "Conta · Principal fictícia": "- R$ 30,00",
    "Sem conta informada": "R$ 1,00",
  });
  assert.equal(await page.inputValue("#filter-account"), "");
  assert.equal(await page.locator("#transaction-list > li").count(), 1);
  await expectText(page, "#due-count", "Nenhuma");
  await expectText(page, "#invoice-due-summary", "Sem faturas registradas para somar.");
  await page.click("#evolution-3");
  await expectValue(page, "#evolution-expenses", "R$ 46,00");
  await expectValue(page, "#evolution-income", "R$ 100,00");
  assert.equal(await page.locator("#evolution-list > li").count(), 3);
  assert.equal(await page.locator("#evolution-list .evolution-absent").count(), 1);
  assert.equal(await page.locator("#evolution-list > li").first().locator(".evolution-comparison").count(), 0);
  await expectText(page, "#evolution-list > li:nth-child(2) .evolution-comparison", "Comparação indisponível");
  await expectValue(page, "#evolution-list > li:nth-child(3) .evolution-comparison", "R$ 104,00 a menos que no mês anterior.");
  await checkWidth(page);
  await page.setViewportSize({ width: 1280, height: 900 });
  await checkWidth(page);
}

async function checkEntryReceipt(page) {
  const edit = name => page.getByRole("button", { name: "Editar " + name, exact: true });
  let stored;
  await edit("Feira").click();
  await page.fill("#description", "Feira semanal");
  await page.route(host + "/api/ledger-operations/*", async route => {
    const response = await route.fetch({ maxRedirects: 0 });
    stored = response.status();
    await route.abort();
  }, { times: 1 });
  await page.click("#submit-entry");
  await expectText(page, "#form-message", "Resultado não confirmado");
  assert.equal(stored, 204);
  await page.fill("#description", "Feira de sábado");
  await page.click("#refresh-month");
  await edit("Feira semanal").waitFor();
  assert.equal(await page.inputValue("#description"), "Feira de sábado");
  await edit("Feira semanal").click();
  await expectText(page, "#form-message", "cancele a edição");
  assert.equal(await page.inputValue("#description"), "Feira de sábado");
  await page.click("#submit-entry");
  await edit("Feira de sábado").waitFor();
  assert.equal(await page.inputValue("#description"), "");
  assert.ok(await page.isHidden("#cancel-edit"));
  assert.equal(await page.locator("#transaction-list > li").count(), 5);
  await expectValue(page, "#expenses", "R$ 47,50");
  await checkWidth(page);
}

async function checkBudgetRejection(page, uncertain) {
  const operations = host + "/api/ledger-operations/*/";
  const reject = route => route.fulfill({ status: 409 });
  await page.route(operations + "budget", reject, { times: 1 });
  if (uncertain) await page.route(operations + "cancel", reject, { times: 1 });
  await page.click("#budget-filter-above");
  page.once("dialog", dialog => dialog.accept());
  await page.getByRole("button", { name: "Remover orçamento de Lazer fictício" }).click();
  if (uncertain) {
    await expectText(page, "#budget-status", "Resultado não confirmado");
    assert.equal(await page.locator("#budget-list > li").count(), 0);
    assert.ok(await page.isHidden("#budget-alert"));
    assert.equal(await page.locator("#budget-alert-summary").textContent(), "");
    await page.click("#ledger-cancel-pending");
    await expectText(page, "#form-message", "Operação cancelada.");
  } else {
    await expectText(page, "#budget-status", "Alteração do limite rejeitada.");
  }
  await expectValue(page, "#expenses", "R$ 75,00");
  await expectValue(page, "#budget-count-above", "1");
  assert.equal(await page.locator("#budget-list > li").count(), 6);
  assert.ok(await page.isHidden("#ledger-cancel-pending"));
}

async function checkBreakdown(page) {
  await page.keyboard.press("Tab");
  await page.focus("#composition-link");
  const focus = await page.locator("#composition-link").evaluate(link => {
    const style = getComputedStyle(link);
    return link.matches(":focus-visible") && style.outlineStyle !== "none" && style.outlineColor === "rgb(255, 255, 255)";
  });
  assert.ok(focus);
  await page.keyboard.press("Enter");
  await page.waitForFunction(() => document.querySelector("#expense-composition").open);
  await expectValue(page, "#composition-direct", "R$ 1,00");
  await expectValue(page, "#composition-refunds", "- R$ 30,00");
  const refundGroup = page.locator("#category-report-list > li").filter({ hasText: "Lazer fictício" });
  await refundGroup.locator("summary").focus();
  await page.keyboard.press("Enter");
  await expectText(page, "#category-report-list details[open]", "Estorno · Café Exemplo");
  assert.match(await refundGroup.locator("ul").innerText(), /- R\$ 30,00/);
  await checkWidth(page);
  await expectValue(page, "#composition-net", "- R$ 29,00");
  assert.match(await page.locator("#composition-net").innerText(), /[-−]/);
  await page.click("#previous-month");
  await expectValue(page, "#expenses", "R$ 75,00");
  await expectValue(page, "#composition-direct", "R$ 55,00");
  await expectValue(page, "#composition-card", "R$ 20,00");
  assert.equal(await page.locator("#category-report-list details[open]").count(), 0);
  await page.locator("#category-report-list > li").filter({ hasText: "Não categorizado" }).locator("summary").click();
  assert.equal(await page.locator("#category-report-list details[open] li").count(), 2);
  await checkWidth(page);
  await expectValue(page, "#composition-refunds", "R$ 0,00");
  await expectValue(page, "#composition-net", "R$ 75,00");
  await expectValue(page, "#budget-count-all", "6");
  await expectValue(page, "#budget-count-above", "1");
  await expectValue(page, "#budget-count-unset", "5");
  await page.click("#budget-filter-above");
  assert.equal(await page.locator("#budget-filter-above").getAttribute("aria-pressed"), "true");
  await expectText(page, "#budget-list", "Lazer fictício");
  assert.equal(await page.locator("#budget-list > li").count(), 1);
  await page.click("#budget-filter-at");
  await expectText(page, "#budget-results", "Nenhuma categoria");
  await page.click("#budget-filter-unset");
  await expectText(page, "#budget-list", "Sem limite");
  await checkBudgetRejection(page, false);
  await checkBudgetRejection(page, true);
  await page.click("#next-month");
  await expectValue(page, "#expenses", "- R$ 29,00");
  assert.equal(await page.locator("#budget-filter-all").getAttribute("aria-pressed"), "true");
  await expectValue(page, "#budget-count-unset", "6");
}

async function loseFinanceResponse(page, path, form, message, expected, expectedStatus) {
  let status;
  await page.route(host + path, async route => {
    const response = await route.fetch({ maxRedirects: 0 });
    status = response.status();
    await route.abort();
  }, { times: 1 });
  await page.click(form + " button[type=submit]");
  await expectText(page, message, expected);
  assert.equal(status, expectedStatus);
}

const receiptCard = "Cartão do recibo";

async function checkCardDraft(page) {
  await page.setViewportSize({ width: 320, height: 840 });

  const card = page.locator("#invoice-card option").filter({ hasText: receiptCard });
  await page.locator("#invoice-card option").first().waitFor({state:"attached"});
  assert.equal(await card.count(), 0);
  await page.fill("#card-name", receiptCard);
  await loseFinanceResponse(page, "/api/manual-cards/*", "#card-form", "#invoice-message", "Resultado não confirmado", 204);
  await page.fill("#card-name", receiptCard + " ");
  await page.click("#invoice-refresh");
  await expectText(page, "#invoice-message", "Cartão anterior confirmado");
  await card.waitFor({ state: "attached" });
  assert.equal(await card.count(), 1);
  assert.equal(await card.textContent(), receiptCard);
  assert.equal(await page.inputValue("#card-name"), receiptCard + " ");
  await checkWidth(page);
}

async function checkInvoiceDraft(page) {
  await page.selectOption("#invoice-card", { label: receiptCard });
  await page.fill("#invoice-start", "2026-10-01");
  await page.fill("#invoice-end", "2026-10-31");
  await page.fill("#invoice-due", "2026-11-08");
  await page.fill("#invoice-total", "1,00");
  await loseFinanceResponse(page, "/api/manual-invoices/*", "#invoice-form", "#invoice-message", "Resultado não confirmado", 204);
  await page.fill("#invoice-total", "1,0");
  await page.click("#invoice-refresh");
  await expectText(page, "#invoice-message", "Operação anterior confirmada");
  await expectText(page, "#invoice-list", receiptCard);
  assert.equal(await page.inputValue("#invoice-total"), "1,0");
  assert.equal(await page.inputValue("#card-name"), receiptCard + " ");
  await checkWidth(page);
}

async function checkInstallmentDraft(page) {
  await page.fill("#installment-name", "Plano de ensaio");
  await page.fill("#installment-total", "1,00");
  await page.fill("#installment-count", "1");
  await page.fill("#installment-date", "2026-10-01");
  await loseFinanceResponse(page, "/api/installment-plans", "#installment-form", "#installment-message", "Não foi possível confirmar", 201);
  await page.fill("#installment-total", "1,0");
  await page.fill("#installment-total", "1,00");
  await page.click("#installment-refresh");
  await expectText(page, "#installment-message", "Compra anterior confirmada");
  await expectText(page, "#installment-list", "Plano de ensaio");
  assert.equal(await page.inputValue("#installment-total"), "1,00");
  await checkWidth(page);
}

async function checkObservedCreation(page) {
  const other = await page.context().newPage();
  const errors = [];
  other.setDefaultTimeout(15000);
  other.on("pageerror", error => errors.push(error.name));
  other.on("response", response => { if (response.status() >= 500) errors.push(response.status()); });
  try {
    await other.setViewportSize({ width: 320, height: 840 });
    await other.goto(host);
    await other.waitForSelector("#month");
    const description = "Capa de ensaio";
    async function fillEntry(tab, name) {
      await tab.fill("#date", "2026-10-14");
      await tab.fill("#description", name);
      await tab.fill("#amount", "1,00");
    }
    let original, repeated, submissions = 0;
    await page.route(host + "/api/transactions", async route => {
      original = await route.request().headerValue("Idempotency-Key");
      await route.abort();
    }, { times: 1 });
    await other.route(host + "/api/transactions", async route => {
      submissions++;
      repeated = await route.request().headerValue("Idempotency-Key");
      await route.continue();
    });
    await fillEntry(page, description);
    await page.click("#submit-entry");
    await expectText(page, "#form-message", "Resultado não confirmado");
    assert.ok(original);
    await expectText(other, "#form-message", "outra aba");
    const receipt = other.waitForResponse(host + "/api/ledger-operations/" + original);
    await other.click("#refresh-month");
    assert.equal((await receipt).status(), 404);
    await expectText(other, "#form-message", "Repita os mesmos dados");
    await fillEntry(other, "Outra descrição");
    await other.click("#submit-entry");
    await expectText(other, "#form-message", "mesmos dados ou cancele a operação anterior");
    assert.equal(submissions, 0);
    await other.fill("#description", description);
    await other.click("#submit-entry");
    const edit = other.getByRole("button", {name:"Editar " + description, exact:true});
    await edit.waitFor();
    assert.equal(await edit.count(), 1);
    assert.equal(submissions, 1);
    assert.equal(repeated, original);
    await checkWidth(other);
    await expectText(page, "#form-message", "outra aba");
    await page.click("#refresh-month");
    await expectText(page, "#form-message", "Operação anterior confirmada");
    await expectValue(page, "#expenses", "R$ 47,50");
    assert.equal(await page.inputValue("#description"), "");
    assert.deepEqual(errors, []);
  } finally {
    await other.close();
  }
}

async function checkInstallmentChoices(page) {
  await page.setViewportSize({ width: 320, height: 840 });
  await page.fill("#installment-name", "Material fictício");
  await page.fill("#installment-total", "25,00");
  await page.fill("#installment-count", "2");
  await page.fill("#installment-date", "2026-05-05");
  await page.click("#installment-submit");
  const choice = part => page.getByLabel("Compra de cartão para parcela " + part + " de Material fictício");
  const action = (name, part) => page.getByRole("button", { name: name + " parcela " + part + " de Material fictício", exact: true });
  const available = choice(1);
  await choice(2).waitFor();
  const option = choice(2).locator("option").filter({ hasText: "Caderno" });
  const id = await option.getAttribute("value");
  assert.ok(id);
  await choice(2).selectOption(id);
  await action("Vincular", 2).click();
  await action("Desvincular", 2).waitFor();
  assert.ok(await available.isDisabled());
  assert.ok(await action("Vincular", 1).isDisabled());
  assert.equal(await available.locator("option").count(), 1);
  assert.match(await available.textContent(), /Nenhuma compra livre/);
  await checkWidth(page);
  await action("Desvincular", 2).click();
  await choice(2).waitFor();
  assert.ok(await available.isEnabled());
  assert.ok(await action("Vincular", 1).isEnabled());
  const again = available.locator("option").filter({ hasText: "Caderno" });
  assert.equal(await again.getAttribute("value"), id);
  await expectValue(page, "#expenses", "R$ 47,50");
  await checkWidth(page);
}

async function checkCsvDuplicateWarning(page) {
  const header = "id,date,description,amount_minor,kind\n";
  const suspect = "possible-duplicate,2026-01-15,Outra descrição fictícia,350,EXPENSE";
  const remaining = "other-new,2026-01-15,Item fictício distinto,349,EXPENSE";
  await page.fill("#csv-input", header + suspect + "\n" + remaining);
  await page.click("#csv-preview");
  await expectText(page, "#csv-list", "Possível duplicata");
  assert.equal(await page.locator("#csv-list > li").filter({hasText: "Possível duplicata"}).count(), 1);
  assert.ok(await page.isDisabled("#csv-apply"));
  await page.check("#csv-warning-accept");
  assert.ok(await page.isEnabled("#csv-apply"));
  await page.uncheck("#csv-warning-accept");
  assert.ok(await page.isDisabled("#csv-apply"));
  await checkWidth(page);
  await page.getByRole("button", {name: "Retirar do CSV: possible-duplicate"}).click();
  assert.equal(await page.inputValue("#csv-input"), header + remaining);
  assert.ok(await page.isHidden("#csv-warning-choice"));
  assert.ok(await page.isDisabled("#csv-apply"));
  await page.click("#csv-preview");
  await expectText(page, "#csv-list", "other-new");
  assert.ok(await page.isHidden("#csv-warning-choice"));
  assert.ok(await page.isEnabled("#csv-apply"));
  assert.equal(await page.locator("#csv-list > li").count(), 1);
  await page.fill("#csv-input", "");
}

async function checkCsv(page) {
  await page.setViewportSize({ width: 320, height: 840 });
  await page.locator('section[aria-labelledby="csv-heading"] details, #csv-heading ~ details')
    .first().locator("summary").click();
  await checkWidth(page);
  const header = "id,date,description,amount_minor,kind\n";
  const first = header + "a1,2026-01-15,Café sintético,350,EXPENSE";
  const next = header + "b1,2026-01-16,Bilhete sintético,650,CARD_PURCHASE";
  let release, writes = 0;
  const hold = new Promise(resolve => { release = resolve; });
  await page.route(host + "/api/manual-csv/*", async route => {
    if (route.request().method() !== "PUT" || ++writes !== 1) return route.fallback();
    const response = await route.fetch({ maxRedirects: 0 });
    await hold;
    await route.fulfill({ response });
  });
  try {
    await page.fill("#csv-input", first);
    await page.click("#csv-preview");
    await expectText(page, "#csv-list", "novo");
    await Promise.all([
      page.waitForRequest(request => request.method() === "PUT" && request.url().startsWith(host + "/api/manual-csv/")),
      page.click("#csv-apply"),
    ]);
    await page.fill("#csv-input", next);
    assert.ok(await page.isDisabled("#csv-preview"));
    assert.ok(await page.isDisabled("#csv-apply"));
  } finally {
    release();
  }
  await expectText(page, "#csv-message", "Lote anterior confirmado");
  await expectValue(page, "#expenses", "- R$ 25,50");
  assert.equal(await page.inputValue("#csv-input"), next);
  assert.ok(await page.isDisabled("#csv-apply"));
  assert.equal(writes, 1);
  await page.click("#csv-preview");
  await expectText(page, "#csv-list", "novo");
  await page.click("#csv-apply");
  await expectText(page, "#csv-message", "Importação confirmada");
  await expectValue(page, "#expenses", "- R$ 19,00");
  assert.equal(writes, 2);
  await page.fill("#csv-input", first);
  await page.click("#csv-preview");
  await expectText(page, "#csv-list", "já importado");
  await page.fill("#csv-input", first.replace("350,", "351,"));
  await page.click("#csv-preview");
  await expectText(page, "#csv-list", "conflito");
  assert.ok(await page.isDisabled("#csv-apply"));
  assert.equal(writes, 2);
  await checkWidth(page);
  await checkCsvDuplicateWarning(page);
  assert.equal(writes, 2);
  await checkCsvAccount(page);
}

async function checkCsvAccount(page) {
  const account = "10000000-0000-0000-0000-000000000001";
  const body = "id,date,description,amount_minor,kind\nconta-01,2026-10-15,Teste de conta,3981,EXPENSE";
  await selectMonth(page, "2026-10");
  await expectText(page, "#account-report-status", "Nenhum gasto");
  await page.fill("#csv-input", body);
  await page.click("#csv-preview");
  await expectText(page, "#csv-list", "novo");
  await page.selectOption("#csv-account", account);
  await page.click("#csv-preview");
  await expectText(page, "#csv-message", "Aplique ao lote");
  assert.ok(await page.isDisabled("#csv-apply"));
  await page.click("#csv-account-apply");
  assert.ok(await page.isDisabled("#csv-apply"));
  assert.ok((await page.inputValue("#csv-input")).endsWith("," + account));
  page.once("dialog", dialog => dialog.accept());
  await page.setInputFiles("#csv-file", {name:"exemplo.csv", mimeType:"text/csv", buffer:Buffer.from(body)});
  await expectText(page, "#csv-message", "Arquivo lido localmente");
  assert.equal(await page.inputValue("#csv-account"), "");
  assert.equal(await page.textContent("#csv-account-message"), "");
  await page.selectOption("#csv-account", account);
  await page.click("#csv-account-apply");
  await page.selectOption("#csv-account", "");
  await page.click("#csv-account-apply");
  assert.equal(await page.inputValue("#csv-input"), body);
  await page.selectOption("#csv-account", account);
  await page.click("#csv-account-apply");
  await page.click("#csv-preview");
  await expectText(page, "#csv-list", "Principal fictícia");
  await checkWidth(page);
  await page.click("#csv-apply");
  await expectText(page, "#csv-message", "Importação confirmada");
  await expectText(page, "#account-report-list", "Principal fictícia");
  await expectText(page, "#account-report-list", "39,81");
  await page.waitForFunction(id => document.querySelector("#csv-account").value === id, account);
  await page.click("#csv-preview");
  await expectText(page, "#csv-list", "Vínculo existente preservado");
  await page.fill("#csv-input", body);
  assert.equal(await page.inputValue("#csv-account"), "");
  assert.equal(await page.textContent("#csv-account-message"), "");
  await page.click("#csv-preview");
  await expectText(page, "#csv-list", "já importado");
  await selectMonth(page, "2026-01");
  await expectValue(page, "#expenses", "- R$ 19,00");
}

async function checkGoalDraft(page) {
  await page.setViewportSize({ width: 320, height: 840 });
  const edit = name => page.getByRole("button", { name: "Editar meta " + name, exact: true });
  await page.fill("#goal-name", "Reserva fictícia");
  await page.fill("#goal-target", "45,00");
  await page.click("#goal-submit");
  await edit("Reserva fictícia").waitFor();
  const history = page.getByRole("button", { name: "Ver histórico da meta Reserva fictícia", exact: true });
  await history.press("Enter");
  await page.waitForFunction(() => document.activeElement?.id === "goal-history-heading");
  await page.locator("#goal-history-close").press("Enter");
  assert.ok(await history.evaluate(button => document.activeElement === button));
  await page.fill("#goal-target", "45,0");
  await page.click("#goal-submit");
  await expectText(page, "#goal-status", "Altere os dados");
  assert.equal(await edit("Reserva fictícia").count(), 1);
  await page.click("#goal-cancel-edit");
  await edit("Reserva fictícia").click();
  const endpoint = host + "/api/ledger-operations/*/goal";
  let release;
  const hold = new Promise(resolve => { release = resolve; });
  await page.route(endpoint, async route => {
    const response = await route.fetch({ maxRedirects: 0 });
    await hold;
    await route.fulfill({ response });
  }, { times: 1 });
  try {
    await page.fill("#goal-name", "Reserva alterada");
    await Promise.all([
      page.waitForRequest(request => request.method() === "PUT" && request.url().endsWith("/goal")),
      page.click("#goal-submit"),
    ]);
    await page.fill("#goal-name", "Nova reserva");
    await page.fill("#goal-target", "");
  } finally {
    release();
  }
  await edit("Reserva alterada").waitFor();
  assert.equal(await page.inputValue("#goal-name"), "Nova reserva");
  assert.equal(await page.inputValue("#goal-target"), "");
  await page.fill("#goal-target", "65,00");
  await page.click("#goal-submit");
  await edit("Nova reserva").waitFor();
  await expectText(page, "#goal-list", "65,00");
  assert.equal(await page.inputValue("#goal-name"), "");
  await edit("Nova reserva").click();
  await page.fill("#goal-name", "Rascunho em conflito");
  await page.route(endpoint, route => route.fulfill({ status: 409 }), { times: 1 });
  await page.click("#goal-submit");
  await expectText(page, "#goal-status", "Alteração rejeitada");
  await edit("Nova reserva").waitFor();
  assert.equal(await page.inputValue("#goal-name"), "Rascunho em conflito");
  assert.ok(await page.isHidden("#ledger-cancel-pending"));
  await checkWidth(page);
  await page.click("#goal-cancel-edit");
}

async function checkGuide(page) {
  await selectMonth(page, "2026-06");
  await expectValue(page, "#expenses", "R$ 0,00");
  await page.fill("#csv-input", "rascunho fictício");
  const file = {name: "exemplo.csv", mimeType: "text/csv", buffer: Buffer.from("\uFEFF" + example().replace(/\n/g, "\r\n"))};
  page.once("dialog", dialog => dialog.dismiss());
  await page.setInputFiles("#csv-file", file);
  await expectText(page, "#csv-message", "Confira uma nova prévia");
  assert.equal(await page.inputValue("#csv-input"), "rascunho fictício");
  page.once("dialog", dialog => dialog.accept());
  await page.setInputFiles("#csv-file", file);
  await expectText(page, "#csv-message", "Arquivo lido localmente");
  assert.equal(await page.inputValue("#csv-input"), example());
  assert.ok(await page.isDisabled("#csv-apply"));
  assert.equal(await page.locator("#csv-list > li").count(), 0);
  await checkWidth(page);
  await page.click("#csv-preview");
  await expectText(page, "#csv-list", "novo");
  const rows = page.locator("#csv-list > li");
  assert.equal(await rows.filter({ hasText: "novo" }).count(), 5);
  await page.click("#csv-apply");
  await expectText(page, "#csv-message", "Importação confirmada");
  await expectValue(page, "#expenses", "R$ 47,50");
  await expectValue(page, "#income", "R$ 200,00");
  await expectValue(page, "#composition-card", "R$ 12,50");
  await expectValue(page, "#composition-direct", "R$ 35,00");
  await expectValue(page, "#composition-net", "R$ 47,50");
  await page.click("#csv-preview");
  await expectText(page, "#csv-list", "já importado");
  assert.equal(await rows.filter({ hasText: "já importado" }).count(), 5);
  assert.equal(await page.locator("#transaction-list > li").count(), 5);
}

async function checkRecurrenceDraft(page) {
  await page.setViewportSize({ width: 320, height: 850 });
  await page.fill("#recurrence-name", "Aluguel fictício");
  await page.fill("#recurrence-amount", "10,00");
  await page.fill("#recurrence-day", "7");
  await page.fill("#recurrence-start", "2026-01");
  await page.click("#recurrence-submit");
  const action = verb => page.getByRole("button", { name: verb + " recorrência Aluguel fictício", exact: true });
  await action("Editar").waitFor();
  assert.equal(await page.inputValue("#recurrence-name"), "");

  const draft = { name: "Nova regra fictícia", kind: "INCOME", amount: "12,34", day: "8",
    start: "2026-06", end: "2026-12" };
  for (const [field, value] of Object.entries(draft)) {
    if (field === "kind") await page.selectOption("#recurrence-kind", value);
    else await page.fill("#recurrence-" + field, value);
  }
  async function assertDraft() {
    for (const [field, value] of Object.entries(draft)) {
      assert.equal(await page.inputValue("#recurrence-" + field), value);
    }
    await expectValue(page, "#recurrence-cancel", "Descartar rascunho");
    assert.ok(await page.isVisible("#recurrence-cancel"));
    await checkWidth(page);
  }
  await action("Editar").click();
  await expectText(page, "#recurrence-message", "rascunho");
  await assertDraft();
  await action("Desativar").click();
  await action("Ativar").waitFor();
  await assertDraft();
  await action("Ativar").click();
  await action("Desativar").waitFor();
  await assertDraft();
  assert.equal(await page.locator("#recurrence-list > li").count(), 1);

  await page.click("#recurrence-cancel");
  assert.equal(await page.inputValue("#recurrence-name"), "");
  await action("Editar").click();
  assert.equal(await page.inputValue("#recurrence-name"), "Aluguel fictício");
  await expectValue(page, "#recurrence-cancel", "Cancelar edição");
  await page.click("#recurrence-cancel");
  assert.ok(await page.isHidden("#recurrence-cancel"));
  await page.fill("#recurrence-name", "Rascunho antes da saída");
}

async function checkFieldEdits(page) {
  await page.setViewportSize({ width: 320, height: 820 });
  const button = name => page.getByRole("button", {name, exact: true});
  const dialog = page.locator("#field-edit-dialog");
  const input = page.locator("#field-edit-input");
  async function open(name, context) {
    const trigger = button(name).and(page.locator("button:enabled"));
    await trigger.press("Enter");
    await dialog.waitFor();
    await expectText(page, "#field-edit-context", context);
    assert.ok(await input.evaluate(field => field === document.activeElement));
    await checkWidth(page);
    return trigger;
  }
  const original = await open("Renomear Principal fictícia", "Principal fictícia");
  assert.equal(await input.inputValue(), "Principal fictícia");
  await input.fill("Rascunho descartado");
  await input.press("Escape");
  await dialog.waitFor({state: "hidden"});
  assert.ok(await original.evaluate(field => field === document.activeElement));
  assert.equal(await input.inputValue(), "");

  await page.click("#budget-filter-all");
  await open("Definir orçamento de Sem limite", "Sem limite");
  assert.equal(await input.getAttribute("inputmode"), "decimal");
  await input.fill("-1,23");
  await input.press("Enter");
  assert.equal(await input.getAttribute("aria-invalid"), "true");
  assert.equal(await input.inputValue(), "-1,23");
  assert.ok(await dialog.isVisible());
  await input.fill("18,90");
  // The budget and the category list finish on separate responses.
  let release;
  const held = new Promise(resolve => { release = resolve; });
  await page.route(host + "/api/categories", async route => {
    await held;
    await route.continue();
  }, {times:1});
  try {
    await input.press("Enter");
    await dialog.waitFor({state: "hidden"});
    await expectText(page, "#budget-list", "R$ 18,90");
    assert.ok(await button("Renomear Sem limite").isDisabled());
  } finally {
    release();
  }
  await open("Renomear Sem limite", "Sem limite");
  await input.fill("Categoria renomeada");
  await page.click("#field-edit-save");
  await button("Renomear Categoria renomeada").waitFor();
  await open("Renomear Principal fictícia", "Principal fictícia");
  let recorded;
  await page.route(host + "/api/ledger-operations/*/account", async route => {
    const response = await route.fetch({maxRedirects: 0});
    recorded = response.status();
    await route.abort();
  }, {times: 1});
  await input.fill("Reserva local");
  await input.press("Enter");
  await expectText(page, "#field-edit-retained-message", "Rascunho preservado");
  assert.equal(recorded, 204);
  assert.equal(await page.inputValue("#field-edit-retained-value"), "Reserva local");
  await expectText(page, "#field-edit-retained-context", "Principal fictícia");
  await checkWidth(page);
  await page.click("#refresh-month");
  await button("Renomear Reserva local").waitFor();
  assert.ok(await page.isHidden("#field-edit-retained"));
  assert.equal(await page.inputValue("#field-edit-retained-value"), "");
  await checkWidth(page);
}

async function checkOfx(page) {
  await selectMonth(page, "2026-07");
  await page.fill("#csv-input", "");
  let leaked = false;
  page.on("request", req => {
    if (/FICTICIA-01|fake-0[12]|CARTAO-EXEMPLO|card-fake-[123]|STMTTRN|BANKACCTFROM|CCACCTFROM/.test(req.url() + (req.postData() || ""))) leaked = true;
  });
  const file = {name: "exemplo.ofx", mimeType: "application/x-ofx",
    buffer: readFileSync(join(__dirname, "synthetic-statement.xml"))};
  for (const state of ["novo", "já importado"]) {
    await page.setInputFiles("#ofx-file", file);
    await page.waitForSelector("#ofx-kind-1");
    await page.selectOption("#ofx-kind-0", "EXPENSE");
    assert.ok(await page.isDisabled("#ofx-prepare"));
    await expectText(page, "#ofx-reviewed", "1 de 2");
    await page.click("#ofx-next");
    assert.equal(await page.evaluate(() => document.activeElement.id), "ofx-kind-1");
    assert.ok((await page.locator("#ofx-kind-1").boundingBox()).height >= 44);
    await page.selectOption("#ofx-kind-1", "INCOME");
    await expectText(page, "#ofx-reviewed", "2 de 2");
    assert.ok(await page.isHidden("#ofx-next"));
    await checkWidth(page);
    await page.click("#ofx-prepare");
    assert.equal(await page.locator("#ofx-rows > li").count(), 0);
    assert.doesNotMatch(await page.inputValue("#csv-input"), /FICTICIA-01|fake-0[12]/);
    await page.click("#csv-preview");
    await expectText(page, "#csv-list", state);
    assert.equal(await page.locator("#csv-list > li").filter({hasText: state}).count(), 2);
    if (state === "novo") {
      await page.click("#csv-apply");
      await expectText(page, "#csv-message", "Importação confirmada");
      await page.fill("#csv-input", "");
    }
  }
  await page.fill("#csv-input", "");
  const rows = [
    ["DEBIT", "-43.21", "Compra fictícia"],
    ["CREDIT", "10.00", "Crédito fictício"],
    ["PAYMENT", "50.00", "Pagamento fictício"]
  ].map(([type, amount, name], i) =>
    `<STMTTRN><TRNTYPE>${type}</TRNTYPE><DTPOSTED>20260705</DTPOSTED><TRNAMT>${amount}</TRNAMT><FITID>card-fake-${i+1}</FITID><NAME>${name}</NAME></STMTTRN>`).join("");
  const cardFile = {name: "cartao.ofx", mimeType: "application/x-ofx", buffer: Buffer.from(
    '<?xml version="1.0" encoding="UTF-8"?><OFX><CREDITCARDMSGSRSV1><CCSTMTTRNRS><TRNUID>0</TRNUID><STATUS><CODE>0</CODE><SEVERITY>INFO</SEVERITY></STATUS><CCSTMTRS><CURDEF>BRL</CURDEF><CCACCTFROM><ACCTID>CARTAO-EXEMPLO</ACCTID></CCACCTFROM><BANKTRANLIST><DTSTART>20260701</DTSTART><DTEND>20260731</DTEND>' +
    rows + '</BANKTRANLIST></CCSTMTRS></CCSTMTTRNRS></CREDITCARDMSGSRSV1></OFX>')};
  for (const state of ["novo", "já importado"]) {
    await page.setInputFiles("#ofx-file", cardFile);
    await page.waitForSelector("#ofx-kind-2");
    await expectText(page, "#ofx-message", "Cartão de crédito");
    assert.doesNotMatch(await page.locator("#ofx-rows").innerText(), /CARTAO-EXEMPLO|card-fake-/);
    for (const [i, expected] of [["0", ["", "CARD_PURCHASE", "SKIP"]], ["1", ["", "SKIP"]], ["2", ["", "SKIP"]]]) {
      assert.deepEqual(await page.locator("#ofx-kind-" + i).evaluate(select => Array.from(select.options, o => o.value)), expected);
    }
    await expectText(page, "#ofx-amount-0", "− R$ 43,21");
    await expectText(page, "#ofx-amount-1", "+ R$ 10,00");
    await page.selectOption("#ofx-kind-0", "CARD_PURCHASE");
    await page.selectOption("#ofx-kind-1", "SKIP");
    await expectText(page, "#ofx-skip-1", "fora das compras");
    assert.equal(await page.locator("#ofx-kind-1 option:checked").textContent(), "Deixar de fora");
    assert.ok(await page.isDisabled("#ofx-prepare"));
    await page.selectOption("#ofx-kind-2", "SKIP");
    await expectText(page, "#ofx-count", "No lote: 1");
    await checkWidth(page);
    await page.click("#ofx-prepare");
    assert.match(await page.inputValue("#csv-input"), /^id,date,description,amount_minor,kind\nofx_card_[a-f0-9]{32},2026-07-05,Compra fictícia,4321,CARD_PURCHASE$/);
    await page.click("#csv-preview");
    await expectText(page, "#csv-list", state);
    assert.equal(await page.locator("#csv-list > li").count(), 1);
    if (state === "novo") {
      await page.click("#csv-apply");
      await expectText(page, "#csv-message", "Importação confirmada");
      await page.fill("#csv-input", "");
    }
  }
  await page.setInputFiles("#ofx-file", file);
  await page.waitForSelector("#ofx-kind-0");
  assert.equal(leaked, false);
}

async function checkBankSheets(page) {
  let leaked = false;
  const watch = req => {
    if (/NUNCA-ENVIAR|apelido-teste|id-bruto|ColunaOculta/.test(req.url() + (req.postData() || ""))) leaked = true;
  };
  page.on("request", watch);
  await page.click("#sheet-panel summary");
  for (const id of ["#sheet-loaded", "#sheet-status", "#ofx-message"]) {
    assert.equal(await page.getAttribute(id, "role"), "status");
    assert.notEqual(await page.locator(id).evaluate(node => getComputedStyle(node).display), "none");
  }
  const legacy = {name: "extrato-antigo.csv", mimeType: "text/csv", buffer: Buffer.from(
    "NUNCA-ENVIAR\r\nResumo fictício\r\nData;Descrição;Valor\r\n18/11/2026;Café de teste;-5,20", "latin1")};
  await page.setInputFiles("#sheet-file", legacy);
  await expectText(page, "#sheet-status", "UTF-8");
  await page.click("#sheet-advanced summary");
  await page.selectOption("#sheet-encoding", "windows-1252");
  await page.selectOption("#sheet-skip-lines", "2");
  await page.setInputFiles("#sheet-file", legacy);
  await expectText(page, "#sheet-status", "2 linhas iniciais ignoradas");
  await expectText(page, "#sheet-loaded", "1 movimento");
  await expectText(page, "#sheet-picker-label", "Trocar planilha");
  await page.selectOption("#sheet-bank", "btg");
  await page.selectOption("#sheet-source", "account");
  await page.fill("#sheet-alias", "apelido-teste");
  await page.selectOption("#sheet-date", "0");
  await page.selectOption("#sheet-description", "1");
  await page.selectOption("#sheet-amount", "2");
  await page.selectOption("#sheet-id", "-1");
  await page.click("#sheet-review");
  await expectText(page, "#ofx-rows", "Café de teste");
  await checkWidth(page);
  await page.selectOption("#ofx-kind-0", "EXPENSE");
  const sheetWarning = "Alterar as opções de leitura e descartar a planilha e as escolhas da revisão?";
  let warning;
  page.once("dialog", dialog => { warning = dialog.message(); return dialog.dismiss(); });
  await page.selectOption("#sheet-encoding", "utf-8");
  assert.equal(warning, sheetWarning);
  assert.equal(await page.inputValue("#sheet-encoding"), "windows-1252");
  assert.equal(await page.inputValue("#sheet-skip-lines"), "2");
  assert.equal(await page.inputValue("#ofx-kind-0"), "EXPENSE");
  await expectText(page, "#ofx-rows", "Café de teste");
  warning = null;
  page.once("dialog", dialog => { warning = dialog.message(); return dialog.accept(); });
  await page.selectOption("#sheet-skip-lines", "1");
  assert.equal(warning, sheetWarning);
  assert.equal(await page.inputValue("#sheet-skip-lines"), "1");
  assert.equal(await page.textContent("#sheet-loaded"), "");
  await expectText(page, "#sheet-picker-label", "Escolher CSV ou TSV");
  assert.ok(await page.isHidden("#ofx-actions"));
  assert.ok(await page.isHidden("#sheet-mapping"));
  await page.click("#sheet-clear");
  assert.equal(await page.inputValue("#sheet-encoding"), "utf-8");
  assert.equal(await page.inputValue("#sheet-skip-lines"), "0");
  for (const [bank, source, sign, type] of [
    ["btg", "account", "-", "EXPENSE"], ["rico", "card-negative", "-", "CARD_PURCHASE"],
    ["xp", "card-positive", "", "CARD_PURCHASE"]
  ]) {
    await page.fill("#csv-input", "");
    const csv = "Data;Histórico;Valor;Referência;ColunaOculta\r\n" +
      "23/08/2026;Exemplo " + bank + ";" + sign + "47,13;id-bruto;NUNCA-ENVIAR\r\n";
    await page.setInputFiles("#sheet-file", {name: bank + ".csv", mimeType: "text/csv", buffer: Buffer.from(csv)});
    await page.waitForSelector("#sheet-mapping");
    await page.selectOption("#sheet-bank", bank);
    await page.selectOption("#sheet-source", source);
    await page.fill("#sheet-alias", "apelido-teste");
    for (const [index, field] of ["date", "description", "amount", "id"].entries()) {
      await page.selectOption("#sheet-" + field, String(index));
    }
    await page.click("#sheet-review");
    await expectText(page, "#ofx-amount-0", "− R$ 47,13");
    await page.selectOption("#ofx-kind-0", type);
    assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth));
    await page.click("#ofx-prepare");
    assert.ok((await page.inputValue("#csv-input")).endsWith(",2026-08-23,Exemplo " + bank + ",4713," + type));
    await page.click("#csv-preview");
    await expectText(page, "#csv-list", "novo");
    assert.equal(await page.inputValue("#sheet-alias"), "");
    assert.ok(await page.isHidden("#sheet-mapping"));
  }
  page.off("request", watch);
  assert.equal(leaked, false);
  await page.fill("#csv-input", "");
}

async function checkInstallationAssets(page) {
  const manifestUrl = await page.locator('link[rel="manifest"]').getAttribute("href");
  assert.equal(manifestUrl, "/manifest.webmanifest");
  const session = await page.context().newCDPSession(page);
  try {
    const response = await session.send("Page.getAppManifest");
    assert.equal(response.url, host + manifestUrl);
    assert.deepEqual(response.errors, []);
    const manifest = JSON.parse(response.data);
    assert.equal(manifest.start_url, "/");
    assert.equal(manifest.display, "standalone");
    assert.equal(manifest.shortcuts[0].url, "/bolso.html");
    await page.waitForSelector("#username");
    await page.click("#install-guide summary");
    assert.ok(await page.isHidden("#quick-capture"));
    await page.evaluate(() => {
      const request = new Event("beforeinstallprompt", {cancelable: true});
      request.prompt = async () => {};
      request.userChoice = Promise.resolve({outcome: "dismissed"});
      window.dispatchEvent(request);
    });
    await page.click("#install-clara");
    await expectText(page, "#install-result", "Instalação cancelada");
    assert.ok(await page.isHidden("#install-clara"));
    assert.ok(await page.isVisible("#install-manual"));
    assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth));
    await page.click("#install-guide summary");
    for (const icon of manifest.icons) {
      assert.equal(new URL(icon.src, host).origin, host);
      const dimensions = await page.evaluate(async src => {
        const image = new Image();
        image.src = src;
        await image.decode();
        return image.naturalWidth + "x" + image.naturalHeight;
      }, icon.src);
      assert.equal(dimensions, icon.sizes);
    }
  } finally {
    await session.detach();
  }
}

async function checkOffline(browser) {
  const context = await browser.newContext({
    viewport: { width: 320, height: 740 }, locale: "pt-BR", serviceWorkers: "allow",
  });
  const page = await context.newPage();
  page.setDefaultTimeout(15000);
  const errors = [], key = "exemplo de teste local", item = "Feira offline simulada";
  page.on("pageerror", error => errors.push(error.name));
  const setup = async () => {
    await expectText(page, "#expenses", "R$");
    await page.click("#pocket-setup");
    await expectText(page, "#pocket-feedback", "Tela offline disponível");
  };
  const action = async id => {
    await page.fill("#pocket-key", key);
    await page.click("#pocket-" + id);
    assert.equal(await page.inputValue("#pocket-key"), "");
  };
  const unlock = async () => {
    await page.fill("#pocket-password", key);
    await page.click("#pocket-unlock");
    await page.waitForSelector("#pocket-workspace");
  };
  try {
    await page.goto(host);
    await page.fill("#username", "qa-ui");
    await page.fill("#password", password);
    await page.press("#password", "Enter");
    await setup();
    await page.fill("#pocket-repeat", key);
    await action("create");
    await expectText(page, "#pocket-feedback", "Cofre criado");
    assert.equal(await page.getAttribute("#pocket-open", "href"), "/bolso.html");
    await page.click("#logout");
    await page.waitForSelector("#username");
    await page.click("#quick-capture");
    await page.waitForSelector("#pocket-password");
    await context.setOffline(true);
    await page.goto(host, {waitUntil: "domcontentloaded"});
    await page.fill("#pocket-password", "exemplo incorreto");
    await page.click("#pocket-unlock");
    await expectText(page, "#pocket-status", "Confira a senha");
    await unlock();
    await page.fill("#pocket-date", "2026-09-19");
    await page.fill("#pocket-description", item);
    await page.fill("#pocket-amount", "19,85");
    await page.selectOption("#pocket-kind", "EXPENSE");
    await page.click("#pocket-add");
    await expectText(page, "#pocket-list", item);
    assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth));
    const downloadReady = page.waitForEvent("download");
    await page.click("#pocket-backup");
    const download = await downloadReady;
    assert.ok(download.suggestedFilename().endsWith(".claracofre"));
    const backup = readFileSync(await download.path());
    assert.ok(backup.length > 0 && !backup.includes(item) && !backup.includes(key));
    await download.delete();
    const state = await page.evaluate(async ([name, secret]) => {
      const values = JSON.stringify(localStorage);
      const cache = await caches.open("clara-bolso-v3");
      return [!!localStorage.getItem("clara-pocket-v1"), !values.includes(name) && !values.includes(secret),
        (await cache.keys()).map(entry => new URL(entry.url).pathname).sort()];
    }, [item, key]);
    assert.deepEqual(state, [true, true, ["/bolso.css", "/bolso.html", "/bolso.js", "/clara-pocket-store.js"]]);
    await page.click("#pocket-lock");
    assert.equal(await page.textContent("#pocket-list"), "");
    await page.reload({waitUntil: "domcontentloaded"});
    await unlock();
    await expectText(page, "#pocket-list", item);
    await context.setOffline(false);
    await page.click("#pocket-back");
    await page.fill("#username", "qa-ui");
    await page.fill("#password", password);
    await page.press("#password", "Enter");
    await expectText(page, "#expenses", "R$");
    const beforeRepair = await page.evaluate(async () => {
      const cache = await caches.open("clara-bolso-v3");
      if (!await cache.delete("/clara-pocket-store.js")) throw new Error("Missing fixture");
      return localStorage.getItem("clara-pocket-v1");
    });
    assert.ok(beforeRepair);
    await setup();
    assert.ok(await page.evaluate(async saved => {
      const cache = await caches.open("clara-bolso-v3");
      return (await cache.match("/clara-pocket-store.js"))?.status === 200 &&
        saved === localStorage.getItem("clara-pocket-v1") && (await cache.keys()).length === 4;
    }, beforeRepair));
    await action("clean");
    await expectText(page, "#pocket-feedback", "Nenhum item idêntico");
    await action("import");
    await expectText(page, "#csv-message", "Lote do aparelho preparado");
    assert.ok((await page.inputValue("#csv-input")).endsWith(",2026-09-19," + item + ",1985,EXPENSE"));
    await page.click("#csv-preview");
    await expectText(page, "#csv-list", "novo");
    await page.click("#csv-apply");
    await expectText(page, "#csv-message", "Importação confirmada");
    page.once("dialog", dialog => dialog.dismiss());
    await action("clean");
    await expectText(page, "#pocket-feedback", "O cofre foi preservado");
    assert.ok(await page.evaluate(saved => saved === localStorage.getItem("clara-pocket-v1"), beforeRepair));
    // Exercise the old request against the real endpoint, then simulate an edit at the final preview.
    await page.evaluate(() => {
      const original = window.fetch;
      const checks = [];
      window.finishPocketProbe = () => {
        window.fetch = original;
        delete window.finishPocketProbe;
        return checks;
      };
      window.fetch = async (target, options) => {
        if (target !== "/api/manual-csv/preview") return original(target, options);
        const headers = new Headers(options.headers);
        const {held} = await navigator.locks.query();
        const locked = held.some(lock => lock.name === "clara-pocket-v1");
        if (!checks.length) {
          headers.delete("X-Clara-Pocket");
          const legacy = await original(target, {...options, headers});
          checks.push(legacy.status);
        }
        const response = await original(target, options);
        checks.push(locked, response.status);
        if (checks.length === 3) return response;
        const rows = await response.json();
        checks.push(rows.length, rows[0].matchesCurrent);
        return Response.json([{...rows[0], matchesCurrent: false}]);
      };
    });
    page.once("dialog", dialog => dialog.accept());
    await action("clean");
    await expectText(page, "#pocket-feedback", "Os lançamentos mudaram durante a confirmação");
    assert.deepEqual(await page.evaluate(() => window.finishPocketProbe()), [409, false, 200, true, 200, 1, true]);
    assert.ok(await page.evaluate(saved => saved === localStorage.getItem("clara-pocket-v1"), beforeRepair));
    page.once("dialog", dialog => dialog.accept());
    await action("clean");
    await expectText(page, "#pocket-feedback", "Restam 0");
    page.once("dialog", dialog => dialog.accept());
    await action("remove");
    await expectText(page, "#pocket-feedback", "Cofre vazio removido");
    await page.click("#pocket-recovery summary");
    await page.setInputFiles("#pocket-file", {name:"Clara.claracofre", mimeType:"application/octet-stream", buffer:backup});
    await page.fill("#pocket-restore-key", "senha de teste errada");
    await page.click("#pocket-restore");
    await expectText(page, "#pocket-feedback", "Operação não concluída");
    assert.ok(await page.evaluate(() => !localStorage.getItem("clara-pocket-v1")));
    await page.fill("#pocket-restore-key", key);
    await page.click("#pocket-restore");
    await expectText(page, "#pocket-feedback", "Cópia recuperada");
    assert.ok(await page.evaluate(previous => previous !== localStorage.getItem("clara-pocket-v1"), beforeRepair));
    await page.fill("#csv-input", "");
    await action("import");
    await expectText(page, "#csv-message", "Lote do aparelho preparado");
    await page.click("#csv-preview");
    await expectText(page, "#csv-list", "já importado");
    page.once("dialog", dialog => dialog.accept());
    await action("clean");
    await expectText(page, "#pocket-feedback", "Restam 0");
    page.once("dialog", dialog => dialog.accept());
    await action("remove");
    await expectText(page, "#pocket-feedback", "Cofre vazio removido");
    page.once("dialog", dialog => dialog.accept());
    await page.click("#pocket-disable");
    await expectText(page, "#pocket-feedback", "Acesso offline desativado");
    assert.equal(await page.evaluate(() => caches.has("clara-bolso-v3")), false);
    assert.deepEqual(errors, []);
  } finally {
    await context.close();
  }
}

async function checkPassport(browser, mobile = false) {
  const context = await browser.newContext({
    viewport: { width: 360, height: 800 }, locale: "pt-BR", serviceWorkers: "block",
  });
  try {
    const page = await context.newPage();
    page.setDefaultTimeout(10000);
    const errors = [], calls = [];
    let active = true, writes = 0;
    const expiresAt = new Date(Date.now() + 7200000).toISOString();
    const movement = {id: "ofx_" + "f".repeat(32), date: "2026-07-10",
      description: "Padaria fictícia", amountMinor: "-2345", type: "DEBIT", history: "NEW"};
    const imported = {...movement, id:"ofx_" + "b".repeat(32), description:"Exemplo já conferido", history:"IMPORTED"};
    const statement = Array.from({length:40}, (_, index) => ({
      ...movement, id:"ofx_" + String(index).padStart(32, "0"), description:"Movimento fictício " + (index + 1)
    }));
    page.on("pageerror", error => errors.push(error.name));
    await context.route("**/*", async route => {
      const request = route.request(), url = new URL(request.url());
      if (url.origin !== host) { errors.push("external"); return route.abort(); }
      if (!url.pathname.startsWith("/api/passport/")) {
        if (request.method() === "POST" && url.pathname.includes("import")) writes++;
        return route.continue();
      }
      const action = url.pathname.split("/").pop();
      calls.push(action);
      if (url.search || request.postData() || !(await request.headerValue("X-Ledger-Context"))) errors.push("context");
      if (action === "status" && request.method() === "GET") {
        return route.fulfill({json: active ? {active, mobile, expiresAt, sources:["btg","rico","xp"]}
          : {active:false, mobile:false, expiresAt:null, sources:[]}});
      }
      if (request.method() !== "POST" || !(await request.headerValue("X-CSRF-TOKEN"))) errors.push("csrf");
      if (action === "read" && active) return route.fulfill({json: {
        expiresAt, checkedAt: "2026-07-15T12:00:00Z", sources: [
          {bank:"btg", state:"OK", from:"2026-06-16", to:"2026-07-15", updatedAt:"2026-07-10T12:00:00Z",
            accounts:[{key:"account_" + "d".repeat(32), card:false, pending:1, movements:[imported, movement]},
              {key:"account_" + "c".repeat(32), card:false, pending:0, movements:[]}]},
          mobile ? {bank:"rico", state:"OK", from:"2026-06-16", to:"2026-07-15", updatedAt:"2026-07-15T11:00:00Z",
            accounts:[{key:"account_" + "a".repeat(32), card:false, pending:0, movements:statement}]} :
            {bank:"rico", state:"UNAVAILABLE", nextStep:"CONSENT", accounts:[]},
          mobile ? {bank:"xp", state:"UNAVAILABLE", nextStep:"CONNECTION", accounts:[]} :
            {bank:"xp", state:"OK", from:"2026-06-16", to:"2026-07-15", updatedAt:"2026-07-15T11:00:00Z", accounts:[]}
        ]
      }});
      if (action === "revoke") { active = false; return route.fulfill({status:204}); }
      errors.push("unexpected request");
      return route.abort();
    });
    await page.goto(host);
    await page.waitForSelector("#username");
    assert.deepEqual(calls, []);
    await page.fill("#username", "qa-ui");
    await page.fill("#password", password);
    await page.press("#password", "Enter");
    await expectText(page, "#passport-results", "BTG Pactual");
    await expectText(page, "#passport-message", "Leitura parcial");
    await expectText(page, "#passport-next-attempt", "Leitura automática prevista para");
    for (const id of ["passport-last-check", "passport-last-attempt", "passport-grant-deadline"]) {
      assert.match(await page.textContent("#" + id), /\d\d:\d\d/);
    }
    if (mobile) {
      await expectText(page, "#passport-results .passport-source:last-child", "XP Banking");
      await expectText(page, "#passport-results .passport-source:last-child", "item escolhido no computador");
      await checkWidth(page);
      await page.getByRole("button", {name:"Revisar movimentos de Conta em Rico", exact:true}).click();
      await expectText(page, "#ofx-source", "Rico · Conta · 16/06/2026 a 15/07/2026");
      assert.deepEqual(calls, ["status","read","status"]);
      await page.selectOption("#ofx-kind-0", "EXPENSE");
      await page.evaluate(() => {
        const original = window.confirm;
        window.confirm = () => {
          window.confirm = original;
          Object.defineProperty(document, "hidden", {configurable:true, value:true});
          document.dispatchEvent(new Event("visibilitychange"));
          return true;
        };
      });
      await page.getByRole("button", {name:/Revisar 1 restante .*BTG Pactual/}).click();
      await page.waitForSelector("#ofx-actions[data-passport-locked]", {state:"attached"});
      assert.equal(await page.isVisible("#ofx-actions"), false);
      await page.evaluate(() => {
        const select = document.querySelector("#ofx-kind-0");
        select.value = "SKIP";
        select.dispatchEvent(new Event("change"));
        const filter = document.querySelector("#ofx-pending-only");
        filter.checked = true;
        filter.dispatchEvent(new Event("change"));
        delete document.hidden;
        document.dispatchEvent(new Event("visibilitychange"));
      });
      await page.waitForSelector("#ofx-kind-39");
      await expectText(page, "#passport-next-attempt", "Leitura automática prevista para");
      assert.equal(await page.inputValue("#ofx-kind-0"), "EXPENSE");
      assert.equal(await page.isChecked("#ofx-pending-only"), false);
      await expectText(page, "#ofx-source", "Rico · Conta");
      for (const width of [320, 360, 390]) {
        await page.setViewportSize({width, height:740});
        await checkWidth(page);
        await page.locator("#ofx-kind-39").scrollIntoViewIfNeeded();
        const box = await page.locator("#ofx-toolbar").boundingBox();
        assert.ok(box.y >= 0 && box.y + box.height < 740);
      }
      await page.check("#ofx-pending-only");
      assert.equal(await page.locator("#ofx-rows li:visible").count(), 39);
      await page.click("#ofx-next");
      assert.equal(await page.evaluate(() => document.activeElement.id), "ofx-kind-1");
      await page.evaluate(() => {
        Object.defineProperty(document, "hidden", {configurable:true, value:true});
        document.dispatchEvent(new Event("visibilitychange"));
      });
      assert.equal(await page.isVisible("#ofx-actions"), false);
      await page.evaluate(() => {
        delete document.hidden;
        document.dispatchEvent(new Event("visibilitychange"));
      });
      await page.waitForSelector("#ofx-kind-1");
      await page.uncheck("#ofx-pending-only");
      assert.equal(await page.inputValue("#ofx-kind-0"), "EXPENSE");
      await page.locator("#ofx-rows select").evaluateAll(fields => {
        for (const field of fields.slice(1)) {
          field.value = "SKIP";
          field.dispatchEvent(new Event("change", {bubbles:true}));
        }
      });
      assert.equal(await page.isEnabled("#ofx-prepare"), true);
      active = false;
      await page.click("#ofx-prepare");
      await expectText(page, "#passport-message", "encerrada");
      assert.equal(await page.isVisible("#passport-agenda"), false);
      assert.equal(await page.textContent("#passport-next-attempt"), "");
      assert.equal(await page.locator("#ofx-rows li").count(), 0);
      assert.equal(await page.inputValue("#csv-input"), "");
      assert.deepEqual(calls, ["status","read","status","status","status","status"]);
      assert.equal(writes, 0);
      assert.deepEqual(errors, []);
      return;
    }
    await expectText(page, "#passport-results", "1 pendente fora do lote");
    await expectText(page, "#passport-results", "1 já constava no diário");
    await expectText(page, "#passport-results", "Revisar 1 restante");
    await expectText(page, "#passport-results", "Leitura indisponível");
    await expectText(page, "#passport-results .passport-source:nth-child(2)", "renove a autorização no banco");
    await expectText(page, "#passport-results", "XP Banking");
    await expectText(page, "#passport-results", "16/06/2026 a 15/07/2026");
    await expectText(page, "#passport-results", "há pelo menos 24 horas");
    await expectText(page, "#passport-results", "Conta · ref. DDDDDD");
    await expectText(page, "#passport-results", "Nenhum movimento confirmado neste período.");
    assert.equal(await page.locator("#passport-results time").first().getAttribute("datetime"), "2026-07-10T12:00:00Z");
    assert.equal(await page.locator("#passport-results .passport-warning").count(), 2);
    await page.click(".passport-shortcut");
    assert.ok(await page.isVisible("#passport-heading"));
    await page.setViewportSize({ width:320, height:740 });
    await checkWidth(page);
    await page.setViewportSize({ width:360, height:800 });
    assert.deepEqual(calls, ["status", "read"]);
    await checkWidth(page);
    assert.equal(writes, 0);
    await selectMonth(page, "2026-07");
    for (const state of ["novo", "já importado"]) {
      await page.click("#passport-results button:not(.passport-all)");
      await expectText(page, "#ofx-rows", "Padaria fictícia");
      await expectText(page, "#ofx-rows", "Sem importação com esta referência");
      assert.equal(await page.locator("#ofx-rows > li").count(), 1);
      assert.equal(await page.isDisabled("#ofx-prepare"), true);
      await page.selectOption("#ofx-kind-0", "EXPENSE");
      await page.click("#ofx-prepare");
      assert.ok((await page.inputValue("#csv-input")).includes(movement.id));
      assert.ok(!(await page.inputValue("#csv-input")).includes(imported.id));
      await page.click("#csv-preview");
      await expectText(page, "#csv-list", state);
      if (state === "novo") {
        await page.click("#csv-apply");
        await expectText(page, "#csv-message", "Importação confirmada");
        await page.fill("#csv-input", "");
      }
    }
    await page.click("#passport-results .passport-all");
    await page.waitForSelector("#ofx-kind-0");
    assert.equal(await page.locator("#ofx-rows > li").count(), 2);
    await expectText(page, "#ofx-rows", "Já importado");
    assert.equal(await page.isDisabled("#ofx-prepare"), true);
    page.once("dialog", dialog => dialog.accept());
    await page.click("#passport-revoke");
    await expectText(page, "#passport-message", "encerrada");
    assert.equal(await page.locator("#ofx-rows > li").count(), 0);
    assert.equal(await page.textContent("#passport-results"), "");
    assert.equal(await page.isDisabled("#passport-read"), true);
    assert.ok((await page.inputValue("#csv-input")).includes(movement.id));
    assert.deepEqual(calls, ["status", "read", "revoke"]);
    assert.deepEqual(errors, []);
  } finally {
    await context.close();
  }
}

async function checkPassportTabs(browser) {
  const context = await browser.newContext({locale:"pt-BR", serviceWorkers:"block", viewport:{width:360, height:800}});
  context.setDefaultTimeout(12000);
  try {
    const errors = [], calls = [];
    const expiresAt = new Date(Date.now() + 7200000).toISOString();
    const row = {id:"ofx_" + "d".repeat(32), date:"2026-07-10", type:"DEBIT",
      description:"Exemplo de duas abas", amountMinor:"-500", history:"NEW"};
    const account = {key:"account_" + "e".repeat(32), pending:0, card:false, movements:[row]};
    const source = {bank:"rico", state:"OK", accounts:[account], from:"2026-06-16", to:"2026-07-15",
      updatedAt:"2026-07-14T12:00:00Z"};
    let reads = 0, active = true;
    await context.route("**/*", route => {
      const request = route.request(), url = new URL(request.url());
      if (url.origin !== host) { errors.push("external"); return route.abort(); }
      if (!url.pathname.startsWith("/api/passport/")) return route.continue();
      const action = request.method() + " " + url.pathname.split("/").pop();
      calls.push(action);
      if (action === "GET status") return route.fulfill({json:{active, mobile:false, expiresAt:active ? expiresAt : null, sources:active ? ["rico"] : []}});
      if (active && action === "POST read") {
        // The other tab has just consumed the shared minute-long allowance.
        if (++reads > 1) return route.fulfill({status:409});
        return route.fulfill({json:{checkedAt:"2026-07-15T12:00:00Z", expiresAt, sources:[source]}});
      }
      if (active && action === "POST revoke") {
        active = false;
        return route.fulfill({status:204});
      }
      errors.push("unexpected bank request");
      return route.abort();
    });
    context.on("page", page => page.on("pageerror", error => errors.push(error.name)));
    const review = await context.newPage();
    await review.goto(host);
    await review.fill("#username", "qa-ui");
    await review.fill("#password", password);
    await review.press("#password", "Enter");
    await review.click("#passport-results button");
    await expectText(review, "#ofx-rows", row.description);
    await review.selectOption("#ofx-kind-0", "EXPENSE");
    assert.equal(await review.isEnabled("#ofx-prepare"), true);
    const control = await context.newPage();
    await control.goto(host);
    await expectText(control, "#passport-message", "Aguarde um minuto");
    await expectText(control, "#passport-next-attempt", "Repetição por consulta ocupada prevista para");
    control.once("dialog", dialog => dialog.accept());
    await control.click("#passport-revoke");
    for (const page of [control, review]) {
      await expectText(page, "#passport-message", "encerrada");
      assert.equal(await page.locator("#ofx-rows > li").count(), 0);
      assert.equal(await page.textContent("#passport-results"), "");
      assert.equal(await page.isDisabled("#passport-read"), true);
      assert.equal(await page.inputValue("#csv-input"), "");
    }
    assert.deepEqual(calls, ["GET status","POST read","GET status","POST read","POST revoke"]);
    assert.deepEqual(errors, []);
  } finally {
    await context.close();
  }
}

async function checkPassportClock(browser) {
  const minute = 60_000, hour = 60 * minute;
  const start = Date.parse("2026-07-15T12:00:00Z");
  const expiresAt = new Date(start + 2 * hour).toISOString();
  const banks = ["btg", "rico", "xp"];
  for (const expiresOnResume of [false, true]) {
    const context = await browser.newContext({locale:"pt-BR", timezoneId:"America/Sao_Paulo", serviceWorkers:"block",
      viewport:{width:360, height:800}});
    try {
      const page = await context.newPage();
      page.setDefaultTimeout(10000);
      const calls = [], reads = [], unexpected = [];
      let refuseStatus = false;
      const lastCheck = "#passport-last-check", lastAttempt = "#passport-last-attempt", next = "#passport-next-attempt";
      const agenda = "#passport-agenda", results = "#passport-results", message = "#passport-message";
      const ricoWarning = page.locator(results + " .passport-source")
        .filter({has:page.getByRole("heading", {name:"Rico", exact:true})}).locator(".passport-warning")
        .filter({hasText:"renove a autorização no banco"});
      const timeLabel = time => page.evaluate(value => new Date(value).toLocaleString("pt-BR", {
        dateStyle:"short", timeStyle:"short"
      }), time);
      const visibleText = (selector, text) => page.locator(selector).filter({hasText:text}).waitFor({state:"visible"});
      const visibility = hidden => page.evaluate(value => {
        Object.defineProperty(document, "hidden", {configurable:true, value});
        document.dispatchEvent(new Event("visibilitychange"));
      }, hidden);
      page.on("pageerror", error => unexpected.push(error.name));
      await context.route("**/*", async route => {
        const request = route.request(), url = new URL(request.url()), method = request.method();
        if (url.origin !== host) {
          unexpected.push("external request");
          return route.abort();
        }
        if (!url.pathname.startsWith("/api/passport/")) {
          if (method === "GET" || method === "HEAD" || (method === "POST" && url.pathname === "/login")) {
            return route.continue();
          }
          unexpected.push("diary write");
          return route.abort();
        }
        const action = method + " " + url.pathname.split("/").pop();
        calls.push(action);
        if (url.search || request.postData() || !(await request.headerValue("X-Ledger-Context"))) {
          unexpected.push("bank request envelope");
        }
        if (action === "GET status") {
          if (refuseStatus) return route.fulfill({status:401});
          return route.fulfill({json:{active:true, mobile:true, expiresAt, sources:[...banks].reverse()}});
        }
        if (action === "POST read") {
          if (!(await request.headerValue("X-CSRF-TOKEN"))) unexpected.push("missing CSRF");
          const time = await page.evaluate(() => Date.now());
          reads.push(time);
          const checkedAt = new Date(time).toISOString();
          const sources = banks.map(bank => reads.length > 1 && bank === "rico"
            ? {bank, state:"UNAVAILABLE", nextStep:"CONSENT", accounts:[]}
            : {bank, state:"OK", from:"2026-06-16", to:"2026-07-15", updatedAt:"2026-07-15T10:00:00Z", accounts:[]});
          return route.fulfill({json:{checkedAt, expiresAt, sources}});
        }
        unexpected.push("unexpected bank action");
        return route.abort();
      });

      await page.clock.install({time:new Date(start - minute)});
      await page.clock.pauseAt(new Date(start));
      await page.goto(host);
      await page.waitForSelector("#username");
      assert.deepEqual(calls, []);
      await page.fill("#username", "qa-ui");
      await page.fill("#password", password);
      await page.press("#password", "Enter");
      await visibleText(next, "Leitura automática prevista para");
      assert.deepEqual(calls, ["GET status", "POST read"]);
      assert.deepEqual(reads, [start]);
      assert.equal(await page.locator(results + " .passport-source").count(), 3);
      const first = await timeLabel(start), scheduled = await timeLabel(start + hour);
      assert.equal(await page.textContent(lastAttempt), first);
      assert.equal(await page.textContent(lastCheck), first);
      assert.equal(await page.textContent(next), "Leitura automática prevista para " + scheduled);
      assert.equal(await page.textContent("#passport-grant-deadline"), await timeLabel(start + 2 * hour));

      await visibility(true);
      assert.equal(await page.isVisible(agenda), false);
      assert.equal(await page.isVisible(results), false);
      if (expiresOnResume) {
        await page.clock.fastForward(hour + minute);
        assert.deepEqual(calls, ["GET status", "POST read"]);
        refuseStatus = true;
        await visibility(false);
        await page.waitForSelector("#username");
        assert.equal(await page.isVisible("#passport-panel"), false);
        await page.clock.fastForward(hour);
        assert.deepEqual(calls, ["GET status", "POST read", "GET status"]);
        assert.deepEqual(reads, [start]);
      } else {
        await page.clock.fastForward(10 * minute);
        await visibility(false);
        await visibleText(next, scheduled);
        assert.equal(await page.textContent(lastCheck), first);
        assert.equal(await page.textContent(lastAttempt), first);
        const beforeHour = ["GET status", "POST read", "GET status"];
        assert.deepEqual(calls, beforeHour);
        await page.clock.fastForward(50 * minute - 1);
        assert.deepEqual(calls, beforeHour);
        await page.clock.fastForward(1);
        await visibleText(message, "Leitura parcial");
        const partialSummary = await page.textContent(message);
        await ricoWarning.waitFor({state:"visible"});
        const second = await timeLabel(start + hour);
        assert.equal(await page.textContent(lastCheck), second);
        assert.equal(await page.textContent(lastAttempt), second);
        assert.equal(await page.textContent(next), "Sem tentativa prevista antes do fim da autorização");
        const afterHour = [...beforeHour, "GET status", "POST read"];
        assert.deepEqual(calls, afterHour);

        await visibility(true);
        assert.equal(await page.textContent(message), "Aguardando verificação da conexão.");
        await page.clock.fastForward(30 * minute);
        assert.deepEqual(calls, afterHour);
        await visibility(false);
        await visibleText(next, "Sem tentativa prevista antes do fim da autorização");
        assert.equal(await page.textContent(message), partialSummary);
        assert.equal(await page.textContent(lastCheck), second);
        await ricoWarning.waitFor({state:"visible"});
        await page.clock.fastForward(30 * minute);
        await visibleText(message, "encerrada");
        await page.clock.fastForward(5 * minute);
        assert.deepEqual(calls, [...afterHour, "GET status"]);
        assert.deepEqual(reads, [start, start + hour]);
      }
      assert.equal(await page.isVisible(agenda), false);
      assert.equal(await page.textContent(results), "");
      for (const selector of [lastAttempt, lastCheck, next, "#passport-grant-deadline"]) {
        assert.equal(await page.textContent(selector), "");
      }
      assert.equal(await page.inputValue("#csv-input"), "");
      assert.deepEqual(unexpected, []);
    } finally {
      await context.close();
    }
  }
}

async function checkMobileBankHelp(page, selector) {
  const viewport = page.viewportSize();
  const writes = [];
  const observe = request => {
    if (new URL(request.url()).pathname.startsWith("/api/passport/") && request.method() !== "GET") {
      writes.push(request.method());
    }
  };
  page.on("request", observe);
  try {
    await page.setViewportSize({width:320, height:760});
    const guide = page.locator(selector);
    const summary = guide.locator("summary");
    await summary.waitFor({state:"visible"});
    assert.equal(await guide.evaluate(node => node.open), false);
    await summary.focus();
    await summary.press("Enter");
    await guide.locator("p").first().waitFor({state:"visible"});
    assert.ok((await guide.innerText()).includes("Passport"));
    assert.ok(await guide.evaluate(node => node.scrollWidth <= node.clientWidth));
    assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth));
    await summary.press("Space");
    assert.equal(await guide.evaluate(node => node.open), false);
    assert.deepEqual(writes, []);
  } finally {
    page.off("request", observe);
    await page.setViewportSize(viewport);
    await page.evaluate(() => scrollTo(0, 0));
  }
}

async function run() {
  const engine = process.platform === "win32" ? { channel: "msedge" } : {};
  const browser = await chromium.launch({ ...engine, headless: true, ignoreDefaultArgs: ["--disable-back-forward-cache"] });
  try {
    const context = await browser.newContext({
      viewport: { width: 360, height: 850 }, locale: "pt-BR", serviceWorkers: "block",
    });
    const errors = [];
    const page = await context.newPage();
    page.setDefaultTimeout(15000);
    page.on("pageerror", error => errors.push(error.name));
    page.on("response", response => {
      if (response.status() >= 500) errors.push(response.status());
    });
    await context.route("**/*", route => {
      if (new URL(route.request().url()).origin === host) return route.continue();
      errors.push("external");
      return route.abort();
    });
    await page.goto(host);
    await checkInstallationAssets(page);
    await checkMobileBankHelp(page, "#bank-mobile-login-help");
    await page.fill("#username", "qa-ui");
    await page.fill("#password", password);
    await page.press("#password", "Enter");
    await page.waitForSelector("#month");
    await expectText(page, "#expenses", "R$");
    assert.ok(await page.isHidden(".passport-shortcut"));
    await checkMobileBankHelp(page, "#bank-mobile-help");
    await checkSectionRequests(context);
    await checkSandbox(page);
    for (const check of [checkFilters, checkTransition, checkTransferPaging, checkBreakdown, checkGoalDraft, checkCsv, checkGuide, checkInstallmentChoices, checkCategoryReceipt, checkEntryReceipt, checkNewEntryDraft, checkRetypedEntry, checkCardDraft, checkInvoiceDraft, checkInstallmentDraft, checkObservedCreation, checkRecurrenceDraft, checkFieldEdits]) {
      console.log("Executando " + check.name);
      await check(page);
    }
    console.log("Executando checkBankSheets");
    await checkBankSheets(page);
    console.log("Executando checkOfx");
    await checkOfx(page);
    await page.click("#logout");
    await page.waitForSelector("#username");
    assert.equal(await page.locator("#ofx-rows > li").count(), 0);
    assert.deepEqual(await page.locator("#ofx-progress").evaluate(bar => [bar.value, bar.max]), [0, 1]);
    for (const id of ["transaction-list", "account-report-list", "evolution-list", "goal-list", "csv-list", "invoice-list", "installment-list"]) {
      assert.equal(await page.locator("#" + id + " > li").count(), 0);
    }
    for (const id of ["csv-input", "recurrence-name", "card-name", "invoice-total", "installment-name", "installment-total"]) {
      assert.equal(await page.inputValue("#" + id), "");
    }
    assert.equal(await page.locator("#recurrence-list > li").count(), 0);
    assert.deepEqual(errors, []);
    console.log("Painel e saída conferidos em sessão descartável.");
    await checkOffline(browser);
    console.log("Executando checkPassport");
    await checkPassport(browser);
    console.log("Executando checkPassport no celular");
    await checkPassport(browser, true);
    console.log("Executando checkPassportTabs");
    await checkPassportTabs(browser);
    console.log("Executando checkPassportClock");
    await checkPassportClock(browser);
  } finally {
    await browser.close();
  }
}

run().catch(error => {
  const line = error.stack?.match(/panel\.cjs:(\d+):\d+/)?.[1];
  console.error("Falha no navegador. " + error.name + (line ? " em panel.cjs, linha " + line : ""));
  process.exitCode = 1;
});
