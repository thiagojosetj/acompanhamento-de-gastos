"use strict";

const byId = (id) => document.getElementById(id);
const loginView = byId("login-view");
const appView = byId("app-view");
const loginForm = byId("login-form");
const entryForm = byId("transaction-form");
const globalMessage = byId("global-message");
let passport = null;
function startPassport() {
  if (passport) { passport.start(); return; }
  const session = sessionVersion, owner = ledgerOwnerToken;
  import("/passport-ui.js").then(() => {
    if (!authenticated || session !== sessionVersion || owner !== ledgerOwnerToken || !owner) return;
    if (!passport) passport = globalThis.ClaraPassportUI.create({
      byId, fetchLedger: (...args) => fetchLedger(...args), send: (...args) => send(...args),
      identity: () => ({owner: ledgerOwnerToken, session: sessionVersion, authenticated}),
      unauthorized: () => showLogin(),
      clearOfx: () => clearOfx(), ofxVersion: () => ofxVersion,
      hasReview: () => !byId("ofx-actions").hidden || !!sheetTable,
      render: (...args) => renderOfxReview(...args)
    });
    passport.start();
  }).catch(() => { /* The connected-bank panel remains hidden. */ });
}
const kinds = {
  EXPENSE: "Despesa",
  INCOME: "Receita",
  CARD_PURCHASE: "Compra no cartão",
  OWN_TRANSFER: "Transferência própria",
  INVOICE_PAYMENT: "Pagamento de fatura",
  INVESTMENT_MOVEMENT: "Movimento de investimento"
};
let requestVersion = 0;
let monthChoiceVersion = 0;
let entryInputVersion = 0;
let evolutionVersion = 0;
let evolutionSpan = 1; // A null span keeps the manually selected dates when the panel changes month.
const evolutionShortcuts = [3, 6, 12];
let authenticated = false;
let ledgerOwnerToken = null;
let ofxVersion = 0;
let sheetVersion = 0;
let sheetTable = null;
let sheetReviewValues = null;
let sheetReadOptions = null;
let ledgerExternalResolved = null;
let pendingLedgerForm = null;
let ledgerCancelTarget = null;
let ledgerRefreshRequired = false;
let ledgerStorageVersion = 0;
let editingEntry = null, initialEntryDate = null;
let externalEntryNotice = null, resolvedEntryNotice = null;
let submissionInProgress = false;
let categories = null;
let accounts = null;
let accountVersion = 0, loadingAccountVersion = null;
let balanceDraft = null, balanceWriting = false;
const uncertainAccounts = new Set();
const pendingAccountAssignments = new Set();
const pendingAccountMutations = new Set();
let categoryVersion = 0, categoryRecoveryPayload = null, categoryCreateReady = true;
let sessionVersion = 0;
const uncertainCategories = new Set();
const pendingCategoryAssignments = new Set();
const uncertainParents = new Set();
const pendingParents = new Set();
const pendingCategoryMutations = new Set();
let categoryOutcomeUnknown = false;
const pendingBudgetMutations = new Set();
const budgetFilters = ["all", "above", "at", "below", "unset"];
let budgetRows = null;
let fieldEditDraft = null;
let fieldEditRetained = null;
let budgetOutcomeUnknown = false, budgetRecoveryDirty = false;
const pendingLedgerMutations = new Set();
let recurrenceVersion = 0;
let editingRecurrence = null;
let recurrencePendingCreate = null;
let recurrenceWriting = false, recurrenceOutcomeUnknown = false;
let installmentVersion = 0;
let installmentPending = null;
let installmentWriting = false;
let installmentOwnerToken = null;
let invoiceOwnerToken = null;
let invoiceVersion = 0;
let invoiceWriting = false;
let invoiceDueVersion = 0;
const cardInputs = ["card-name"];
const invoiceInputs = ["invoice-card", "invoice-start", "invoice-end", "invoice-due", "invoice-total"];
const invoiceFields = [...cardInputs, ...invoiceInputs];
const installmentInputs = ["installment-name", "installment-total", "installment-count", "installment-date"];
const cardDraft = trackFinanceForm("card-form", cardInputs);
const invoiceDraft = trackFinanceForm("invoice-form", invoiceInputs);
const installmentDraft = trackFinanceForm("installment-form", installmentInputs);
let pendingFinanceForm = null;
let monthTransactions = null;
let filterMonth = null;
const suspendedFilters = new Map();
const unavailableFilters = {"filter-account": "Contas indisponíveis", "filter-category": "Categorias indisponíveis"};
// Rows belong to one list and one set of confirmed catalog and session values.
let transactionRows = new WeakMap(), rowContext = null, rowWrites = 0;
function invalidateTransactionRows() {
  transactionRows = new WeakMap();
  rowContext = null;
}

function localDate() {
  const now = new Date();
  return `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, "0")}-${String(now.getDate()).padStart(2, "0")}`;
}

const invalidMonth = "Selecione um mês válido entre janeiro de 0001 e dezembro de 9998.";

function monthIndex(month) {
  const match = /^(\d{4})-(0[1-9]|1[0-2])$/.exec(month);
  if (!match || +match[1] < 1 || +match[1] > 9998) return null;
  return (+match[1] - 1) * 12 + +match[2] - 1;
}

function moveMonth(offset) {
  const input = byId("month");
  const index = monthIndex(input.value);
  if (index === null || index + offset < 0 || index + offset >= 9998 * 12) {
    showError(invalidMonth);
    return;
  }
  input.value = monthFromIndex(index + offset);
  return loadSelectedMonth();
}

// Parse text directly into centavos; never round a floating-point monetary value.
function parseCents(raw) {
  const value = raw.trim();
  if (!/^\d+(?:[,.]\d{1,2})?$/.test(value)) throw new Error("Informe um valor positivo, como 25,90.");
  const [whole, fraction = ""] = value.split(/[,.]/);
  const cents = BigInt(whole) * 100n + BigInt(fraction.padEnd(2, "0"));
  if (cents <= 0n || cents > 99999999999n) throw new Error("Informe um valor positivo dentro do limite permitido.");
  return Number(cents);
}

function parseBalance(raw) {
  const value = raw.trim();
  if (!/^-?\d+(?:[,.]\d{1,2})?$/.test(value)) throw new Error("Informe saldo como -25,90, 0 ou 25,90.");
  const negative = value.startsWith("-");
  const [whole, fraction = ""] = (negative ? value.slice(1) : value).split(/[,.]/);
  const cents = BigInt(whole) * 100n + BigInt(fraction.padEnd(2, "0"));
  if (cents > 99999999999n) throw new Error("Informe saldo dentro do limite permitido.");
  return Number(negative ? -cents : cents);
}

function formatBalance(value) {
  if (!Number.isSafeInteger(value)) throw new Error("Saldo recebido inválido.");
  return value < 0 ? `- ${formatCents(-value)}` : formatCents(value);
}

function balanceInput(value) {
  const cents = BigInt(value);
  const absolute = cents < 0n ? -cents : cents;
  return `${cents < 0n ? "-" : ""}${absolute / 100n},${String(absolute % 100n).padStart(2, "0")}`;
}

function validBalanceDate(value) {
  const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(value);
  if (!match) return false;
  const year = Number(match[1]);
  const month = Number(match[2]);
  const day = Number(match[3]);
  if (year < 1 || year > 9998 || month < 1 || month > 12) return false;
  const leap = year % 4 === 0 && (year % 100 !== 0 || year % 400 === 0);
  const days = [31, leap ? 29 : 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31];
  return day >= 1 && day <= days[month - 1];
}

function formatCents(value) {
  if (!Number.isSafeInteger(value) || value < 0) throw new Error("Valor recebido inválido.");
  const cents = BigInt(value);
  const whole = (cents / 100n).toString().replace(/\B(?=(\d{3})+(?!\d))/g, ".");
  return `R$ ${whole},${(cents % 100n).toString().padStart(2, "0")}`;
}

function formatBigCents(cents) {
  if (cents < 0n) throw new Error("Valor recebido inválido.");
  const whole = (cents / 100n).toString().replace(/\B(?=(\d{3})+(?!\d))/g, ".");
  return `R$ ${whole},${String(cents % 100n).padStart(2, "0")}`;
}

let goalVersion = 0, editingGoal = null, goalCreateReady = true;
let goalNotice = "";
let confirmedGoalCreation = null;
const goalFields = ["goal-name", "goal-target", "goal-deadline", "goal-progress", "goal-progress-date"];
let goalHistoryVersion = 0, goalHistoryId = null, goalHistoryCursors = [], goalHistoryBefore = null, goalHistoryNext = null, goalHistoryWrites = 0;
let goalHistoryTrigger = null;
let transferVersion = 0;
let cancelTransferLoad, cancelRefundLoad;
let refundVersion = 0, refundOffset = 0, refundCandidates = [], refundCandidateOwner = null;
let refundAmountTouched = false, refundConfirmedNotice = false;
let interruptedCategoryParent = "";
let transferCandidates = [];
let transferCandidateOffset = 0, transferLinkOffset = 0, transferFirst = null, transferSecond = null;
// Installation is a browser action. It never creates a vault or grants access to the ledger.
if (typeof window !== "undefined" && window.matchMedia && window.addEventListener && byId("install-guide")) {
  const mode = window.matchMedia("(display-mode: standalone)");
  const button = byId("install-clara"), result = byId("install-result");
  let offer = null;
  const standalone = () => mode.matches || navigator.standalone === true;
  function showInstallation() {
    if (standalone()) offer = null;
    button.hidden = !offer;
    byId("install-manual").hidden = standalone() || Boolean(offer);
    if (standalone()) result.textContent = "Você já abriu a Clara pelo ícone.";
  }
  showInstallation();
  mode.addEventListener?.("change", showInstallation);
  window.addEventListener("beforeinstallprompt", event => {
    if (!appView.hidden || standalone() || typeof event.prompt !== "function") return;
    event.preventDefault();
    offer = event;
    result.textContent = "";
    showInstallation();
  });
  button.addEventListener("click", async () => {
    const request = offer;
    if (!request) return;
    offer = null;
    showInstallation();
    try {
      await request.prompt();
      if ((await request.userChoice)?.outcome === "dismissed") result.textContent = "Instalação cancelada. Você pode continuar no navegador.";
    } catch { result.textContent = "Use o menu do navegador para instalar a Clara."; }
  });
  window.addEventListener("appinstalled", () => {
    offer = null;
    button.hidden = byId("install-manual").hidden = true;
    result.textContent = "Clara instalada. Abra pelo ícone para preparar seu cofre.";
  });
  async function findCapture() {
    const link = byId("quick-capture");
    link.hidden = true;
    try {
      const registration = await navigator.serviceWorker?.getRegistration("/");
      if (registration?.active?.scriptURL !== location.origin + "/clara-worker.js") return;
      const cache = await caches.match("/bolso.html", {cacheName: "clara-bolso-v3"});
      link.hidden = cache?.status !== 200 || cache.url !== location.origin + "/bolso.html";
    } catch { /* Login stays available when the browser blocks offline storage. */ }
  }
  window.addEventListener("pageshow", findCapture);
  document.addEventListener("clara:login", findCapture);
}

function showLogin(announce = true) {
  invalidateTransactionRows();
  if (suspendedPanel) {
    suspendedPanel = null;
    document.documentElement.hidden = false;
  }
  passport?.reset();
  if (typeof CustomEvent !== "undefined") document.dispatchEvent?.(new CustomEvent("clara:login"));
  if (typeof ofxVersion !== "undefined") clearOfx();
  closeFieldEdit("none");
  clearFieldEditRetained(false);
  byId("balance-coverage").textContent = "—";
  byId("more-sections").open = false;
  resetPocket();
  recurrenceOutcomeUnknown = false; categoryOutcomeUnknown = false; budgetOutcomeUnknown = false; budgetRecoveryDirty = false;
  categoryRecoveryPayload = null; categoryCreateReady = true; byId("category-recovery").hidden = true; byId("category-recovery-details").textContent = ""; byId("category-recovery-status").textContent = ""; byId("category-recovery-retry").disabled = true;
  byId("budget-recovery").hidden = true; byId("budget-recovery-message").textContent = ""; byId("budget-recovery-amount").value = ""; byId("budget-recovery-action").value = "set";
  clearGoals("", {preserveFocus: false}); editingGoal = null; goalCreateReady = true;
  pendingLedgerForm = null; goalNotice = ""; confirmedGoalCreation = null;
  for (const id of goalFields) byId(id).value = "";
  byId("goal-submit").textContent = "Adicionar meta"; byId("goal-cancel-edit").hidden = false;
  clearEvolution(""); selectEvolutionSpan(1);
  byId("evolution-start").value = ""; byId("evolution-end").value = "";
  clearRefunds("");
  byId("refund-amount").value = ""; byId("refund-date").value = "";
  refundAmountTouched = false; refundConfirmedNotice = false;
  clearTransfers("");
  if (announce && ledgerOwnerToken) notifyTabs("session-ended");
  resetSandbox();
  byId("csv-input").value = "";
  byId("csv-account").value = "";
  byId("csv-account-message").textContent = "";
  byId("csv-file").value = "";
  cancelCsvFileRead();
  byId("csv-preview").disabled = false;
  clearCsvPreview("");
  ledgerOwnerToken = null; ledgerExternalResolved = null; ledgerRefreshRequired = false; setLedgerCancelTarget();
  invalidateInvoiceDue("", "—");
  invoiceVersion++;
  invoiceOwnerToken = null;
  pendingFinanceForm = null;
  invoiceWriting = false;
  invoiceFields.forEach((id) => { byId(id).disabled = false; });
  byId("card-form").reset(); byId("invoice-form").reset();
  byId("invoice-list").replaceChildren(); byId("invoice-card").replaceChildren();
  byId("invoice-status").textContent = ""; byId("invoice-message").textContent = "";
  byId("invoice-cancel-pending").hidden = true; byId("invoice-retry-delete").hidden = true;
  installmentVersion++;
  installmentPending = null;
  installmentWriting = false;
  installmentOwnerToken = null;
  byId("installment-form").reset();
  byId("installment-list").replaceChildren();
  byId("installment-status").textContent = "";
  byId("installment-message").textContent = "";
  byId("installment-resolve").hidden = true;
  byId("installment-abort").hidden = true;
  byId("installment-submit").textContent = "Adicionar compra";
  installmentFields().forEach((field) => { byId(field).disabled = false; });
  requestVersion++;
  authenticated = false;
  categories = null;
  accounts = null;
  refreshCsvAccounts();
  accountVersion++;
  uncertainAccounts.clear();
  pendingAccountAssignments.clear();
  pendingAccountMutations.clear();
  byId("account-list").replaceChildren();
  byId("account-name").value = "";
  byId("account-kind").value = "ACCOUNT";
  byId("account-message").textContent = "";
  balanceWriting = false;
  clearBalanceDraft();
  byId("accounts-status").textContent = "";
  categoryVersion++;
  sessionVersion++;
  uncertainCategories.clear();
  pendingCategoryAssignments.clear();
  uncertainParents.clear();
  pendingParents.clear();
  pendingCategoryMutations.clear();
  pendingBudgetMutations.clear();
  pendingLedgerMutations.clear();
  recurrenceVersion++;
  recurrencePendingCreate = null;
  recurrenceWriting = false;
  resetRecurrenceForm();
  byId("recurrence-list").replaceChildren();
  byId("recurrence-status").textContent = "";
  byId("recurrence-message").textContent = "";
  ["recurrence-name", "recurrence-kind", "recurrence-amount", "recurrence-day", "recurrence-start", "recurrence-end", "recurrence-submit", "recurrence-cancel"]
    .forEach((field) => { byId(field).disabled = false; });
  byId("category-list").replaceChildren();
  byId("category-name").value = "";
  interruptedCategoryParent = "";
  clearCategoryParents();
  byId("budget-recovery-context").textContent = "";
  byId("form-message").textContent = "";
  globalMessage.textContent = "";
  byId("category-message").textContent = "";
  byId("categories-status").textContent = "";
  monthTransactions = null;
  clearFilterSummary();
  byId("month").value = localDate().slice(0, 7);
  filterMonth = null;
  clearTransactionFilters();
  suspendAssignmentFilters();
  byId("no-matches").hidden = true;
  appView.hidden = true;
  loginView.hidden = false;
  byId("transaction-list").replaceChildren();
  byId("expenses").textContent = "—";
  byId("income").textContent = "—";
  byId("count").textContent = "—";
  clearAccountReport("");
  clearComposition("");
  byId("expense-composition").open = false;
  byId("category-report-list").replaceChildren();
  byId("category-report-empty").hidden = true;
  byId("category-report-status").textContent = "";
  clearBudgets("");
  byId("empty").hidden = true;
  byId("loading").hidden = true;
  globalMessage.hidden = true;
  loginForm.reset();
  byId("login-message").textContent = "";
  loginForm.querySelector("button").disabled = false;
  entryForm.reset();
  initialEntryDate = null;
  externalEntryNotice = null;
  resolvedEntryNotice = null;
  submissionInProgress = false;
  entryForm.querySelector("button").disabled = false;
  ["description", "amount", "date", "kind"].forEach((id) => { byId(id).disabled = false; });
  resetEdit();
}

function setEntryDate() {
  initialEntryDate = localDate();
  byId("date").value = initialEntryDate;
}

function hasEntryDraft() {
  const date = byId("date"), kind = byId("kind").value;
  return Boolean(byId("description").value || byId("amount").value || (kind && kind !== "EXPENSE")
    || date.validity?.badInput || (initialEntryDate && date.value !== initialEntryDate));
}

function pendingEntryCreation() {
  if (!ledgerOwnerToken) return false;
  try {
    const saved = localStorage.getItem(`gastos-ledger-operation:${ledgerOwnerToken}`);
    return [saved, ledgerExternalResolved, pendingLedgerForm?.operation, externalEntryNotice?.operation].some(value => value?.startsWith("CREATE:"));
  } catch {
    return true;
  }
}

function updateEntryCancel() {
  const button = byId("cancel-edit");
  const draft = !editingEntry && hasEntryDraft();
  byId("entry-shortcut").textContent = editingEntry ? "Continuar edição"
    : draft ? "Continuar rascunho" : "Adicionar lançamento";
  button.textContent = editingEntry ? "Cancelar edição" : "Descartar rascunho";
  button.hidden = !editingEntry && (!draft || pendingEntryCreation());
  button.disabled = submissionInProgress;
}

entryForm.addEventListener("input", () => {
  // A blur can emit change without fresh input. Keep the input version across later notices.
  entryInputVersion++;
  updateEntryCancel();
});
entryForm.addEventListener("change", updateEntryCancel);

function resetEdit() {
  editingEntry = null;
  byId("entry-shortcut").textContent = "Adicionar lançamento";
  byId("submit-entry").textContent = "Adicionar lançamento";
  byId("cancel-edit").hidden = true;
  byId("add-heading").textContent = "Novo lançamento";
}

function showApp() {
  authenticated = true;
  loginView.hidden = true;
  appView.hidden = false;
  byId("password").value = "";
  if (!editingEntry && !initialEntryDate) setEntryDate();
  updateEntryCancel();
}

function showError(message) {
  globalMessage.textContent = message;
  globalMessage.hidden = false;
}

let bankVersion = 0, bankTimer, bankUntil = 0, bankMode = "";
const logoutSignal = "clara-session-ended";
let bankTab = null;
try {
  if (typeof BroadcastChannel === "function") bankTab = new BroadcastChannel("clara-sandbox-reset");
} catch { /* Storage events can still reach other tabs. */ }

const receivedLogouts = new Set();
function notifyTabs(message) {
  // The same opaque ID lets a slower second delivery be ignored even after login.
  let id = null;
  if (message === "session-ended" && typeof window !== "undefined") {
    try { id = crypto.randomUUID(); }
    catch { /* Even without randomUUID, the previous logout signal remains usable. */ }
  }
  if (bankTab) {
    try { bankTab.postMessage(id ? "session-ended:" + id : message); }
    catch { /* A closed channel must not interrupt local cleanup. */ }
  }
  if (message === "session-ended" && typeof window !== "undefined") {
    try {
      localStorage.setItem(logoutSignal, id || message);
      localStorage.removeItem(logoutSignal);
    }
    catch { /* Storage may also be disabled. */ }
  }
}

function sessionActiveOrLoading() {
  return authenticated || ledgerOwnerToken || loginView.hidden || loginForm.querySelector("button").disabled;
}

function receiveLogout(id) {
  if (id !== "session-ended") {
    if (!/^[0-9a-f-]{36}$/.test(id) || receivedLogouts.has(id)) return;
    receivedLogouts.add(id);
    if (receivedLogouts.size > 64) receivedLogouts.delete(receivedLogouts.values().next().value);
  }
  if (sessionActiveOrLoading()) showLogin(false);
}
if (bankTab) bankTab.onmessage = event => {
  if (event.data === "session-ended") receiveLogout(event.data);
  else if (typeof event.data === "string" && event.data.startsWith("session-ended:")) receiveLogout(event.data.slice("session-ended:".length));
  else if (event.data === "clear") resetSandbox();
};

let suspendedPanel = null;
if (typeof window !== "undefined" && typeof window.addEventListener === "function") {
  window.addEventListener("storage", event => {
    if (event.key === logoutSignal && event.newValue) receiveLogout(event.newValue);
  });
  window.addEventListener("pagehide", event => {
    if (!event.persisted || !sessionActiveOrLoading()) return;
    suspendedPanel = {owner: ledgerOwnerToken, session: sessionVersion};
    document.documentElement.hidden = true;
  });
  window.addEventListener("pageshow", async event => {
    if (!event.persisted || !suspendedPanel) return;
    const panel = suspendedPanel;
    let confirmed = false;
    try {
      if (panel.owner && authenticated) {
        const response = await fetch("/api/ledger-operations/context", {
          cache: "no-store", redirect: "error", headers: {"X-Ledger-Context": panel.owner},
          signal: AbortSignal.timeout(10000)
        });
        confirmed = response.ok && (await response.json()).ownerToken === panel.owner;
      }
    } catch { /* Require a new login when the current account cannot be confirmed. */ }
    if (panel !== suspendedPanel) return;
    if (!confirmed || panel.session !== sessionVersion || panel.owner !== ledgerOwnerToken) showLogin(false);
    suspendedPanel = null;
    document.documentElement.hidden = false;
  });
}

function resetSandbox(message = "") {
  bankVersion++;
  if (bankTimer) clearTimeout(bankTimer);
  bankUntil = 0;
  bankMode = "";
  byId("sandbox-results").replaceChildren();
  byId("sandbox-message").textContent = message;
  byId("sandbox-mode").textContent = "";
  for (const name of ["status", "consent", "query", "revoke"]) {
    byId("sandbox-" + name).hidden = name !== "status";
    byId("sandbox-" + name).disabled = false;
  }
}
function bankAmount(value, currency) {
  if (currency !== "BRL" || typeof value !== "string" || !/^-?\d{1,19}$/.test(value)) return "não informado";
  const digits = value.replace(/^-/, "").padStart(3, "0");
  return (value.startsWith("-") ? "−" : "") + "R$ " +
    digits.slice(0, -2).replace(/\B(?=(\d{3})+(?!\d))/g, ".") + "," + digits.slice(-2);
}
function renderBank(snapshot) {
  if (bankMode !== snapshot.mode || !Number.isFinite(Date.parse(snapshot.lastUpdatedAt))) throw new Error();
  const rows = document.createDocumentFragment();
  const element = (tag, value, className = "") => {
    const element = document.createElement(tag);
    element.textContent = value;
    if (className) element.className = className;
    return element;
  };
  rows.append(element("p", "Atualização em " + new Date(snapshot.lastUpdatedAt).toLocaleString("pt-BR"), "sandbox-updated"));
  if (!snapshot.accounts.length) rows.append(element("p", "Nenhuma conta retornada."));
  for (const account of snapshot.accounts) {
    const card = document.createElement("article");
    card.className = "sandbox-account";
    const accountType = account.type === "BANK" ? "Conta bancária" : account.type === "CREDIT" ? "Cartão de crédito" : "Conta de tipo não informado";
    card.append(element("h3", "Conta " + account.number + " · " + accountType));
    const balance = bankAmount(account.balanceMinor, account.currency);
    card.append(element("p", "Saldo · " + balance, "sandbox-balance"));
    if (!account.movements.length) card.append(element("p", "Sem movimentos neste retorno."));
    const list = document.createElement("ul");
    list.className = "sandbox-movements";
    for (const row of account.movements) {
      const date = typeof row.date === "string" && /^\d{4}-\d{2}-\d{2}/.test(row.date)
        ? row.date.slice(0, 10).split("-").reverse().join("/") : "Sem data";
      const status = row.status === "PENDING" ? "Pendente" : row.status === "POSTED" ? "Efetivado" : "Sem situação";
      const type = row.type === "DEBIT" ? "Débito" : row.type === "CREDIT" ? "Crédito" : "Tipo de movimento não informado";
      const item = document.createElement("li");
      item.append(element("span", date + " · " + type + " · " + status), element("strong", bankAmount(row.amountMinor, row.currency)));
      list.append(item);
    }
    if (account.movements.length) card.append(list);
    rows.append(card);
  }
  byId("sandbox-results").replaceChildren(rows);
}
function expireBank() {
  if (bankUntil && Date.now() >= bankUntil) resetSandbox("Prazo encerrado. Verifique a disponibilidade para autorizar de novo.");
}
document.addEventListener?.("visibilitychange", expireBank);
async function bankAction(action) {
  const query = action === "query", revoke = action === "revoke";
  if (!query) resetSandbox();
  else if (bankUntil <= Date.now()) return resetSandbox("Verifique a autorização novamente.");
  const version = ++bankVersion, session = sessionVersion, owner = ledgerOwnerToken;
  const current = () => version === bankVersion && session === sessionVersion && owner === ledgerOwnerToken;
  const message = byId("sandbox-message");
  byId("sandbox-results").replaceChildren();
  byId("sandbox-status").disabled = true;
  byId("sandbox-query").disabled = true;
  message.textContent = "Aguarde…";
  if (revoke) notifyTabs("clear");
  try {
    const response = action === "status" ? await fetchLedger("/api/sandbox/status", {cache: "no-store"})
      : await send("/api/sandbox/" + (revoke ? "consent" : action), revoke ? "DELETE" : "POST");
    if (!current()) return;
    if (response.status === 401) return showLogin();
    if (response.status === 403 && query) {
      return resetSandbox("Leitura não autorizada. Verifique a disponibilidade antes de consultar de novo.");
    }
    if (!response.ok) throw new Error();
    const data = await response.json();
    if (!current()) return;
    if (query) {
      if (bankUntil <= Date.now()) return expireBank();
      renderBank(data);
      message.textContent = "Somente leitura até " + new Date(bankUntil).toLocaleTimeString("pt-BR") + ". O diário continua igual.";
      return;
    }
    if (!data.available) return resetSandbox("Consulta desativada neste ambiente. Experimente na prévia descartável.");
    if (!["DEMO", "SANDBOX"].includes(data.mode)) throw new Error();
    bankMode = data.mode;
    byId("sandbox-mode").textContent = bankMode === "DEMO"
      ? "Demonstração local com dados inventados. Nenhuma comunicação com bancos."
      : "Sandbox Pluggy. Consultar envia um pedido ao provedor de teste configurado no servidor.";
    if (data.consentExpiresAt == null) {
      byId("sandbox-consent").hidden = false;
      message.textContent = revoke ? "Autorização revogada. Consulta limpa." : "Autorize a leitura para continuar.";
      return;
    }
    bankUntil = Date.parse(data.consentExpiresAt);
    const delay = bankUntil - Date.now();
    if (!(delay > 0 && delay <= 310000)) throw new Error();
    bankTimer = setTimeout(() => resetSandbox("Prazo encerrado. Autorize de novo para consultar."), delay);
    byId("sandbox-query").hidden = byId("sandbox-revoke").hidden = false;
    message.textContent = "Leitura permitida até " + new Date(bankUntil).toLocaleTimeString("pt-BR") + ".";
  } catch {
    if (current() && query && bankUntil > Date.now()) {
      message.textContent = "Consulta indisponível. O prazo informado antes da falha terminava às " +
        new Date(bankUntil).toLocaleTimeString("pt-BR") + ". Verifique a autorização, revogue ou tente novamente.";
    } else if (current()) resetSandbox(revoke ? "Revogação não confirmada. Verifique novamente ou encerre a sessão."
      : "A consulta não foi concluída. Verifique a disponibilidade ou encerre a sessão para cancelar o acesso.");
  } finally {
    if (current()) byId("sandbox-status").disabled = byId("sandbox-query").disabled = false;
  }
}
for (const action of ["status", "consent", "query", "revoke"]) {
  byId("sandbox-" + action).addEventListener("click", () => bankAction(action));
}

async function csrf() {
  const response = await fetch("/api/csrf", {cache: "no-store"});
  if (!response.ok) throw new Error("Não foi possível iniciar uma operação segura. Tente novamente.");
  const value = await response.json();
  if (typeof value.headerName !== "string" || typeof value.token !== "string") throw new Error("Não foi possível iniciar uma operação segura.");
  return {[value.headerName]: value.token};
}

// A second tab can change the session cookie without changing this tab's local state.
async function fetchLedger(url, options) {
  const session = sessionVersion, owner = ledgerOwnerToken;
  if (!owner) throw new Error("Atualize o mês para confirmar sua sessão.");
  const headers = {...options.headers, "X-Ledger-Context": owner};
  const response = await fetch(url, {...options, headers});
  if (response.status === 412 && session === sessionVersion && owner === ledgerOwnerToken) {
    showLedgerSessionChanged();
  }
  return response;
}

async function send(url, method, body, contentType, extraHeaders = {}) {
  const session = sessionVersion, owner = ledgerOwnerToken;
  const headers = {...await csrf(), ...extraHeaders};
  if (contentType) headers["Content-Type"] = contentType;
  const options = {method, headers, body, cache: "no-store"};
  if ((url === "/login" || url === "/logout") && session !== sessionVersion) throw new Error("Sessão alterada.");
  if (url === "/login" || url === "/logout") return fetch(url, options);
  if (session !== sessionVersion || owner !== ledgerOwnerToken) throw new Error("Sessão alterada.");
  return fetchLedger(url, options);
}

function renderTransactions(items) {
  if (!Array.isArray(items)) throw new Error("Resposta de lançamentos inválida.");
  const list = byId("transaction-list");
  const categoryChoices = byId("filter-category").disabled ? null : categories;
  const accountChoices = byId("filter-account").disabled ? null : accounts;
  const renderedVersion = requestVersion;
  const context = [requestVersion, sessionVersion, monthTransactions, categoryChoices, accountChoices,
    [...uncertainCategories].sort().join("|"), [...uncertainAccounts].sort().join("|"),
    ledgerRefreshRequired, ledgerExternalResolved];
  if (!rowContext || context.some((value, index) => value !== rowContext[index])) {
    invalidateTransactionRows();
    rowContext = context;
  }
  const nodes = items.map((item) => {
    if (!rowWrites && transactionRows.has(item)) return transactionRows.get(item);
    if (typeof item.id !== "string" && typeof item.id !== "number") throw new Error("Identificador de lançamento inválido.");
    if (typeof item.description !== "string" || typeof item.date !== "string" || !/^\d{4}-\d{2}-\d{2}$/.test(item.date) || !Object.hasOwn(kinds, item.kind) || item.status !== "CONFIRMED" || !Number.isSafeInteger(item.revision) || item.revision < 0) throw new Error("Dados de lançamento inválidos.");
    const row = document.createElement("li");
    row.className = "transaction-item";
    const icon = document.createElement("span"); icon.className = "transaction-icon"; icon.setAttribute("aria-hidden", "true"); icon.textContent = item.kind === "INCOME" ? "↙" : "↗";
    const details = document.createElement("div");
    const name = document.createElement("div"); name.className = "transaction-name"; name.textContent = item.description;
    const meta = document.createElement("div"); meta.className = "transaction-meta"; const [year, month, day] = item.date.split("-"); meta.textContent = `${day}/${month}/${year} · ${kinds[item.kind]} · Manual`;
    details.append(name, meta);
    const category = document.createElement("select");
    category.className = "transaction-category";
    category.setAttribute("aria-label", `Categoria de ${item.description}`);
    const missingCategory = item.categoryId && categoryChoices && !categoryChoices.some((entry) => entry.id === item.categoryId);
    const unassigned = document.createElement("option"); unassigned.value = ""; unassigned.textContent = uncertainCategories.has(String(item.id)) ? "Categoria não confirmada" : categoryChoices === null || missingCategory ? "Categoria indisponível" : "Não categorizado"; category.append(unassigned);
    for (const entry of categoryChoices || []) {
      const option = document.createElement("option"); option.value = entry.id; option.textContent = categoryLabel(entry); category.append(option);
    }
    category.value = uncertainCategories.has(String(item.id)) || missingCategory ? "" : item.categoryId || "";
    category.disabled = categoryChoices === null || Boolean(missingCategory) || uncertainCategories.has(String(item.id));
    category.addEventListener("change", async () => {
      if (category.disabled || renderedVersion !== requestVersion || categoryChoices !== categories) return;
      category.disabled = true;
      const session = sessionVersion;
      try {
        const success = await writeLedgerOperation("CATEGORY", {action: "CATEGORY", targetId: String(item.id), revision: item.revision, value: category.value || null});
        if (session !== sessionVersion) return;
        if (success) await loadMonth();
      } catch (error) {
        if (session !== sessionVersion) return;
        category.value = item.categoryId || "";
        category.disabled = categoryChoices === null || Boolean(missingCategory) || uncertainCategories.has(String(item.id));
        showError(error.message || "Não foi possível confirmar a categoria.");
      }
    });
    details.append(category);
    const account = document.createElement("select");
    account.className = "transaction-category";
    account.setAttribute("aria-label", `Conta ou carteira de ${item.description}`);
    const missingAccount = item.accountId && accountChoices && !accountChoices.some((entry) => entry.id === item.accountId);
    const noAccount = document.createElement("option"); noAccount.value = "";
    noAccount.textContent = uncertainAccounts.has(String(item.id)) ? "Conta não confirmada" : accountChoices === null || missingAccount ? "Conta indisponível" : "Sem conta informada";
    account.append(noAccount);
    for (const entry of accountChoices || []) {
      const option = document.createElement("option"); option.value = entry.id; option.textContent = entry.name; account.append(option);
    }
    account.value = uncertainAccounts.has(String(item.id)) || missingAccount ? "" : item.accountId || "";
    account.disabled = accountChoices === null || Boolean(missingAccount) || uncertainAccounts.has(String(item.id));
    account.addEventListener("change", async () => {
      if (account.disabled || renderedVersion !== requestVersion || accountChoices !== accounts) return;
      account.disabled = true;
      const session = sessionVersion;
      try {
        const success = await writeLedgerOperation("ACCOUNT", {action: "ACCOUNT", targetId: String(item.id), revision: item.revision, value: account.value || null});
        if (session !== sessionVersion) return;
        if (success) await loadMonth();
      } catch (error) {
        if (session !== sessionVersion) return;
        account.value = item.accountId || "";
        account.disabled = accountChoices === null || Boolean(missingAccount) || uncertainAccounts.has(String(item.id));
        showError(error.message || "Não foi possível confirmar a conta.");
      }
    });
    details.append(account);
    const amount = document.createElement("span"); amount.className = "transaction-amount"; amount.textContent = formatCents(item.amountMinor);
    const remove = document.createElement("button"); remove.className = "remove-button"; remove.type = "button"; remove.textContent = "Excluir"; remove.setAttribute("aria-label", `Excluir ${item.description}`);
    remove.addEventListener("click", () => deleteEntry(String(item.id), item.revision, remove));
    const edit = document.createElement("button"); edit.className = "text-button"; edit.type = "button"; edit.textContent = "Editar"; edit.setAttribute("aria-label", `Editar ${item.description}`);
    edit.addEventListener("click", () => {
      if (submissionInProgress) return;
      if (editingEntry) {
        byId("form-message").textContent = "Salve ou cancele a edição atual antes de abrir outro lançamento.";
        byId("description").focus();
        return;
      }
      if (hasEntryDraft()) {
        updateEntryCancel();
        byId("form-message").textContent = "Adicione ou descarte o rascunho antes de editar um lançamento.";
        byId("description").focus();
        return;
      }
      editingEntry = {id: String(item.id), revision: item.revision};
      byId("description").value = item.description;
      byId("amount").value = `${Math.floor(item.amountMinor / 100)},${String(item.amountMinor % 100).padStart(2, "0")}`;
      byId("date").value = item.date;
      byId("kind").value = item.kind;
      byId("add-heading").textContent = "Editar lançamento";
      byId("submit-entry").textContent = "Salvar alterações";
      updateEntryCancel();
      byId("form-message").textContent = "";
      byId("description").focus();
    });
    row.append(icon, details, amount, edit, remove);
    if (!rowWrites) transactionRows.set(item, row);
    return row;
  });
  list.replaceChildren(...nodes);
  byId("empty").hidden = monthTransactions === null || monthTransactions.length !== 0;
  byId("no-matches").hidden = monthTransactions === null || monthTransactions.length === 0 || items.length !== 0;
  const suffix = items.length === 1 ? "item" : "itens";
  byId("count").textContent = monthTransactions && items.length !== monthTransactions.length
    ? `${items.length} de ${monthTransactions.length} itens`
    : `${items.length} ${suffix}`;
}

function clearTransactionFilters() {
  for (const id of suspendedFilters.keys()) {
    const option = byId(id).children?.[0];
    if (option) option.textContent = unavailableFilters[id];
  }
  suspendedFilters.clear();
  for (const id of ["search-transactions", "filter-kind", "filter-account", "filter-category"]) {
    byId(id).value = "";
  }
  applyTransactionFilters();
}

function suspendAssignmentFilters() {
  for (const id of ["filter-account", "filter-category"]) {
    const filter = byId(id);
    if (filter.value) suspendedFilters.set(id, filter.value);
    filter.disabled = true;
    filter.value = "";
    filter.replaceChildren();
  }
}

function assignmentFilter(id, entries, label, all, none) {
  if (monthTransactions === null) return;
  const select = byId(id);
  const selected = suspendedFilters.get(id) || select.value;
  if (entries === null && select.value) suspendedFilters.set(id, select.value);
  if (entries !== null) suspendedFilters.delete(id);
  const option = (value, text) => {
    const node = document.createElement("option");
    node.value = value;
    node.textContent = text;
    return node;
  };
  select.disabled = entries === null;
  const options = entries === null ? [option("", unavailableFilters[id] + (selected ? " · filtro suspenso" : ""))] :
    [option("", all), option("none", none), ...entries.map(entry => option(entry.id, label(entry)))];
  select.replaceChildren(...options);
  select.value = options.some(entry => entry.value === selected) ? selected : "";
  applyTransactionFilters();
}

function refreshAccountFilter() {
  assignmentFilter("filter-account", accounts, entry => (entry.kind === "WALLET" ? "Carteira" : "Conta") + " · " + entry.name,
    "Todas as contas", "Sem conta informada");
  refreshCsvAccounts();
}

function refreshCategoryFilter() {
  assignmentFilter("filter-category", categories, entry => (entry.parentId ? "Subcategoria" : "Categoria") + " · " + categoryLabel(entry),
    "Todas as categorias", "Não categorizado");
}

function searchableDescription(text) {
  return text.toLocaleLowerCase("pt-BR").normalize("NFD").replace(/[\u0300-\u036f]/g, "");
}

function clearFilterSummary() {
  byId("filter-summary").hidden = true;
  for (const id of ["filter-spending", "filter-income", "filter-note"]) byId(id).textContent = "";
}

function renderFilterSummary(items) {
  const ids = new Set();
  let spending = 0n, income = 0n;
  for (const item of items) {
    const id = String(item.id);
    if (!id.trim() || ids.has(id) || item.amountMinor < 1 || !validBalanceDate(item.date)
        || item.date.slice(0, 7) !== filterMonth) {
      byId("filter-spending").textContent = byId("filter-income").textContent = "—";
      byId("filter-note").textContent = "Subtotais indisponíveis. Atualize o mês para conferir os lançamentos.";
      byId("filter-summary").hidden = false;
      return;
    }
    ids.add(id);
    if (item.kind === "EXPENSE" || item.kind === "CARD_PURCHASE") spending += BigInt(item.amountMinor);
    if (item.kind === "INCOME") income += BigInt(item.amountMinor);
  }
  byId("filter-spending").textContent = spending ? formatBigCents(spending) : "—";
  byId("filter-income").textContent = income ? formatBigCents(income) : "—";
  const suspended = suspendedFilters.size ? " Filtros de conta ou categoria suspensos não são aplicados enquanto o catálogo estiver indisponível." : "";
  byId("filter-note").textContent = "Estornos, transferências, pagamentos de fatura e investimentos não entram nos subtotais." + suspended;
  byId("filter-summary").hidden = false;
}

function applyTransactionFilters() {
  if (monthTransactions === null) return;
  const query = searchableDescription(byId("search-transactions").value.trim());
  const kind = byId("filter-kind").value;
  const account = byId("filter-account").value;
  const category = byId("filter-category").value;
  const matches = (filter, value) => filter === "none" ? value === null : value === filter;
  const filtered = monthTransactions.filter((item) =>
    searchableDescription(item.description).includes(query) && (!kind || item.kind === kind)
    && (!account || (!uncertainAccounts.has(String(item.id)) && matches(account, item.accountId)))
    && (!category || (!uncertainCategories.has(String(item.id)) && matches(category, item.categoryId)))
  );
  renderTransactions(filtered);
  if (filtered.length && (query || kind || account || category)) renderFilterSummary(filtered);
  else clearFilterSummary();
}

function clearComposition(message) {
  byId("composition-values").hidden = true;
  for (const key of ["direct", "card", "refunds", "net"]) byId("composition-" + key).textContent = "";
  byId("composition-status").textContent = message;
}

function renderComposition({month, transactions, refunds, expensesMinor}) {
  const unavailable = () => clearComposition("Cálculo indisponível. Atualize o mês para conferir os registros.");
  if (!Array.isArray(refunds) || !Array.isArray(transactions) || !Number.isSafeInteger(expensesMinor)) return unavailable();
  const entries = new Set(), returns = new Set();
  const valid = (row, ids) => {
    if (!row || typeof row.id !== "string" || !row.id.trim() || ids.has(row.id)
        || typeof row.date !== "string" || !validBalanceDate(row.date) || row.date.slice(0, 7) !== month
        || !Number.isSafeInteger(row.amountMinor) || row.amountMinor < 1) return false;
    ids.add(row.id);
    return true;
  };
  let direct = 0n, card = 0n, reversed = 0n;
  for (const row of transactions) {
    if (!valid(row, entries) || row.status !== "CONFIRMED" || !Object.hasOwn(kinds, row.kind)) return unavailable();
    if (row.kind === "EXPENSE") direct += BigInt(row.amountMinor);
    if (row.kind === "CARD_PURCHASE") card += BigInt(row.amountMinor);
  }
  for (const refund of refunds) {
    if (!valid(refund, returns) || typeof refund.voided !== "boolean"
        || !["CARD_PURCHASE", "EXPENSE"].includes(refund.originalKind)) return unavailable();
    if (!refund.voided) reversed += BigInt(refund.amountMinor);
  }
  if (direct + card - reversed !== BigInt(expensesMinor)) return unavailable();
  if (direct === 0n && card === 0n && reversed === 0n) {
    return clearComposition("Nenhuma despesa, compra no cartão ou estorno ativo registrado no mês.");
  }
  byId("composition-direct").textContent = formatBigCents(direct);
  byId("composition-card").textContent = formatBigCents(card);
  byId("composition-refunds").textContent = (reversed ? "- " : "") + formatBigCents(reversed);
  byId("composition-net").textContent = formatBalance(expensesMinor);
  byId("composition-status").textContent = "";
  byId("composition-values").hidden = false;
  return true;
}

function clearAccountReport(message) {
  byId("account-report-list").replaceChildren();
  byId("account-report-status").textContent = message;
}

function renderAccountReport(groups, expensesMinor) {
  const unavailable = "Resumo por conta indisponível. Atualize o mês.";
  if (!Array.isArray(groups) || !Number.isSafeInteger(expensesMinor)) return clearAccountReport(unavailable);
  const seen = new Set();
  const rows = [];
  let total = 0n;
  for (const group of groups) {
    if (!group || !Number.isSafeInteger(group.amountMinor) || seen.has(group.accountId)) return clearAccountReport(unavailable);
    const {accountId, accountName, accountKind, amountMinor} = group;
    const missing = accountId === null;
    if (missing ? accountName !== null || accountKind !== null
      : typeof accountId !== "string" || !accountId.trim() || typeof accountName !== "string" || !accountName.trim()
        || !["ACCOUNT", "WALLET"].includes(accountKind)) return clearAccountReport(unavailable);
    seen.add(accountId);
    total += BigInt(amountMinor);
    const row = document.createElement("li");
    row.className = "category-report-item";
    const label = document.createElement("span");
    label.textContent = missing ? "Sem conta informada" : (accountKind === "WALLET" ? "Carteira" : "Conta") + " · " + accountName;
    const value = document.createElement("strong");
    value.textContent = formatBalance(amountMinor);
    row.append(label, value);
    rows.push(row);
  }
  if (total !== BigInt(expensesMinor)) return clearAccountReport(unavailable);
  byId("account-report-list").replaceChildren(...rows);
  byId("account-report-status").textContent = rows.length ? "" : "Nenhum gasto ou estorno ativo registrado neste mês.";
}

function validCategoryReference(entry) {
  return typeof entry.categoryId === "string" && entry.categoryId.trim()
    && typeof entry.categoryName === "string" && entry.categoryName.trim()
    && (entry.parentId === null ? entry.parentName === null
      : typeof entry.parentId === "string" && entry.parentId.trim() && entry.categoryId !== entry.parentId
        && typeof entry.parentName === "string" && entry.parentName.trim());
}

// Group only movements already checked against the monthly composition.
function categoryMovements({transactions, refunds, expensesByCategory}) {
  const groups = new Map();
  function add(row, refund) {
    const id = row.categoryId;
    const description = refund ? row.originalDescription : row.description;
    if ((id !== null && (typeof id !== "string" || !id.trim()))
        || typeof description !== "string" || !description.trim()) return false;
    if (!groups.has(id)) groups.set(id, {total: 0n, entries: []});
    const group = groups.get(id);
    const amount = refund ? -row.amountMinor : row.amountMinor;
    group.total += BigInt(amount);
    group.entries.push({date: row.date, description, amount, type: refund ? "Estorno" : kinds[row.kind]});
    return true;
  }
  for (const row of transactions) {
    if ((row.kind === "EXPENSE" || row.kind === "CARD_PURCHASE") && !add(row, false)) return null;
  }
  for (const row of refunds) if (!row.voided && !add(row, true)) return null;
  // The report omits categories where purchases and refunds exactly cancel out.
  for (const [id, group] of groups) if (group.total === 0n) groups.delete(id);
  if (groups.size !== expensesByCategory.length || expensesByCategory.some(group =>
    groups.get(group.categoryId)?.total !== BigInt(group.amountMinor))) return null;
  return groups;
}

function categoryDetails(entries, name) {
  const details = document.createElement("details");
  const summary = document.createElement("summary");
  summary.textContent = entries.length === 1 ? "Ver 1 movimento" : `Ver ${entries.length} movimentos`;
  summary.setAttribute("aria-label", summary.textContent + " em " + name);
  const list = document.createElement("ul");
  for (const entry of entries.sort((a, b) => a.date.localeCompare(b.date))) {
    const item = document.createElement("li");
    const description = document.createElement("span");
    description.textContent = `${entry.date.split("-").reverse().join("/")} · ${entry.type} · ${entry.description}`;
    const amount = document.createElement("strong");
    amount.textContent = formatBalance(entry.amount);
    item.append(description, amount);
    list.append(item);
  }
  details.append(summary, list);
  return details;
}

function renderCategoryReport(groups, expensesMinor, movements) {
  if (!Array.isArray(groups)) throw new Error("Relatório de categorias inválido.");
  const seen = new Set();
  let total = 0n;
  const nodes = groups.map((group) => {
    if (!group || seen.has(group.categoryId) || !Number.isSafeInteger(group.amountMinor) || group.amountMinor === 0
        || (group.categoryId === null && (group.categoryName !== null || group.parentId !== null || group.parentName !== null))
        || (group.categoryId !== null && !validCategoryReference(group))) {
      throw new Error("Relatório de categorias inválido.");
    }
    seen.add(group.categoryId);
    total += BigInt(group.amountMinor);
    const row = document.createElement("li"); row.className = "category-report-item";
    const label = document.createElement("span");
    label.textContent = group.categoryId === null ? "Não categorizado" : categoryPath(group.categoryName, group.parentName);
    const value = document.createElement("strong"); value.textContent = formatBalance(group.amountMinor);
    row.append(label, value);
    if (movements) row.append(categoryDetails(movements.get(group.categoryId).entries, label.textContent));
    return row;
  });
  if (total !== BigInt(expensesMinor)) throw new Error("Relatório de categorias não corresponde ao total do mês.");
  byId("category-report-list").replaceChildren(...nodes);
  byId("category-report-empty").hidden = groups.length !== 0;
  byId("category-report-status").textContent = groups.length && !movements
    ? "Detalhes indisponíveis. Atualize o mês para conferir os movimentos." : "";
}

function markCategoryReportUncertain() {
  byId("category-report-list").replaceChildren();
  byId("category-report-empty").hidden = true;
  byId("category-report-status").textContent = "Classificação de categorias não confirmada. Atualize o mês.";
  markBudgetUncertain();
}

function markBudgetUncertain() {
  clearBudgets("Orçamento ou gastos não confirmados. Atualize o mês.");
}

function openFieldEdit(options) {
  if (fieldEditRetained) { byId("field-edit-retained-heading").focus(); return; }
  if (fieldEditDraft || !options.trigger.isConnected || !ledgerOwnerToken || ledgerHasPendingOperation() || !options.current()) return;
  fieldEditDraft = {...options, session: sessionVersion, owner: ledgerOwnerToken, month: byId("month").value, version: requestVersion};
  byId("field-edit-title").textContent = options.title;
  byId("field-edit-context").textContent = options.context;
  byId("field-edit-label").textContent = options.label;
  byId("field-edit-input").value = options.value;
  byId("field-edit-input").inputMode = options.inputMode;
  byId("field-edit-message").textContent = "";
  byId("field-edit-input").removeAttribute("aria-invalid");
  byId("field-edit-dialog").showModal();
  byId("field-edit-input").focus();
}

function closeFieldEdit(focus = "trigger") {
  const draft = fieldEditDraft;
  if (!draft) return;
  fieldEditDraft = null;
  byId("field-edit-input").value = "";
  byId("field-edit-input").removeAttribute("aria-invalid");
  byId("field-edit-context").textContent = "";
  byId("field-edit-message").textContent = "";
  byId("field-edit-dialog").close();
  if (focus === "trigger" && draft.trigger.isConnected) draft.trigger.focus();
  else if (focus !== "none") byId(draft.heading).focus();
}

function clearFieldEditRetained(restoreFocus = true) {
  const draft = fieldEditRetained;
  if (!draft) return;
  const panel = byId("field-edit-retained");
  const hadFocus = restoreFocus && document.activeElement && panel.contains(document.activeElement);
  fieldEditRetained = null;
  panel.hidden = true;
  byId("field-edit-retained-context").textContent = "";
  byId("field-edit-retained-value").value = "";
  byId("field-edit-retained-message").textContent = "";
  if (hadFocus) byId(draft.heading).focus();
}

byId("field-edit-discard").addEventListener("click", () => clearFieldEditRetained());

function fieldEditName(raw) {
  const name = raw.trim();
  if (!name || name.length > 80) throw new Error("Informe um nome de 1 a 80 caracteres.");
  return name;
}

function fieldEditBudget(raw) {
  let amount;
  try { amount = parseBalance(raw); }
  catch { throw new Error("Informe um limite em reais, como 25,90, dentro do valor permitido."); }
  if (amount < 0) throw new Error("Informe um limite igual ou maior que zero.");
  return amount;
}

byId("field-edit-cancel").addEventListener("click", () => closeFieldEdit());
byId("field-edit-dialog").addEventListener("cancel", event => { event.preventDefault(); closeFieldEdit(); });
byId("field-edit-form").addEventListener("submit", async event => {
  event.preventDefault();
  const draft = fieldEditDraft;
  if (!draft) return;
  if (draft.session !== sessionVersion || draft.owner !== ledgerOwnerToken) { closeFieldEdit("none"); return; }
  const input = byId("field-edit-input"), message = byId("field-edit-message");
  if (!draft.trigger.isConnected || draft.version !== requestVersion || draft.month !== byId("month").value || ledgerHasPendingOperation() || !draft.current()) {
    message.textContent = "Os dados mudaram. Cancele e atualize o mês antes de editar novamente.";
    return;
  }
  let value;
  try { value = draft.parse(input.value); }
  catch (error) { message.textContent = error.message; input.setAttribute("aria-invalid", "true"); input.focus(); return; }
  const payload = draft.payload(value);
  const retained = {session: draft.session, owner: draft.owner, action: draft.action, payload, operation: null, heading: draft.heading};
  fieldEditRetained = retained;
  byId("field-edit-retained-context").textContent = `${draft.title} · ${draft.context}`;
  byId("field-edit-retained-value").value = input.value;
  byId("field-edit-retained-message").textContent = "Conferindo a operação…";
  byId("field-edit-retained").hidden = false;
  closeFieldEdit();
  const pending = draft.save(payload), heading = byId(draft.heading);
  if (!draft.trigger.isConnected) heading.focus();
  await pending;
  if (fieldEditRetained === retained) {
    byId("field-edit-retained-message").textContent = "Rascunho preservado. Confira os dados atuais e o resultado da operação antes de editar novamente.";
    if (document.activeElement === heading) byId("field-edit-retained-heading").focus();
  }
  if (draft.session === sessionVersion && draft.owner === ledgerOwnerToken && document.activeElement === heading) {
    const buttons = byId(draft.list).querySelectorAll("button[data-field-edit-key]");
    Array.from(buttons).find(button => button.getAttribute("data-field-edit-key") === draft.key)?.focus();
  }
});

function clearBudgets(message) {
  budgetRows = null;
  byId("budget-alert").hidden = true;
  byId("budget-alert-summary").textContent = "";
  byId("budget-alert-above").hidden = true;
  byId("budget-alert-at").hidden = true;
  byId("budget-filters").hidden = true;
  for (const state of budgetFilters) {
    byId("budget-filter-" + state).ariaPressed = String(state === "all");
    byId("budget-count-" + state).textContent = "";
  }
  byId("budget-results").textContent = "";
  byId("budget-list").replaceChildren();
  byId("budget-empty").hidden = true;
  byId("budget-status").textContent = message;
}

function filterBudgets(selected) {
  if (!budgetRows) return;
  for (const state of budgetFilters) byId("budget-filter-" + state).ariaPressed = String(state === selected);
  const visible = budgetRows.filter(item => selected === "all" || item.state === selected);
  byId("budget-list").replaceChildren(...visible.map(item => item.row));
  byId("budget-results").textContent = selected === "all" ? "" : !visible.length
    ? "Nenhuma categoria nesta situação. Selecione Todas para ver a lista completa."
    : visible.length + " de " + budgetRows.length + (budgetRows.length === 1 ? " categoria" : " categorias");
}

for (const state of budgetFilters) {
  byId("budget-filter-" + state).addEventListener("click", () => filterBudgets(state));
}

for (const state of ["above", "at"]) {
  const shortcut = byId("budget-alert-" + state);
  shortcut.addEventListener("click", () => {
    if (!budgetRows || byId("budget-alert").hidden || shortcut.hidden) return;
    filterBudgets(state);
    byId("budget-filter-" + state).focus();
  });
}

function renderBudgets(budgets, groups, month) {
  if (!Array.isArray(budgets)) throw new Error("Orçamentos indisponíveis.");
  const byCategory = new Map();
  for (const budget of budgets) {
    if (!budget || !validCategoryReference(budget) || byCategory.has(budget.categoryId)
        || (budget.amountMinor !== null && (!Number.isSafeInteger(budget.amountMinor) || budget.amountMinor < 0 || budget.amountMinor > 99999999999))
        || (budget.revision !== null && (!Number.isSafeInteger(budget.revision) || budget.revision < 0))
        || (budget.amountMinor !== null && budget.revision === null)) throw new Error("Orçamento inválido.");
    byCategory.set(budget.categoryId, budget);
  }
  const amounts = new Map();
  for (const group of groups) {
    if (group.categoryId === null) continue;
    const budget = byCategory.get(group.categoryId);
    if (!budget || amounts.has(group.categoryId) || !Number.isSafeInteger(group.amountMinor)
        || budget.categoryName !== group.categoryName || budget.parentId !== group.parentId
        || budget.parentName !== group.parentName) throw new Error("Gastos incompatíveis com o orçamento.");
    amounts.set(group.categoryId, group.amountMinor);
  }
  if (!budgets.length) {
    clearBudgets("");
    byId("budget-empty").hidden = false;
    return;
  }
  const counts = {all:budgets.length, above:0, at:0, below:0, unset:0};
  let excess = 0n;
  const nodes = budgets.map((budget) => {
    if (budget.parentId !== null) {
      const parent = byCategory.get(budget.parentId);
      if (!parent || parent.parentId !== null || parent.categoryName !== budget.parentName) throw new Error("Categoria principal inválida.");
    }
    const spent = amounts.get(budget.categoryId) ?? 0;
    const label = categoryPath(budget.categoryName, budget.parentName);
    const row = document.createElement("li"); row.className = "category-item";
    const text = document.createElement("span");
    const limit = budget.amountMinor === null ? "Limite não definido" : `Limite ${formatCents(budget.amountMinor)}`;
    let comparison = "", state = "unset";
    if (budget.amountMinor !== null) {
      const remaining = BigInt(budget.amountMinor) - BigInt(spent);
      state = remaining < 0n ? "above" : remaining === 0n ? "at" : "below";
      if (state === "above") excess -= remaining;
      comparison = remaining < 0n ? ` · Acima do limite em ${formatBigCents(-remaining)}`
        : remaining === 0n ? " · Limite atingido" : spent < 0 ? ` · Diferença matemática para o limite ${formatBigCents(remaining)}` : ` · Restam ${formatBigCents(remaining)}`;
    }
    text.textContent = `${label} · Gasto líquido ${formatBalance(spent)} · ${limit}${comparison}`;
    const set = document.createElement("button"); set.type = "button"; set.className = "text-button"; set.textContent = "Definir limite";
    set.setAttribute("aria-label", `Definir orçamento de ${label}`);
    const key = `${month}:${budget.categoryId}`;
    set.setAttribute("data-field-edit-key", key);
    set.addEventListener("click", () => openFieldEdit({trigger: set, heading: "budget-heading", list: "budget-list", key,
      title: "Definir limite mensal", context: `${label} · ${month}`, label: "Limite em reais (zero é permitido)",
      value: budget.amountMinor === null ? "" : balanceInput(budget.amountMinor), inputMode: "decimal", parse: fieldEditBudget,
      current: () => budgetRows === nodes && month === byId("month").value,
      action: "BUDGET_SET", payload: amountMinor => ({month, categoryId: budget.categoryId, amountMinor, revision: budget.revision}),
      save: payload => saveBudget(payload.month, payload.categoryId, payload.amountMinor, payload.revision)}));
    const clear = document.createElement("button"); clear.type = "button"; clear.className = "text-button"; clear.textContent = "Remover limite";
    clear.setAttribute("aria-label", `Remover orçamento de ${label}`);
    clear.hidden = budget.amountMinor === null;
    clear.addEventListener("click", async () => {
      if (budgetRows !== nodes) return;
      if (window.confirm("Remover este limite mensal?")) await saveBudget(month, budget.categoryId, null, budget.revision);
    });
    row.append(text, set, clear);
    counts[state]++;
    return {row, state};
  });
  budgetRows = nodes;
  for (const state of budgetFilters) byId("budget-count-" + state).textContent = String(counts[state]);
  byId("budget-filters").hidden = false;
  byId("budget-empty").hidden = true;
  byId("budget-status").textContent = "";
  filterBudgets("all");
  byId("budget-alert-summary").textContent = counts.above || counts.at
    ? `Categorias: ${counts.above} acima do limite · ${counts.at} no limite · Excesso total ${formatBigCents(excess)}` : "";
  byId("budget-alert-above").hidden = !counts.above;
  byId("budget-alert-at").hidden = !counts.at;
  byId("budget-alert").hidden = !(counts.above || counts.at);
}

async function saveBudget(month, categoryId, amountMinor, revision) {
  const session = sessionVersion, operation = Symbol("budget");
  pendingBudgetMutations.add(operation);
  clearBudgets("Confirmando orçamento…");
  let ok, rejected = false;
  try {
    ok = await writeLedgerOperation("BUDGET_SET", {month, categoryId, amountMinor, revision}, {
      onRejected() {
        rejected = true;
        byId("form-message").textContent = "Alteração do limite rejeitada.";
      }
    });
  } catch (error) {
    if (session === sessionVersion) clearBudgets(error.message || "Orçamento não confirmado.");
    return;
  } finally {
    pendingBudgetMutations.delete(operation);
  }
  if (session !== sessionVersion) return;
  if (!ok && !rejected) {
    clearBudgets("Resultado não confirmado. Atualize o mês ou cancele a operação pendente.");
    return;
  }
  const refresh = loadMonth();
  const version = requestVersion;
  await refresh;
  if (rejected && session === sessionVersion && version === requestVersion && budgetRows && month === byId("month").value) {
    byId("budget-status").textContent = "Alteração do limite rejeitada. Confira os valores atualizados.";
  }
}

function renderMonthlyCategories(data, month, reconciled) {
  if (pendingCategoryAssignments.size || pendingParents.size || pendingCategoryMutations.size || pendingLedgerMutations.size) {
    return markCategoryReportUncertain();
  }
  try {
    renderCategoryReport(data.expensesByCategory, data.expensesMinor, reconciled ? categoryMovements(data) : null);
  } catch (error) {
    return markCategoryReportUncertain();
  }
  if (pendingBudgetMutations.size) return markBudgetUncertain();
  try {
    renderBudgets(data.budgets, data.expensesByCategory, month);
  } catch (error) {
    clearBudgets("Orçamento indisponível. Atualize o mês para tentar novamente.");
  }
}

function showLedgerSessionChanged() {
  // The session can still be valid for a different owner in another tab.
  showLogin(false);
  byId("login-message").textContent = "A sessão mudou. Entre novamente para conferir seus lançamentos.";
}

// Invalidate immediately on input, even if the user returns to the same value before change.
function clearMonth(message, dueCount = "A confirmar") {
  invalidateTransactionRows();
  closeFieldEdit("section");
  requestVersion++;
  const month = byId("month").value;
  clearEvolution(message ?? "Carregando evolução…");
  clearAccountReport(message ?? "Carregando resumo…");
  clearComposition(message ?? "Carregando cálculo…");
  clearRefunds(message ?? "Carregando estornos…");
  clearTransfers(message ?? "Carregando vínculos…");
  invalidateInvoiceDue(message ?? "Carregando faturas por vencimento…", message ? dueCount : "Carregando…");
  invoiceVersion++;
  byId("invoice-list").replaceChildren();
  byId("invoice-status").textContent = message ?? "Carregando faturas…";
  installmentVersion++;
  byId("installment-list").replaceChildren();
  byId("installment-status").textContent = message ?? "Carregando parcelas…";
  recurrenceVersion++;
  byId("recurrence-list").replaceChildren();
  byId("recurrence-status").textContent = message ?? "Carregando previsões…";
  monthTransactions = null;
  clearFilterSummary();
  if (filterMonth !== month) {
    filterMonth = month;
    clearTransactionFilters();
  }
  // Balances have their own dates. Keep confirmed accounts when a refresh is interrupted.
  if (loadingAccountVersion === accountVersion) renderBalanceCoverage();
  accountVersion++;
  categoryVersion++;
  pauseRenaming("account-list");
  pauseRenaming("category-list");
  suspendAssignmentFilters();
  globalMessage.hidden = true;
  byId("loading").hidden = !!message;
  byId("empty").hidden = true;
  byId("no-matches").hidden = true;
  byId("transaction-list").replaceChildren();
  byId("expenses").textContent = "—";
  byId("income").textContent = "—";
  byId("count").textContent = "—";
  byId("category-report-list").replaceChildren();
  byId("category-report-empty").hidden = true;
  byId("category-report-status").textContent = message ?? "Carregando resumo…";
  clearBudgets(message ?? "Carregando orçamento…");
}

// Another tab may settle more than one operation before this tab refreshes.
// Before retrying a new shared creation, settle this tab's previous form.
function pendingLedgerOperation(key) {
  const shared = localStorage.getItem(key);
  const local = pendingLedgerForm?.operation;
  if (shared?.startsWith("CREATE:") && local && local !== shared) return local;
  // Storage can be cleared without a key-specific event. Still resolve the observed receipt.
  return shared || ledgerExternalResolved || local || externalEntryNotice?.operation;
}

async function loadMonth() {
  setLedgerCancelTarget();
  if (externalEntryNotice) externalEntryNotice.missingReceipt = false;
  const month = byId("month").value;
  if (monthIndex(month) === null) {
    clearMonth(invalidMonth, "—");
    showError(invalidMonth);
    return;
  }
  clearMonth();
  const version = requestVersion, evolutionAtStart = evolutionVersion;
  try {
    // Only the first month may establish the ledger context.
    const load = ledgerOwnerToken ? fetchLedger : fetch;
    const response = await load(`/api/transactions?month=${encodeURIComponent(month)}`, {cache: "no-store"});
    if (version !== requestVersion) return;
    if (response.status === 401) { showLogin(); return; }
    if (!response.ok) throw new Error("Não foi possível carregar os lançamentos. Tente novamente.");
    const data = await response.json();
    if (version !== requestVersion) return;
    if (data.month !== month || data.currency !== "BRL") throw new Error("Não foi possível confirmar o mês e a moeda dos dados recebidos.");
    if (typeof data.ownerToken !== "string" || !/^[0-9a-f-]{36}$/.test(data.ownerToken)) throw new Error("Não foi possível confirmar o proprietário dos dados.");
    if (ledgerOwnerToken && data.ownerToken !== ledgerOwnerToken) {
      showLedgerSessionChanged();
      return;
    }
    ledgerOwnerToken = data.ownerToken;
    const ledgerKey = `gastos-ledger-operation:${ledgerOwnerToken}`;
    const pending = pendingLedgerOperation(ledgerKey);
    if (pending && !/^(?:(?:CREATE|EDIT|DELETE|CATEGORY|ACCOUNT|IMPORT|TRANSFER_LINK|TRANSFER_UNLINK):[0-9a-f-]{36}:[0-9a-f]{64}|(?:ACCOUNT_CREATE|ACCOUNT_EDIT|ACCOUNT_DELETE|ACCOUNT_BALANCE|REFUND_CREATE|REFUND_DELETE|GOAL_CREATE|GOAL_UPDATE|CATEGORY_CREATE|CATEGORY_RENAME|CATEGORY_DELETE|CATEGORY_PARENT):[0-9a-f-]{36}:[0-9a-f]{96}|BUDGET_SET:[0-9a-f-]{36}:[0-9a-f]{96}:[0-9]{4}-[0-9]{2}:[0-9a-f-]{36}:(?:n|[0-9]+))$/.test(pending)) throw new Error("Não foi possível verificar a operação pendente.");
    // A failed lookup must also block a retry from the tab that submitted the form.
    if (pending?.startsWith("CREATE:") && localStorage.getItem(ledgerKey) === pending) {
      observeEntryCreation(pending);
      ledgerRefreshRequired = true;
    }
    byId("category-recovery").hidden = !(pending && /^CATEGORY_(CREATE|RENAME|DELETE|PARENT):/.test(pending));
    if (byId("category-recovery").hidden) { categoryRecoveryPayload=null; byId("category-recovery-details").textContent=""; byId("category-recovery-retry").disabled=true; }
    byId("budget-recovery").hidden = !(pending && pending.startsWith("BUDGET_SET:"));
    if (pending && pending.startsWith("BUDGET_SET:")) { const parts = pending.split(":"); byId("budget-recovery-context").textContent = `Mês ${parts[3]} · categoria ${parts[4]} · revisão ${parts[5] === "n" ? "inicial" : parts[5]}.`; }
    if (pending) {
      const receipt = await fetchLedger(`/api/ledger-operations/${encodeURIComponent(pending.split(":")[1])}`, {cache: "no-store"});
      if (version !== requestVersion) return;
      if (receipt.status === 401) { showLogin(); return; }
      if (receipt.ok) {
        const result = await receipt.json();
        if (version !== requestVersion) return;
        if (!["APPLIED", "CANCELED"].includes(result.status) || (result.status === "APPLIED" && !["CREATE","EDIT","DELETE","CATEGORY","ACCOUNT","IMPORT","TRANSFER_LINK","TRANSFER_UNLINK","ACCOUNT_CREATE","ACCOUNT_EDIT","ACCOUNT_DELETE","ACCOUNT_BALANCE","REFUND_CREATE","REFUND_DELETE","GOAL_CREATE","GOAL_UPDATE","BUDGET_SET","CATEGORY_CREATE","CATEGORY_RENAME","CATEGORY_DELETE","CATEGORY_PARENT"].includes(result.action))) throw new Error("Recibo inválido.");
        if (!navigator.locks) throw new Error("Não foi possível verificar a operação pendente.");
        if (result.status === "APPLIED" && result.action !== pending.split(":")[0]) {
          let cleared = false;
          await navigator.locks.request("gastos-ledger-operation", async () => {
            if (version !== requestVersion || pendingLedgerOperation(ledgerKey) !== pending) return;
            if (localStorage.getItem(ledgerKey) === pending) localStorage.removeItem(ledgerKey);
            if (ledgerExternalResolved === pending) ledgerExternalResolved = null;
            resolvePendingForms(pending, "MISMATCH");
            cleared = true;
          });
          if (version !== requestVersion) return;
          if (cleared) byId("form-message").textContent = "Identificador já usado por outra operação. Confira os dados e envie novamente.";
          await loadMonth();
          return;
        }
        let sameForm = false, formSnapshot = null;
        if (result.status === "APPLIED" && result.action === "CREATE" && !editingEntry && pendingLedgerForm?.operation !== pending) {
          // A reload loses the in-memory snapshot. Compare the commitment and guard further typing.
          try {
            const body = currentLedgerCreatePayload();
            formSnapshot = inputSnapshot(entryFields);
            sameForm = await ledgerCommitment(pending.split(":")[1], body) === pending.split(":")[2];
          } catch { /* Preserve incomplete input. */ }
        }
        if (result.status === "APPLIED" && result.action === "ACCOUNT_CREATE") {
          const body = currentAccountCreatePayload(); formSnapshot = JSON.stringify(body);
          if (body.name.trim() && body.name.trim().length <= 80 && ["ACCOUNT", "WALLET"].includes(body.kind)) {
            const commitment = await accountCommitment(pending.split(":")[1], body, sessionVersion, ledgerOwnerToken, false);
            if (commitment.slice(0, 32) !== pending.split(":")[2].slice(0, 32)) throw new Error("Chave de confirmação indisponível; preserve a operação pendente.");
            sameForm = commitment === pending.split(":")[2];
          }
        }
        if (result.status === "APPLIED" && result.action === "REFUND_CREATE") { refundAmountTouched = false; refundConfirmedNotice = true; }
        let cleared = false;
        await navigator.locks.request("gastos-ledger-operation", async () => {
          if (version !== requestVersion || pendingLedgerOperation(ledgerKey) !== pending) return;
          const notice = externalEntryNotice?.operation === pending ? externalEntryNotice : resolvedEntryNotice;
          const changedAfterNotice = notice?.operation === pending && (notice.inputVersion !== entryInputVersion || notice.fields !== formSnapshot);
          if (sameForm && result.action === "CREATE" && !editingEntry && !changedAfterNotice
              && inputSnapshot(entryFields) === formSnapshot) {
            clearEntryForm();
          } else if (sameForm && result.action === "ACCOUNT_CREATE" && JSON.stringify(currentAccountCreatePayload()) === formSnapshot) {
            byId("account-name").value = "";
          }
          if (localStorage.getItem(ledgerKey) === pending) localStorage.removeItem(ledgerKey);
          if (ledgerExternalResolved === pending) ledgerExternalResolved = null;
          resolvePendingForms(pending, result.status);
          cleared = true;
        });
        if (version !== requestVersion) return;
        if (cleared) byId("form-message").textContent = result.status === "CANCELED" ? "Operação anterior cancelada." : "Operação anterior confirmada. Confira os lançamentos.";
        // A different receipt may have replaced this one while we waited for the lock.
        await loadMonth();
        return;
      }
      if (receipt.status !== 404) throw new Error("Não foi possível verificar a operação pendente.");
      if (pendingLedgerOperation(ledgerKey) !== pending) return loadMonth();
      if (localStorage.getItem(ledgerKey) !== pending) {
        throw new Error("Recibo ainda indisponível. Atualize o mês para tentar novamente.");
      }
      setLedgerCancelTarget(pending);
      if (externalEntryNotice?.operation === pending && ledgerExternalResolved !== pending) {
        externalEntryNotice.missingReceipt = true;
      }
      showApp();
      hideLedgerUntilResolved();
      clearEvolution("Evolução indisponível até confirmar a operação e atualizar o mês.");
      if (pending.startsWith("BUDGET_SET:")) loadBudgetReservation();
      const pendingCategory = /^CATEGORY_(CREATE|RENAME|DELETE|PARENT):/.test(pending);
      if (pendingCategory) loadCategoryReservation();
      if (pending.startsWith("GOAL_UPDATE:")) loadGoals(true);
      byId("form-message").textContent = pendingCategory
        ? "Totais indisponíveis. Confira a seção Retomar categoria não confirmada ou cancele a operação pendente."
        : "Operação não confirmada. Repita os mesmos dados ou cancele a operação pendente. Totais indisponíveis.";
      return;
    }
    ledgerRefreshRequired = false;
    const expenses = formatBalance(data.expensesMinor);
    const income = formatCents(data.incomeMinor);
    if (pendingAccountAssignments.size || pendingAccountMutations.size || pendingLedgerMutations.size) {
      clearAccountReport("Gastos por conta não confirmados. Atualize o mês.");
    } else {
      renderAccountReport(data.expensesByAccount, data.expensesMinor);
    }
    const reconciled = renderComposition(data);
    renderMonthlyCategories(data, month, reconciled);
    if (!Array.isArray(data.transactions)) throw new Error("Resposta de lançamentos inválida.");
    monthTransactions = data.transactions;
    renderTransactions(monthTransactions);
    for (const id of uncertainCategories) {
      if (!pendingCategoryAssignments.has(id)) uncertainCategories.delete(id);
    }
    for (const id of uncertainAccounts) {
      if (!pendingAccountAssignments.has(id)) uncertainAccounts.delete(id);
    }
    applyTransactionFilters();
    byId("expenses").textContent = expenses;
    byId("income").textContent = income;
    showApp();
    if (typeof window !== "undefined" && window.location?.origin) startPassport();
    if (evolutionAtStart === evolutionVersion && byId("month").value === month) refreshEvolution();
    loadCategories();
    loadAccounts();
    loadGoals();
    const transfersAtStart = transferVersion;
    cancelTransferLoad = deferSectionLoad("transfer", loadTransfers,
      () => transfersAtStart === transferVersion && !pendingAccountMutations.size);
    if (Array.isArray(data.refunds)) {
      renderRefunds(data.refunds);
      const refundsAtStart = refundVersion;
      cancelRefundLoad = deferSectionLoad("refund", loadRefundCandidates,
        () => refundsAtStart === refundVersion);
    } else clearRefunds("Estornos indisponíveis. Atualize o mês.");
    loadRecurrences(month);
    loadInstallments();
    loadInvoices();
  } catch (error) {
    if (version === requestVersion) {
      clearMonth("Dados indisponíveis. Atualize o mês para tentar novamente.", "Indisponível");
      if (authenticated) showError(error.message || "Falha ao carregar os dados.");
      else { showLogin(); byId("login-message").textContent = error.message || "Falha ao carregar os dados."; }
    }
  } finally {
    if (version === requestVersion) byId("loading").hidden = true;
  }
}

function clearEvolution(message) {
  evolutionVersion++;
  byId("evolution-totals").hidden = true;
  byId("evolution-expenses").textContent = "";
  byId("evolution-income").textContent = "";
  byId("evolution-list").replaceChildren();
  byId("evolution-status").textContent = message;
}

function monthFromIndex(index) {
  return `${String(Math.floor(index / 12) + 1).padStart(4, "0")}-${String(index % 12 + 1).padStart(2, "0")}`;
}

function evolutionMonths(start, end) {
  const first = monthIndex(start), last = monthIndex(end);
  if (first === null || last === null) throw new Error(invalidMonth);
  if (last < first || last - first > 11) throw new Error("Escolha um período em ordem de até 12 meses.");
  return Array.from({length: last - first + 1}, (_, i) => monthFromIndex(first + i));
}

function selectEvolutionSpan(size) {
  evolutionSpan = size;
  for (const span of evolutionShortcuts) byId("evolution-" + span).ariaPressed = String(span === size);
}

function refreshEvolution() {
  if (evolutionSpan !== null) {
    const end = byId("month").value;
    try {
      const last = monthIndex(end);
      if (last === null) throw new Error(invalidMonth);
      const first = last - evolutionSpan + 1;
      if (first < 0) throw new Error("Esse período começa antes de janeiro de 0001. Escolha um intervalo menor.");
      byId("evolution-start").value = monthFromIndex(first);
      byId("evolution-end").value = end;
    } catch (error) {
      byId("evolution-start").value = "";
      byId("evolution-end").value = end;
      clearEvolution(error.message);
      return;
    }
  }
  return loadEvolution();
}

function evolutionCents(value, income = false) {
  if (typeof value !== "string" || !/^(?:0|-?[1-9]\d{0,18})$/.test(value)) throw new Error("Valor de evolução inválido.");
  const cents = BigInt(value);
  if (cents < -9223372036854775808n || cents > 9223372036854775807n || (income && cents < 0n)) throw new Error("Valor de evolução fora do intervalo.");
  return cents;
}

function evolutionAmount(cents) {
  return cents < 0n ? `- ${formatBigCents(-cents)}` : formatBigCents(cents);
}

function evolutionValue(label, cents, scale, style) {
  const group = document.createElement("div");
  group.className = "evolution-value " + style;
  const name = document.createElement("span");
  name.textContent = label;
  const amount = document.createElement("strong");
  amount.textContent = evolutionAmount(cents);
  const bar = document.createElement("meter");
  bar.setAttribute("aria-hidden", "true");
  bar.max = 10000;
  const magnitude = cents < 0n ? -cents : cents;
  bar.value = Number(magnitude * 10000n / scale);
  group.append(name, amount, bar);
  return group;
}

function renderEvolution(months, expected) {
  let expenses = 0n, income = 0n, scale = 1n, recorded = 0;
  const values = months.map((item, index) => {
    if (!item || item.month !== expected[index] || typeof item.hasRecords !== "boolean") throw new Error("Resposta de evolução inválida.");
    if (!item.hasRecords) {
      if (item.expensesMinor !== null || item.incomeMinor !== null) throw new Error("Resposta de evolução inválida.");
      return null;
    }
    const spent = evolutionCents(item.expensesMinor), earned = evolutionCents(item.incomeMinor, true);
    recorded++;
    expenses += spent;
    income += earned;
    const magnitude = spent < 0n ? -spent : spent;
    if (magnitude > scale) scale = magnitude;
    if (earned > scale) scale = earned;
    return {spent, earned};
  });
  const names = ["Jan", "Fev", "Mar", "Abr", "Mai", "Jun", "Jul", "Ago", "Set", "Out", "Nov", "Dez"];
  const rows = values.map((value, index) => {
    const row = document.createElement("li");
    const date = document.createElement("time");
    date.dateTime = expected[index];
    date.textContent = `${names[Number(date.dateTime.slice(5)) - 1]} ${date.dateTime.slice(0, 4)}`;
    row.append(date);
    if (!value) {
      const absent = document.createElement("span");
      absent.className = "evolution-absent";
      absent.textContent = "Sem movimentos ativos registrados";
      row.append(absent);
    } else {
      const negative = value.spent < 0n;
      row.append(
        evolutionValue(negative ? "Estornos acima dos gastos" : "Gasto líquido", value.spent, scale,
          negative ? "evolution-refunds" : "evolution-spend"),
        evolutionValue("Receita", value.earned, scale, "evolution-revenue")
      );
    }
    if (index > 0) {
      const comparison = document.createElement("span");
      comparison.className = "evolution-comparison";
      const previous = values[index - 1];
      if (!value || !previous) {
        comparison.textContent = "Comparação indisponível por falta de movimentos em um dos meses.";
      } else {
        const difference = value.spent - previous.spent;
        comparison.textContent = difference === 0n ? "Mesmo gasto líquido do mês anterior."
          : `${formatBigCents(difference < 0n ? -difference : difference)} a ${difference < 0n ? "menos" : "mais"} que no mês anterior.`;
      }
      row.append(comparison);
    }
    return row;
  });
  if (recorded) {
    byId("evolution-expenses").textContent = evolutionAmount(expenses);
    byId("evolution-income").textContent = evolutionAmount(income);
    byId("evolution-totals").hidden = false;
  }
  byId("evolution-list").replaceChildren(...rows);
  const count = (n) => n === 1 ? "1 mês" : `${n} meses`;
  byId("evolution-status").textContent = `${count(recorded)} com registros · ${count(values.length - recorded)} sem registros. Só entram os registros do aplicativo.`;
}

async function loadEvolution() {
  clearEvolution("Carregando evolução…");
  const version = evolutionVersion, ledgerVersion = requestVersion, session = sessionVersion, owner = ledgerOwnerToken;
  const start = byId("evolution-start").value, end = byId("evolution-end").value;
  const reference = byId("month").value;
  let expected;
  try { expected = evolutionMonths(start, end); }
  catch (error) { byId("evolution-status").textContent = error.message; return; }
  if (!owner || ledgerHasPendingOperation() || pendingLedgerMutations.size) { byId("evolution-status").textContent = "Evolução indisponível até confirmar a operação e atualizar o mês."; return; }
  const current = () => version === evolutionVersion && ledgerVersion === requestVersion && session === sessionVersion
    && owner === ledgerOwnerToken && reference === byId("month").value && start === byId("evolution-start").value && end === byId("evolution-end").value;
  const stale = () => {
    if (current() && !ledgerHasPendingOperation() && !pendingLedgerMutations.size) return false;
    if (version === evolutionVersion && session === sessionVersion) clearEvolution("Evolução não confirmada. Atualize o mês e consulte novamente.");
    return true;
  };
  try {
    const response = await fetchLedger(`/api/evolution?start=${encodeURIComponent(start)}&end=${encodeURIComponent(end)}`, {cache: "no-store"});
    if (stale()) return;
    if (response.status === 401) { showLogin(); return; }
    if (!response.ok) throw new Error("Evolução indisponível ou valor fora do intervalo suportado.");
    const report = await response.json();
    if (stale()) return;
    if (!report || report.start !== start || report.end !== end || report.currency !== "BRL" || !Array.isArray(report.months) || report.months.length !== expected.length) throw new Error("Resposta de evolução inválida.");
    renderEvolution(report.months, expected);
  } catch (error) { if (!stale()) clearEvolution(error.message || "Evolução indisponível."); }
}

for (const size of evolutionShortcuts) {
  byId("evolution-" + size).addEventListener("click", () => { selectEvolutionSpan(size); return refreshEvolution(); });
}
for (const id of ["evolution-start", "evolution-end"]) {
  const edit = () => { selectEvolutionSpan(null); clearEvolution("Período alterado. Consulte novamente."); };
  byId(id).addEventListener("input", edit);
  byId(id).addEventListener("change", edit);
}
byId("evolution-form").addEventListener("submit", (event) => { event.preventDefault(); return loadEvolution(); });

function selectedRefundOriginal() {
  if (!ledgerOwnerToken || refundCandidateOwner !== ledgerOwnerToken) return null;
  const selected = byId("refund-original").value;
  return refundCandidates.find((row) => row.id === selected) || null;
}

function updateRefundSubmit() {
  byId("refund-submit").disabled = !refundAmountTouched || !selectedRefundOriginal() || ledgerHasPendingOperation();
}

function renderRefundSelection() {
  const row = selectedRefundOriginal();
  const summary = byId("refund-selection");
  if (!row) summary.hidden = true;
  byId("refund-selection-description").textContent = row ? row.description : "";
  byId("refund-selection-kind").textContent = row ? kinds[row.kind] : "";
  byId("refund-selection-reference").textContent = row ? row.id : "";
  byId("refund-selection-date").textContent = row ? row.date.split("-").reverse().join("/") : "";
  byId("refund-selection-original").textContent = row ? formatCents(row.amountMinor) : "";
  byId("refund-selection-refunded").textContent = row ? formatCents(row.refundedMinor) : "";
  byId("refund-selection-available").textContent = row ? formatCents(row.amountMinor - row.refundedMinor) : "";
  summary.hidden = !row;
  updateRefundSubmit();
}

byId("refund-original").addEventListener("change", renderRefundSelection);

function deferSectionLoad(name, load, current) {
  const section = byId(name + "-heading").closest?.("section");
  let observer, done = false;

  function cancel() {
    if (done) return;
    done = true;
    section?.removeEventListener("focusin", start);
    observer?.disconnect();
  }

  function start() {
    if (done) return;
    cancel();
    if (current() && !ledgerHasPendingOperation()) load();
    else byId(name + "-status").textContent = "Lista indisponível. Atualize o mês.";
  }

  if (!section || typeof IntersectionObserver !== "function" || section.contains(document.activeElement)) {
    start();
    return cancel;
  }
  byId(name + "-status").textContent = "A lista será carregada ao se aproximar desta seção ou ao entrar nela pelo teclado.";
  section.addEventListener("focusin", start);
  try {
    observer = new IntersectionObserver(entries => {
      if (entries.some(entry => entry.isIntersecting)) start();
    }, {rootMargin: "300px 0px"});
    observer.observe(section);
  } catch {
    start();
  }
  return cancel;
}

function clearRefundCandidates() {
  refundCandidates = [];
  refundCandidateOwner = null;
  const select = byId("refund-original");
  select.replaceChildren();
  select.value = "";
  select.disabled = true;
  byId("refund-prev").disabled = true;
  byId("refund-next").disabled = true;
  renderRefundSelection();
}

function clearRefunds(message) {
  cancelRefundLoad?.();
  cancelRefundLoad = null;
  refundVersion++;
  refundOffset = 0;
  clearRefundCandidates();
  byId("refund-list").replaceChildren();
  byId("refund-status").textContent = message;
}

function renderRefunds(refunds) {
  const session = sessionVersion;
  const rows = refunds.map((refund) => {
    if (typeof refund.id !== "string" || typeof refund.originalId !== "string" || typeof refund.originalDescription !== "string" || !validBalanceDate(refund.date) || !validBalanceDate(refund.originalDate) || !Number.isSafeInteger(refund.amountMinor) || refund.amountMinor < 1 || !Number.isSafeInteger(refund.originalAmountMinor) || refund.originalAmountMinor < 1 || !["EXPENSE", "CARD_PURCHASE"].includes(refund.originalKind) || typeof refund.voided !== "boolean") throw new Error("Lista de estornos inválida.");
    const row = document.createElement("li"), label = document.createElement("span"), button = document.createElement("button");
    label.textContent = `${refund.date} · Estorno ${formatCents(refund.amountMinor)}${refund.voided ? " · Desfeito, não afeta o total" : ""} · original ${refund.originalDate}, ${refund.originalDescription}, ${formatCents(refund.originalAmountMinor)} · lançamento ${refund.originalId}`;
    button.type = "button"; button.className = "text-button"; button.textContent = "Desfazer estorno"; button.hidden = refund.voided;
    button.addEventListener("click", async () => {
      const version = refundVersion; button.disabled = true;
      try { const ok = await writeLedgerOperation("REFUND_DELETE", {action: "REFUND_DELETE", refundId: refund.id}); if (session !== sessionVersion) return; if (ok) await loadMonth(); else byId("refund-status").textContent = "Resultado não confirmado; atualize o mês ou cancele a operação pendente."; }
      catch (error) { if (session === sessionVersion) { byId("refund-status").textContent = error.message || "Não foi possível desfazer o estorno."; try { if (version === refundVersion && !ledgerHasPendingOperation()) button.disabled = false; } catch (ignored) { /* Refresh if state is unavailable. */ } } }
    });
    row.append(label, button); return row;
  });
  byId("refund-list").replaceChildren(...rows);
}

async function loadRefundCandidates() {
  const version = ++refundVersion, session = sessionVersion, owner = ledgerOwnerToken;
  const current = () => version === refundVersion && session === sessionVersion && owner === ledgerOwnerToken;
  clearRefundCandidates();
  if (!owner || ledgerHasPendingOperation()) return;
  byId("refund-status").textContent = "Carregando lançamentos para estorno…";
  try {
    const response = await fetchLedger(`/api/refunds/candidates?offset=${refundOffset}`, {cache: "no-store"});
    if (!current()) return;
    if (response.status === 401) { showLogin(); return; }
    if (!response.ok) throw new Error("Candidatos de estorno indisponíveis.");
    const page = await response.json();
    if (!current() || ledgerHasPendingOperation()) return;
    if (!Array.isArray(page?.candidates) || page.candidates.length > 200 || typeof page.more !== "boolean") {
      throw new Error("Candidatos de estorno inválidos.");
    }
    const ids = new Set();
    const options = page.candidates.map((row) => {
      if (typeof row?.id !== "string" || !row.id.trim() || ids.has(row.id)
          || !["EXPENSE", "CARD_PURCHASE"].includes(row.kind)
          || typeof row.date !== "string" || !validBalanceDate(row.date)
          || typeof row.description !== "string" || !row.description.trim()
          || !Number.isSafeInteger(row.amountMinor) || !Number.isSafeInteger(row.refundedMinor)
          || row.amountMinor < 1 || row.refundedMinor < 0 || row.refundedMinor >= row.amountMinor
          || !Number.isSafeInteger(row.revision) || row.revision < 0) {
        throw new Error("Candidatos de estorno inválidos.");
      }
      ids.add(row.id);
      const option = document.createElement("option");
      option.value = row.id;
      option.textContent = `${kinds[row.kind]} · ${row.date.split("-").reverse().join("/")} · ${formatCents(row.amountMinor)} · ${row.description} · já estornado ${formatCents(row.refundedMinor)} · ${row.id}`;
      return option;
    });
    const placeholder = document.createElement("option");
    placeholder.value = "";
    placeholder.textContent = options.length ? "Selecione o lançamento" : "Nenhum lançamento disponível";
    const select = byId("refund-original");
    select.replaceChildren(placeholder, ...options);
    select.value = "";
    select.disabled = !options.length;
    refundCandidates = page.candidates;
    refundCandidateOwner = owner;
    byId("refund-prev").disabled = refundOffset === 0;
    byId("refund-next").disabled = !page.more;
    byId("refund-status").textContent = refundConfirmedNotice ? "Estorno anterior confirmado. Confira-o no mês informado e edite o valor antes de registrar outro." : "Confira o original e informe data e valor do estorno.";
  } catch (error) {
    if (!current()) return;
    clearRefundCandidates();
    byId("refund-prev").disabled = refundOffset === 0;
    byId("refund-status").textContent = "Não foi possível carregar os lançamentos para estorno. Atualize o mês.";
  }
}

for (const [id, direction] of [["refund-prev", -1], ["refund-next", 1]]) byId(id).addEventListener("click", () => {
  if (byId(id).disabled) return;
  refundOffset = Math.max(0, refundOffset + direction * 200);
  byId("refund-submit").disabled = true; byId("refund-prev").disabled = true; byId("refund-next").disabled = true;
  loadRefundCandidates();
});

byId("refund-submit").addEventListener("click", async () => {
  if (!refundAmountTouched) { byId("refund-status").textContent = "Edite o valor antes de registrar outro estorno."; return; }
  const original = selectedRefundOriginal();
  if (!original) { byId("refund-status").textContent = "Selecione o lançamento original."; return; }
  const date = byId("refund-date").value, raw = byId("refund-amount").value;
  let amountMinor;
  try { amountMinor = parseCents(raw); if (!validBalanceDate(date) || date < original.date) throw new Error("Informe data válida igual ou posterior à compra."); if (amountMinor > original.amountMinor - original.refundedMinor) throw new Error("O valor supera a parcela ainda não estornada."); }
  catch (error) { byId("refund-status").textContent = error.message; return; }
  const session = sessionVersion, version = refundVersion;
  refundAmountTouched = false;
  byId("form-message").textContent = "";
  byId("refund-submit").disabled = true;
  try {
    const ok = await writeLedgerOperation("REFUND_CREATE", {action: "REFUND_CREATE", originalId: original.id, revision: original.revision, date, amountMinor});
    if (session !== sessionVersion) return;
    if (ok) { if (byId("refund-amount").value === raw) byId("refund-amount").value = ""; await loadMonth(); }
    else byId("refund-status").textContent = byId("form-message").textContent.startsWith("Operação rejeitada.") ? "Estorno rejeitado. Atualize o mês e confira os dados." : "Resultado não confirmado; atualize o mês ou cancele a operação pendente.";
  } catch (error) { if (session === sessionVersion) { byId("refund-status").textContent = error.message || "Não foi possível registrar o estorno."; if (version === refundVersion && !ledgerHasPendingOperation()) { refundAmountTouched = true; updateRefundSubmit(); } } }
});

byId("refund-amount").addEventListener("input", () => {
  refundAmountTouched = true; refundConfirmedNotice = false;
  updateRefundSubmit();
});

function suspendTransferControls() {
  for (const id of ["transfer-first", "transfer-second", "transfer-link", "transfer-candidates-prev",
    "transfer-candidates-next", "transfer-links-prev", "transfer-links-next"]) byId(id).disabled = true;
  byId("transfer-list").replaceChildren();
}

function checkedTransferMembers(snapshot) {
  const invalid = () => { throw new Error("Não foi possível conferir os vínculos."); };
  const text = value => typeof value === "string" && value.trim().length > 0;
  const amount = value => Number.isSafeInteger(value) && value > 0 && value <= 99999999999;
  if (!Array.isArray(snapshot?.candidates) || snapshot.candidates.length > 200
      || !Array.isArray(snapshot.links) || snapshot.links.length > 200
      || typeof snapshot.moreCandidates !== "boolean" || typeof snapshot.moreLinks !== "boolean") invalid();
  const linked = new Set(), linkIds = new Set(), candidateIds = new Set();
  for (const link of snapshot.links) {
    if (!text(link?.id) || linkIds.has(link.id) || !amount(link.amountMinor)) invalid();
    linkIds.add(link.id);
    for (const side of ["first", "second"]) {
      const id = link[side + "Id"], date = link[side + "Date"];
      if (!text(id) || linked.has(id) || !text(date) || !validBalanceDate(date)
          || !text(link[side + "Description"]) || !text(link[side + "Account"])) invalid();
      linked.add(id);
    }
  }
  for (const item of snapshot.candidates) {
    if (!text(item?.id) || linked.has(item.id) || candidateIds.has(item.id)
        || !text(item.description) || !text(item.accountName) || !text(item.date) || !validBalanceDate(item.date)
        || !amount(item.amountMinor) || !Number.isSafeInteger(item.revision) || item.revision < 0) invalid();
    candidateIds.add(item.id);
  }
  return linked;
}

function clearTransfers(message) {
  cancelTransferLoad?.();
  cancelTransferLoad = null;
  transferVersion++; transferCandidates = [];
  transferCandidateOffset = 0; transferLinkOffset = 0; transferFirst = null; transferSecond = null;
  byId("transfer-first").replaceChildren(); byId("transfer-second").replaceChildren();
  suspendTransferControls();
  byId("transfer-status").textContent = message;
}

async function loadTransfers() {
  const version = ++transferVersion, session = sessionVersion, owner = ledgerOwnerToken;
  const current = () => version === transferVersion && session === sessionVersion && owner === ledgerOwnerToken;
  const blocked = () => !owner || pendingAccountMutations.size || ledgerHasPendingOperation();
  const unavailable = "Vínculos indisponíveis enquanto a operação não puder ser confirmada.";
  if (blocked()) { clearTransfers(unavailable); return; }
  suspendTransferControls();
  byId("transfer-status").textContent = "Carregando vínculos…";
  try {
    const response = await fetchLedger(`/api/transfers?candidateOffset=${transferCandidateOffset}&linkOffset=${transferLinkOffset}`, {cache: "no-store"});
    if (!current()) return;
    if (response.status === 401) { showLogin(); return; }
    if (!response.ok) throw new Error("Vínculos indisponíveis. Atualize o mês.");
    const snapshot = await response.json();
    if (!current()) return;
    if (blocked()) { clearTransfers(unavailable); return; }
    const linked = checkedTransferMembers(snapshot);
    transferCandidates = [...snapshot.candidates];
    let changed = false;
    function retain(selected) {
      if (!selected) return null;
      const latest = transferCandidates.find(row => row.id === selected.id);
      if (linked.has(selected.id) || (latest && ["revision", "date", "amountMinor", "accountName", "description"]
          .some(field => selected[field] !== latest[field]))) {
        changed = true;
        return null;
      }
      if (!latest) transferCandidates.push(selected);
      return latest || selected;
    }
    transferFirst = retain(transferFirst);
    transferSecond = retain(transferSecond);
    for (const id of ["transfer-first", "transfer-second"]) {
      const select = byId(id); select.replaceChildren();
      const placeholder = document.createElement("option"); placeholder.value = ""; placeholder.textContent = "Selecione um lançamento"; select.append(placeholder);
      for (const row of transferCandidates) {
        const option = document.createElement("option"); option.value = row.id;
        option.textContent = `${row.date} · ${row.description} · ${row.accountName} · ${formatCents(row.amountMinor)} · ${row.id}`;
        select.append(option);
      }
      select.value = (id === "transfer-first" ? transferFirst : transferSecond)?.id || "";
      select.disabled = transferCandidates.length === 0;
    }
    byId("transfer-list").replaceChildren();
    for (const link of snapshot.links) {
      const item = document.createElement("li"), label = document.createElement("span"), button = document.createElement("button");
      label.textContent = `${link.firstDate} · ${link.firstDescription} (${link.firstAccount}, ${link.firstId}) ↔ ${link.secondDate} · ${link.secondDescription} (${link.secondAccount}, ${link.secondId}) · ${formatCents(link.amountMinor)}`;
      button.type = "button"; button.textContent = "Desfazer vínculo";
      button.addEventListener("click", async () => {
        if (button.disabled || !current() || blocked()) return;
        button.disabled = true;
        try { const ok = await writeLedgerOperation("TRANSFER_UNLINK", {action: "TRANSFER_UNLINK", linkId: link.id}); if (session !== sessionVersion) return; if (ok) await loadMonth(); else byId("transfer-status").textContent = "Resultado não confirmado; atualize o mês ou cancele a operação pendente."; }
        catch (error) { if (session === sessionVersion) { byId("transfer-status").textContent = error.message || "Não foi possível desfazer o vínculo."; try { if (version === transferVersion && !localStorage.getItem(`gastos-ledger-operation:${ledgerOwnerToken}`)) button.disabled = false; } catch (ignored) { /* Refresh when storage cannot be checked. */ } } }
      });
      item.append(label, button); byId("transfer-list").append(item);
    }
    byId("transfer-link").disabled = transferCandidates.length < 2;
    byId("transfer-candidates-prev").disabled = transferCandidateOffset === 0;
    byId("transfer-candidates-next").disabled = !snapshot.moreCandidates;
    byId("transfer-links-prev").disabled = transferLinkOffset === 0;
    byId("transfer-links-next").disabled = !snapshot.moreLinks;
    byId("transfer-status").textContent = changed
      ? "Um lançamento mudou ou já foi vinculado. Confira os dados e selecione novamente."
      : "Selecione os dois lançamentos e confirme a associação. Datas e direção não são inferidas.";
  } catch {
    if (current()) clearTransfers("Não foi possível conferir os vínculos. Atualize o mês.");
  }
}

byId("transfer-link").addEventListener("click", async () => {
  if (byId("transfer-link").disabled || pendingAccountMutations.size || ledgerHasPendingOperation()) return;
  const first = transferCandidates.find((row) => row.id === byId("transfer-first").value);
  const second = transferCandidates.find((row) => row.id === byId("transfer-second").value);
  if (!first || !second || first.id === second.id) { byId("transfer-status").textContent = "Selecione dois lançamentos diferentes."; return; }
  const session = sessionVersion, version = transferVersion;
  byId("transfer-link").disabled = true;
  try {
    const ok = await writeLedgerOperation("TRANSFER_LINK", {action: "TRANSFER_LINK", firstId: first.id, firstRevision: first.revision, secondId: second.id, secondRevision: second.revision});
    if (session !== sessionVersion) return;
    if (ok) await loadMonth(); else byId("transfer-status").textContent = "Resultado não confirmado; atualize o mês ou cancele a operação pendente.";
  } catch (error) {
    if (session === sessionVersion) {
      byId("transfer-status").textContent = error.message || "Não foi possível vincular os lançamentos.";
      try { if (version === transferVersion && !localStorage.getItem(`gastos-ledger-operation:${ledgerOwnerToken}`)) byId("transfer-link").disabled = false; } catch (ignored) { /* Refresh when storage cannot be checked. */ }
    }
  }
});

for (const [id, direction, candidates] of [["transfer-candidates-prev", -1, true], ["transfer-candidates-next", 1, true], ["transfer-links-prev", -1, false], ["transfer-links-next", 1, false]]) {
  byId(id).addEventListener("click", () => {
    if (byId(id).disabled) return;
    transferFirst = transferCandidates.find((row) => row.id === byId("transfer-first").value) || null;
    transferSecond = transferCandidates.find((row) => row.id === byId("transfer-second").value) || null;
    if (candidates) transferCandidateOffset = Math.max(0, transferCandidateOffset + direction * 200);
    else transferLinkOffset = Math.max(0, transferLinkOffset + direction * 200);
    loadTransfers();
  });
}

function inputSnapshot(ids) {
  return JSON.stringify(ids.map(id => {
    const field = byId(id);
    return [field.value, Boolean(field.validity?.badInput)];
  }));
}

const recurrenceFields = ["recurrence-name", "recurrence-kind", "recurrence-amount",
  "recurrence-day", "recurrence-start", "recurrence-end"];

function hasRecurrenceDraft() {
  if (byId("recurrence-kind").value === "INCOME") return true;
  return ["name", "amount", "day", "start", "end"].some((name) => {
    const field = byId("recurrence-" + name);
    return field.value !== "" || field.validity?.badInput;
  });
}

function updateRecurrenceCancel() {
  const cancel = byId("recurrence-cancel");
  cancel.textContent = editingRecurrence ? "Cancelar edição" : "Descartar rascunho";
  cancel.hidden = !editingRecurrence && (Boolean(recurrencePendingCreate) || !hasRecurrenceDraft());
}

function resetRecurrenceForm() {
  editingRecurrence = null;
  byId("recurrence-form").reset();
  byId("recurrence-submit").textContent = "Adicionar recorrência";
  updateRecurrenceCancel();
}

byId("recurrence-form").addEventListener("input", updateRecurrenceCancel);
byId("recurrence-form").addEventListener("change", updateRecurrenceCancel);

async function loadRecurrences(month) {
  const version = ++recurrenceVersion;
  const session = sessionVersion;
  if (monthIndex(month) === null) {
    byId("recurrence-list").replaceChildren();
    byId("recurrence-status").textContent = invalidMonth;
    return;
  }
  if (recurrenceWriting) {
    byId("recurrence-status").textContent = "Previsões não confirmadas. Aguarde o resultado.";
    return;
  }
  try {
    const response = await fetchLedger(`/api/recurrences?month=${encodeURIComponent(month)}`, {cache: "no-store"});
    if (version !== recurrenceVersion || session !== sessionVersion) return;
    if (response.status === 401) { showLogin(); return; }
    if (!response.ok) throw new Error("Previsões indisponíveis.");
    const data = await response.json();
    if (version !== recurrenceVersion || session !== sessionVersion) return;
    if (data.month !== month || data.currency !== "BRL" || !Array.isArray(data.rules)) throw new Error("Previsões inválidas.");
    const rows = data.rules.map((rule) => {
      if (typeof rule.id !== "string" || typeof rule.requestId !== "string" || typeof rule.name !== "string" || !["EXPENSE", "INCOME"].includes(rule.kind)
          || !Number.isSafeInteger(rule.amountMinor) || rule.amountMinor < 1 || rule.amountMinor > 99999999999
          || !Number.isInteger(rule.day) || rule.day < 1 || rule.day > 31 || typeof rule.startMonth !== "string"
          || (rule.endMonth !== null && typeof rule.endMonth !== "string") || typeof rule.active !== "boolean"
          || !Number.isSafeInteger(rule.revision) || rule.revision < 0
          || (rule.forecastDate !== null && (!validBalanceDate(rule.forecastDate) || !rule.forecastDate.startsWith(month + "-")))) throw new Error("Previsões inválidas.");
      const row = document.createElement("li"); row.className = "category-item";
      const text = document.createElement("span");
      const date = rule.forecastDate === null ? (rule.active ? "Sem previsão neste mês" : "Regra desativada")
        : `Estimativa para ${rule.forecastDate.split("-").reverse().join("/")}`;
      text.textContent = `${rule.name} · ${rule.kind === "EXPENSE" ? "Despesa" : "Receita"} · ${formatCents(rule.amountMinor)} · ${date}`;
      const edit = document.createElement("button"); edit.type = "button"; edit.className = "text-button"; edit.textContent = "Editar";
      edit.setAttribute("aria-label", `Editar recorrência ${rule.name}`);
      edit.addEventListener("click", () => {
        if (recurrenceWriting || recurrencePendingCreate) return;
        if (editingRecurrence) {
          byId("recurrence-message").textContent = "Salve ou cancele a edição antes de editar outra regra.";
          return;
        }
        if (hasRecurrenceDraft()) {
          updateRecurrenceCancel();
          byId("recurrence-message").textContent = "Adicione ou descarte o rascunho antes de editar outra recorrência.";
          byId("recurrence-name").focus();
          return;
        }
        editingRecurrence = rule;
        byId("recurrence-message").textContent = "";
        byId("recurrence-name").value = rule.name;
        byId("recurrence-kind").value = rule.kind;
        byId("recurrence-amount").value = balanceInput(rule.amountMinor);
        byId("recurrence-day").value = String(rule.day);
        byId("recurrence-start").value = rule.startMonth;
        byId("recurrence-end").value = rule.endMonth || "";
        byId("recurrence-submit").textContent = "Salvar recorrência";
        updateRecurrenceCancel();
        byId("recurrence-name").focus();
      });
      const toggle = document.createElement("button"); toggle.type = "button"; toggle.className = "text-button";
      toggle.textContent = rule.active ? "Desativar" : "Ativar";
      toggle.setAttribute("aria-label", `${toggle.textContent} recorrência ${rule.name}`);
      toggle.addEventListener("click", async () => {
        if (recurrenceWriting || recurrencePendingCreate) return;
        if (editingRecurrence) {
          byId("recurrence-message").textContent = "Salve ou cancele a edição antes de alterar outra regra.";
          return;
        }
        await writeRecurrence(rule.id, {name: rule.name, kind: rule.kind, amountMinor: rule.amountMinor, day: rule.day,
          startMonth: rule.startMonth, endMonth: rule.endMonth, active: !rule.active, revision: rule.revision}, {preserveForm: true});
      });
      row.append(text, edit, toggle);
      return row;
    });
    byId("recurrence-list").replaceChildren(...rows);
    byId("recurrence-status").textContent = rows.length ? "" : "Nenhuma recorrência cadastrada.";
    if (recurrencePendingCreate && data.rules.some((rule) => rule.requestId === recurrencePendingCreate.key)) {
      try {
        if (inputSnapshot(recurrenceFields) === recurrencePendingCreate.fields
            && JSON.stringify(recurrenceFormPayload()) === recurrencePendingCreate.body) resetRecurrenceForm();
      } catch (error) {
        // Preserve incomplete or changed input while confirming the earlier submission.
      }
      recurrencePendingCreate = null;
      updateRecurrenceCancel();
      byId("recurrence-message").textContent = "Recorrência anterior confirmada na lista.";
    }
  } catch (error) {
    if (version !== recurrenceVersion || session !== sessionVersion) return;
    byId("recurrence-list").replaceChildren();
    byId("recurrence-status").textContent = "Previsões indisponíveis. Atualize o mês.";
  }
}

async function writeRecurrence(id, payload, {preserveForm = false} = {}) {
  const session = sessionVersion;
  const body = JSON.stringify(payload);
  const message = byId("recurrence-message");
  if (recurrenceWriting) return;
  if (!id && recurrencePendingCreate && recurrencePendingCreate.body !== body) {
    message.textContent = "Confira a lista antes de alterar os dados de uma recorrência com resultado não confirmado.";
    return;
  }
  if (!id && !recurrencePendingCreate) {
    recurrencePendingCreate = {body, key: crypto.randomUUID(), fields: inputSnapshot(recurrenceFields)};
  }
  recurrenceWriting = true;
  recurrenceVersion++;
  byId("recurrence-list").replaceChildren();
  byId("recurrence-status").textContent = "Previsões não confirmadas. Atualize o mês.";
  const fields = [...recurrenceFields, "recurrence-submit", "recurrence-cancel"];
  fields.forEach((field) => { byId(field).disabled = true; });
  let refresh = false;
  try {
    const response = id
      ? await send(`/api/recurrences/${encodeURIComponent(id)}`, "PUT", body, "application/json")
      : await send("/api/recurrences", "POST", body, "application/json", {"Idempotency-Key": recurrencePendingCreate.key});
    if (session !== sessionVersion) return;
    if (response.status === 401) { showLogin(); return; }
    if (!response.ok) throw new Error("Não foi possível confirmar a recorrência.");
    recurrenceVersion++;
    recurrencePendingCreate = null;
    if (!preserveForm) resetRecurrenceForm();
    message.textContent = "";
    refresh = true;
  } catch (error) {
    if (session !== sessionVersion) return;
    recurrenceVersion++;
    recurrenceOutcomeUnknown = true;
    message.textContent = "Não foi possível confirmar a recorrência. Confira a lista antes de alterar os dados ou reenviar.";
  } finally {
    if (session === sessionVersion) {
      recurrenceWriting = false;
      fields.forEach((field) => { byId(field).disabled = false; });
      updateRecurrenceCancel();
    }
  }
  if (refresh && session === sessionVersion) await loadRecurrences(byId("month").value);
}

function recurrenceFormPayload() {
    const day = Number(byId("recurrence-day").value);
    const startMonth = byId("recurrence-start").value;
    const endField = byId("recurrence-end");
    if (endField.validity?.badInput) throw new Error("Complete o último mês ou deixe o campo vazio.");
    const endMonth = endField.value || null;
    const name = byId("recurrence-name").value.trim();
    if (!name || !Number.isInteger(day) || day < 1 || day > 31 || !validBalanceDate(startMonth + "-01")
        || (endMonth && (!validBalanceDate(endMonth + "-01") || endMonth < startMonth))) throw new Error("Confira descrição, dia e meses.");
    return {name, kind: byId("recurrence-kind").value, amountMinor: parseCents(byId("recurrence-amount").value), day,
      startMonth, endMonth};
}

byId("recurrence-form").addEventListener("submit", async (event) => {
  event.preventDefault();
  try {
    const payload = recurrenceFormPayload();
    if (editingRecurrence) { payload.active = editingRecurrence.active; payload.revision = editingRecurrence.revision; }
    await writeRecurrence(editingRecurrence ? editingRecurrence.id : null, payload);
  } catch (error) { byId("recurrence-message").textContent = error.message || "Confira os dados."; }
});

byId("recurrence-cancel").addEventListener("click", () => {
  if (recurrenceWriting || recurrencePendingCreate) return;
  resetRecurrenceForm();
  byId("recurrence-message").textContent = "";
  byId("recurrence-name").focus();
});

byId("recurrence-refresh").addEventListener("click", () => loadRecurrences(byId("month").value));

function installmentFields() {
  return [...installmentInputs, "installment-submit"];
}

function installmentPayload() {
  const name = byId("installment-name").value.trim();
  const count = Number(byId("installment-count").value);
  const firstDate = byId("installment-date").value;
  if (!name || !Number.isInteger(count) || count < 1 || count > 120 || !validBalanceDate(firstDate)) throw new Error("Confira a descrição, quantidade e data.");
  const firstMonth = (Number(firstDate.slice(0, 4)) - 1) * 12 + Number(firstDate.slice(5, 7)) - 1;
  if (firstMonth + count - 1 >= 9998 * 12) throw new Error("A última parcela deve ficar até dezembro de 9998.");
  return {name, totalMinor: parseCents(byId("installment-total").value), count, firstDate};
}

function availableInstallmentPurchases(plans, transactions) {
  const linked = new Set();
  for (const plan of plans) {
    if (!Array.isArray(plan.parts)) throw new Error("Parcelas inválidas.");
    for (const part of plan.parts) {
      if (part.linkId == null && part.transactionId == null) continue;
      if (typeof part.linkId !== "string" || !part.linkId.trim()
          || typeof part.transactionId !== "string" || !part.transactionId.trim()) {
        throw new Error("Vínculo de parcela inválido.");
      }
      linked.add(part.transactionId);
    }
  }
  const byAmount = new Map();
  for (const item of transactions) {
    if (item.kind !== "CARD_PURCHASE" || linked.has(String(item.id))) continue;
    if (!byAmount.has(item.amountMinor)) byAmount.set(item.amountMinor, []);
    byAmount.get(item.amountMinor).push(item);
  }
  return byAmount;
}

async function loadInstallments() {
  const version = ++installmentVersion, session = sessionVersion;
  if (installmentWriting) { byId("installment-status").textContent = "Parcelas não confirmadas. Aguarde o resultado."; return; }
  try {
    const response = await fetchLedger("/api/installment-plans", {cache: "no-store"});
    if (version !== installmentVersion || session !== sessionVersion) return;
    if (response.status === 401) { showLogin(); return; }
    if (!response.ok) throw new Error("indisponível");
    const data = await response.json();
    if (version !== installmentVersion || session !== sessionVersion) return;
    if (data.currency !== "BRL" || typeof data.ownerToken !== "string" || !/^[0-9a-f-]{36}$/.test(data.ownerToken) || !Array.isArray(data.plans)) throw new Error("inválido");
    if (data.ownerToken !== ledgerOwnerToken) { showLedgerSessionChanged(); return; }
    const storageKey = `gastos-installment-pending:${data.ownerToken}`;
    const storedKey = localStorage.getItem(storageKey);
    if (storedKey && !/^[0-9a-f-]{36}$/.test(storedKey)) throw new Error("inválido");
    installmentOwnerToken = data.ownerToken;
    if (!installmentPending && storedKey) installmentPending = {key: storedKey, body: null};
    const linkStorage = `gastos-installment-link:${data.ownerToken}`;
    const pendingLink = localStorage.getItem(linkStorage);
    if (pendingLink && !/^(?:PUT:[0-9a-f-]{36}:[0-9a-f]{64}|DELETE:[0-9a-f-]{36})$/.test(pendingLink)) throw new Error("inválido");
    const linkUncertain = !!pendingLink;
    byId("installment-resolve").hidden = !pendingLink || !pendingLink.startsWith("DELETE:");
    byId("installment-abort").hidden = !pendingLink || !pendingLink.startsWith("PUT:");
    if (pendingLink) byId("installment-message").textContent = pendingLink.startsWith("PUT:")
      ? "Há vínculo não confirmado. Atualize a lista ou selecione novamente a mesma parcela e compra."
      : "Há desvinculação não confirmada. Repita a desvinculação pendente.";
    if (pendingLink && pendingLink.startsWith("PUT:")) {
      const receipt = await fetchLedger(`/api/installment-links/${encodeURIComponent(pendingLink.split(":")[1])}`, {cache: "no-store"});
      if (version !== installmentVersion || session !== sessionVersion) return;
      if (receipt.status === 401) { showLogin(); return; }
      if (receipt.ok) {
        if (!navigator.locks) throw new Error("sem trava");
        let cleared = false;
        await navigator.locks.request("gastos-installment-link", async () => {
          if (version !== installmentVersion || session !== sessionVersion || localStorage.getItem(linkStorage) !== pendingLink) return;
          localStorage.removeItem(linkStorage);
          cleared = true;
        });
        if (version !== installmentVersion || session !== sessionVersion) return;
        if (cleared) { await loadInstallments(); return; }
      } else if (receipt.status !== 404) throw new Error("indisponível");
    }
    const purchases = availableInstallmentPurchases(data.plans, monthTransactions || []);
    const rows = data.plans.map((plan) => {
      if (typeof plan.name !== "string" || typeof plan.id !== "string" || typeof plan.requestId !== "string"
          || !Number.isSafeInteger(plan.totalMinor) || plan.totalMinor < 1 || plan.totalMinor > 99999999999
          || !Number.isInteger(plan.count) || plan.count < 1 || plan.count > 120 || !validBalanceDate(plan.firstDate)
          || typeof plan.active !== "boolean" || !Number.isSafeInteger(plan.revision) || plan.revision < 0
          || !Array.isArray(plan.parts) || plan.parts.length !== plan.count) throw new Error("inválido");
      let sum = 0;
      const partText = plan.parts.map((part, index) => {
        if (part.number !== index + 1 || !Number.isSafeInteger(part.amountMinor) || part.amountMinor < 0 || !validBalanceDate(part.referenceDate)) throw new Error("inválido");
        sum += part.amountMinor;
        if (part.linkId && (typeof part.transactionDescription !== "string" || !validBalanceDate(part.transactionDate))) throw new Error("inválido");
        const state = linkUncertain ? "estado não confirmado" : part.linkId ? `vinculada a ${part.transactionDescription}, compra em ${part.transactionDate.split("-").reverse().join("/")}` : "prevista";
        return `${part.number}/${plan.count}: ${formatCents(part.amountMinor)} em ${part.referenceDate.split("-").reverse().join("/")} (${state})`;
      });
      if (sum !== plan.totalMinor) throw new Error("inválido");
      const row = document.createElement("li"); row.className = "category-item";
      const label = document.createElement("span");
      label.textContent = `${plan.name} · Total ${formatCents(plan.totalMinor)} · ${plan.active ? "Projeções" : "Plano desativado"}: ${partText.join("; ")}`;
      row.append(label);
      for (const part of plan.parts) {
        if (part.linkId && !linkUncertain) {
          const unlink = document.createElement("button"); unlink.type = "button"; unlink.className = "text-button"; unlink.textContent = `Desvincular ${part.number}/${plan.count}`;
          unlink.setAttribute("aria-label", `Desvincular parcela ${part.number} de ${plan.name}`);
          unlink.addEventListener("click", () => writeInstallmentLink("DELETE", part.linkId)); row.append(unlink);
        } else if (!part.linkId && part.amountMinor > 0 && (!pendingLink || pendingLink.startsWith("PUT:"))) {
          const candidates = purchases.get(part.amountMinor) || [];
          const select = document.createElement("select"); select.setAttribute("aria-label", `Compra de cartão para parcela ${part.number} de ${plan.name}`);
          select.disabled = candidates.length === 0;
          const empty = document.createElement("option");
          empty.value = "";
          empty.textContent = select.disabled ? "Nenhuma compra livre deste valor no mês" : "Escolha compra do mês";
          select.append(empty);
          for (const candidate of candidates) { const option = document.createElement("option"); option.value = candidate.id; option.textContent = `${candidate.description} · ${candidate.date} · ${formatCents(candidate.amountMinor)}`; select.append(option); }
          const link = document.createElement("button"); link.type = "button"; link.className = "text-button"; link.textContent = `Vincular ${part.number}/${plan.count}`;
          link.setAttribute("aria-label", `Vincular parcela ${part.number} de ${plan.name}`);
          link.disabled = select.disabled;
          link.addEventListener("click", () => {
            const chosen = candidates.find((item) => String(item.id) === select.value);
            if (!chosen) { byId("installment-message").textContent = "Escolha uma compra de cartão do mês com o mesmo valor."; return; }
            writeInstallmentLink("PUT", null, {planId: plan.id, partNumber: part.number, transactionId: chosen.id, transactionRevision: chosen.revision});
          });
          row.append(select, link);
        }
      }
      return row;
    });
    byId("installment-list").replaceChildren(...rows);
    byId("installment-status").textContent = rows.length ? "" : "Nenhuma compra parcelada cadastrada.";
    const confirmedPlan = installmentPending && data.plans.find(plan => plan.requestId === installmentPending.key);
    if (confirmedPlan) {
      if (!navigator.locks) throw new Error("sem trava");
      const confirmedKey = installmentPending.key;
      await navigator.locks.request("gastos-installment-create", async () => {
        if (version !== installmentVersion || session !== sessionVersion) return;
        const currentKey = localStorage.getItem(storageKey);
        // Only the key is shared. Another tab may have used it for different data.
        const submitted = installmentPending.body && JSON.parse(installmentPending.body);
        const different = installmentPending.conflict || submitted && ["name", "totalMinor", "count", "firstDate"]
          .some(field => submitted[field] !== confirmedPlan[field]);
        if (currentKey === confirmedKey) {
          if (!different) clearSubmittedPlan(installmentPending);
          localStorage.removeItem(storageKey);
          installmentPending = null;
        } else installmentPending = currentKey ? {key: currentKey, body: null} : null;
        const message = different
          ? "A compra na lista tem dados diferentes. Seu rascunho foi mantido. Confira a lista antes de enviar."
          : "Compra anterior confirmada na lista.";
        byId("installment-message").textContent = message + (installmentPending ? " Há outra compra pendente." : "");
      });
    } else if (installmentPending && installmentPending.body === null) {
      byId("installment-message").textContent = "Há uma criação anterior não confirmada. Reenvie os dados originais; será usada a mesma chave.";
    }
  } catch (error) {
    if (version !== installmentVersion || session !== sessionVersion) return;
    byId("installment-list").replaceChildren(); byId("installment-status").textContent = "Parcelas indisponíveis. Atualize a lista.";
  }
}

// Lock callbacks may run after logout or a different login, even when using ifAvailable.
function withSessionLock(name, action) {
  const session = sessionVersion, owner = ledgerOwnerToken;
  if (!owner) throw new Error("Atualize o mês para confirmar sua sessão.");
  return navigator.locks.request(name, {ifAvailable: true}, async (lock) => {
    if (session !== sessionVersion || owner !== ledgerOwnerToken) return;
    return action(lock);
  });
}

function trackFinanceForm(id, inputs) {
  const form = byId(id);
  let version = 0;
  // Retyping the same value starts a new draft. A blur or input in another form does not.
  form.addEventListener("input", () => { version++; });
  return {
    capture() { return {version, fields:inputSnapshot(inputs)}; },
    clearIfUnchanged(submitted) {
      if (submitted && submitted.version === version && submitted.fields === inputSnapshot(inputs)) form.reset();
    }
  };
}

function clearSubmittedPlan(attempt) {
  if (attempt.body) installmentDraft.clearIfUnchanged(attempt.fields);
}

async function writeInstallment(payload) {
  const fields = installmentDraft.capture();
  if (!navigator.locks) { byId("installment-message").textContent = "Este navegador não permite envio seguro entre abas."; return; }
  await withSessionLock("gastos-installment-create", async (lock) => {
    if (!lock) { byId("installment-message").textContent = "Outra aba está enviando uma compra. Tente novamente após a conclusão."; return; }
    await writeInstallmentLocked(payload, fields);
  });
}

async function writeInstallmentLocked(payload, fields) {
  const session = sessionVersion, body = JSON.stringify(payload);
  if (installmentWriting) return;
  if (!installmentOwnerToken) { byId("installment-message").textContent = "Atualize a lista antes de adicionar uma compra."; return; }
  try {
    const stored = localStorage.getItem(`gastos-installment-pending:${installmentOwnerToken}`);
    if (!stored) installmentPending = null;
    else if (!installmentPending || stored !== installmentPending.key) installmentPending = {key: stored, body: null};
  } catch (error) { byId("installment-message").textContent = "Não foi possível acessar a chave de segurança. Nenhuma compra foi enviada."; return; }
  if (installmentPending && installmentPending.body !== null && installmentPending.body !== body) { byId("installment-message").textContent = "Confira a lista antes de alterar os dados de uma compra não confirmada."; return; }
  const fresh = !installmentPending;
  // A key recovered from storage has no local snapshot. Never adopt another tab's form.
  if (fresh) installmentPending = {body, fields, key: crypto.randomUUID()};
  else if (installmentPending.body === null) installmentPending = {body, key: installmentPending.key};
  try { localStorage.setItem(`gastos-installment-pending:${installmentOwnerToken}`, installmentPending.key); }
  catch (error) { byId("installment-message").textContent = "Não foi possível guardar a chave de segurança. Nenhuma compra foi enviada."; return; }
  installmentWriting = true; installmentVersion++;
  byId("installment-list").replaceChildren(); byId("installment-status").textContent = "Parcelas não confirmadas. Atualize a lista.";
  installmentFields().forEach((field) => { byId(field).disabled = true; });
  let refresh = false;
  try {
    const response = await send("/api/installment-plans", "POST", body, "application/json", {"Idempotency-Key": installmentPending.key});
    if (session !== sessionVersion) return;
    if (response.status === 401) { showLogin(); return; }
    if (response.status === 400) {
      if (fresh) {
        localStorage.removeItem(`gastos-installment-pending:${installmentOwnerToken}`);
        installmentPending = null;
      } else installmentPending.body = null;
      byId("installment-message").textContent = fresh ? "Dados rejeitados. Corrija e tente novamente." : "Dados rejeitados. Corrija e reenvie os dados originais da criação não confirmada.";
      return;
    }
    if (response.status === 409) {
      installmentPending = {key: installmentPending.key, body: null, conflict: true};
      byId("installment-message").textContent = "Os dados não correspondem à criação anterior. Atualize a lista ou reenvie os dados originais.";
      return;
    }
    if (!response.ok) throw new Error("indisponível");
    localStorage.removeItem(`gastos-installment-pending:${installmentOwnerToken}`);
    clearSubmittedPlan(installmentPending);
    installmentVersion++; installmentPending = null;
    byId("installment-message").textContent = ""; refresh = true;
  } catch (error) {
    if (session !== sessionVersion) return;
    installmentVersion++;
    byId("installment-message").textContent = "Não foi possível confirmar a compra. Atualize a lista antes de alterar ou reenviar.";
  } finally {
    if (session === sessionVersion) { installmentWriting = false; installmentFields().forEach((field) => { byId(field).disabled = false; }); }
  }
  if (refresh && session === sessionVersion) await loadInstallments();
}

byId("installment-form").addEventListener("submit", async (event) => {
  event.preventDefault();
  try {
    const payload = installmentPayload();
    await writeInstallment(payload);
  } catch (error) { byId("installment-message").textContent = error.message || "Confira os dados."; }
});
byId("installment-refresh").addEventListener("click", () => loadInstallments());

async function financeCommitment(id, payload) {
  const hash = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(JSON.stringify({id, payload})));
  return Array.from(new Uint8Array(hash), (byte) => byte.toString(16).padStart(2, "0")).join("");
}

function financeFormPayload(kind) {
  if (kind === "CARD") {
    const name = byId("card-name").value.trim();
    if (!name || (name.match(/[0-9]/g) || []).length >= 12) throw new Error("Informe apenas um apelido, sem número de cartão.");
    return {name};
  }
  const cardId = byId("invoice-card").value, periodStart = byId("invoice-start").value, periodEnd = byId("invoice-end").value, dueDate = byId("invoice-due").value;
  if (!cardId || !validBalanceDate(periodStart) || !validBalanceDate(periodEnd) || !validBalanceDate(dueDate) || periodEnd < periodStart) throw new Error("Confira o cartão, período e vencimento.");
  const raw = byId("invoice-total").value.trim(), totalMinor = raw === "" ? null : parseBalance(raw);
  if (totalMinor !== null && totalMinor < 0) throw new Error("O valor informado não pode ser negativo.");
  return {cardId, periodStart, periodEnd, dueDate, totalMinor};
}

function settleFinanceForm(operation, applied) {
  const attempt = pendingFinanceForm;
  if (attempt?.operation !== operation) return;
  pendingFinanceForm = null;
  if (applied) attempt.draft.clearIfUnchanged(attempt.fields);
}

async function loadInvoices() {
  const version = ++invoiceVersion, session = sessionVersion;
  if (invoiceWriting) {
    byId("invoice-status").textContent = "Dados não confirmados. Aguarde o resultado e atualize a lista.";
    invalidateInvoiceDue("Faturas por vencimento não confirmadas. Aguarde o resultado e atualize a lista.");
    return;
  }
  invalidateInvoiceDue("Carregando faturas por vencimento…", "Carregando…");
  try {
    const response = await fetchLedger("/api/manual-invoices", {cache: "no-store"});
    if (version !== invoiceVersion || session !== sessionVersion) return;
    if (response.status === 401) { showLogin(); return; }
    if (!response.ok) throw new Error("indisponível");
    const data = await response.json();
    if (version !== invoiceVersion || session !== sessionVersion) return;
    if (data.currency !== "BRL" || typeof data.ownerToken !== "string" || !/^[0-9a-f-]{36}$/.test(data.ownerToken) || !Array.isArray(data.cards) || !Array.isArray(data.invoices)) throw new Error("inválido");
    if (data.ownerToken !== ledgerOwnerToken) { showLedgerSessionChanged(); return; }
    invoiceOwnerToken = data.ownerToken;
    const storageKey = `gastos-finance-operation:${data.ownerToken}`;
    const pending = localStorage.getItem(storageKey);
    if (pending && !/^(?:(?:CARD|INVOICE|ITEM|PAYMENT):[0-9a-f-]{36}:[0-9a-f]{64}|(?:DELETE|UNPAY):[0-9a-f-]{36})$/.test(pending)) throw new Error("inválido");
    if (pendingFinanceForm?.operation !== pending) pendingFinanceForm = null;
    const pendingDelete = pending && /^(DELETE|UNPAY):/.test(pending);
    byId("invoice-cancel-pending").hidden = !pending || pendingDelete;
    byId("invoice-retry-delete").hidden = !pendingDelete;
    if (pending && !pendingDelete) {
      const receipt = await fetchLedger(`/api/manual-finance-operations/${encodeURIComponent(pending.split(":")[1])}`, {cache: "no-store"});
      if (version !== invoiceVersion || session !== sessionVersion) return;
      if (receipt.status === 401) { showLogin(); return; }
      if (receipt.ok) {
        if (!navigator.locks) throw new Error("sem trava");
        const [kind, id] = pending.split(":");
        const result = await receipt.json();
        if (version !== invoiceVersion || session !== sessionVersion) return;
        if (result.status !== kind && result.status !== "CANCELED") throw new Error("recibo inválido");
        let cleared = false;
        await navigator.locks.request("gastos-finance-operation", async () => {
          if (version !== invoiceVersion || session !== sessionVersion || localStorage.getItem(storageKey) !== pending) return;
          settleFinanceForm(pending, result.status !== "CANCELED");
          localStorage.removeItem(storageKey); cleared = true;
          const card = data.cards.find((entry) => entry.id === id);
          byId("invoice-message").textContent = result.status === "CANCELED" ? "Tentativa anterior cancelada." : card ? `Cartão anterior confirmado: ${card.name}.` : "Operação anterior confirmada. Confira a lista.";
        });
        if (version !== invoiceVersion || session !== sessionVersion) return;
        if (cleared) { await loadInvoices(); return; }
      } else if (receipt.status !== 404) throw new Error("indisponível");
    }
    const cardOptions = data.cards.map((card) => {
      if (typeof card.id !== "string" || typeof card.name !== "string") throw new Error("inválido");
      const option = document.createElement("option"); option.value = card.id; option.textContent = card.name; return option;
    });
    const selected = byId("invoice-card").value;
    byId("invoice-card").replaceChildren(...cardOptions);
    if (data.cards.some((card) => card.id === selected)) byId("invoice-card").value = selected;
    const rows = data.invoices.map((invoice) => {
      if (typeof invoice.id !== "string" || typeof invoice.cardName !== "string" || !validBalanceDate(invoice.periodStart) || !validBalanceDate(invoice.periodEnd)
          || !validBalanceDate(invoice.dueDate) || (invoice.totalMinor !== null && (!Number.isSafeInteger(invoice.totalMinor) || invoice.totalMinor < 0 || invoice.totalMinor > 99999999999)) || !Array.isArray(invoice.items) || !Array.isArray(invoice.payments)) throw new Error("inválido");
      const row = document.createElement("li"); row.className = "category-item";
      const label = document.createElement("span");
      const total = invoice.totalMinor === null ? "valor desconhecido" : `valor informado ${formatCents(invoice.totalMinor)}`;
      label.textContent = `${invoice.cardName} · período ${invoice.periodStart} a ${invoice.periodEnd} · vencimento ${invoice.dueDate} · ${total} · cobertura e quitação desconhecidas${pending ? " · operação não confirmada" : ""}`;
      row.append(label);
      for (const item of invoice.items) {
        if (typeof item.id !== "string" || typeof item.description !== "string" || !validBalanceDate(item.date) || !Number.isSafeInteger(item.amountMinor) || item.amountMinor < 1) throw new Error("inválido");
        const text = document.createElement("span"); text.textContent = pending ? "Compra vinculada: estado não confirmado" : `Compra vinculada: ${item.description} · ${item.date} · ${formatCents(item.amountMinor)}`; row.append(text);
        if (!pending) { const unlink = document.createElement("button"); unlink.type = "button"; unlink.className = "text-button"; unlink.textContent = "Desvincular compra"; unlink.setAttribute("aria-label", `Desvincular ${item.description} da fatura`); unlink.addEventListener("click", () => writeFinance("DELETE", item.id)); row.append(unlink); }
      }
      for (const payment of invoice.payments) {
        if (typeof payment.id !== "string" || typeof payment.description !== "string" || !validBalanceDate(payment.date) || !Number.isSafeInteger(payment.amountMinor) || payment.amountMinor < 1) throw new Error("inválido");
        const text = document.createElement("span"); text.textContent = pending ? "Pagamento vinculado: estado não confirmado" : `Pagamento vinculado: ${payment.description} · ${payment.date} · ${formatCents(payment.amountMinor)}`; row.append(text);
        if (!pending) { const unlink = document.createElement("button"); unlink.type = "button"; unlink.className = "text-button"; unlink.textContent = "Desvincular pagamento"; unlink.setAttribute("aria-label", `Desvincular pagamento ${payment.description}`); unlink.addEventListener("click", () => writeFinance("UNPAY", payment.id)); row.append(unlink); }
      }
      if (!pending || pending.startsWith("ITEM:")) {
        const candidates = (monthTransactions || []).filter((entry) => entry.kind === "CARD_PURCHASE");
        const select = document.createElement("select"); select.setAttribute("aria-label", `Compra de cartão para fatura de ${invoice.cardName}`);
        const empty = document.createElement("option"); empty.value = ""; empty.textContent = "Escolha compra do mês"; select.append(empty);
        for (const candidate of candidates) { const option = document.createElement("option"); option.value = candidate.id; option.textContent = `${candidate.description} · ${candidate.date} · ${formatCents(candidate.amountMinor)}`; select.append(option); }
        const link = document.createElement("button"); link.type = "button"; link.className = "text-button"; link.textContent = "Vincular compra";
        link.addEventListener("click", () => { const selectedItem = candidates.find((entry) => String(entry.id) === select.value);
          if (!selectedItem) { byId("invoice-message").textContent = "Escolha uma compra de cartão do mês."; return; }
          writeFinance("ITEM", null, {invoiceId: invoice.id, transactionId: selectedItem.id, transactionRevision: selectedItem.revision}); });
        row.append(select, link);
      }
      if (!pending || pending.startsWith("PAYMENT:")) {
        const candidates = (monthTransactions || []).filter((entry) => entry.kind === "INVOICE_PAYMENT");
        const select = document.createElement("select"); select.setAttribute("aria-label", `Pagamento para fatura de ${invoice.cardName}`);
        const empty = document.createElement("option"); empty.value = ""; empty.textContent = "Escolha pagamento do mês"; select.append(empty);
        for (const candidate of candidates) { const option = document.createElement("option"); option.value = candidate.id; option.textContent = `${candidate.description} · ${candidate.date} · ${formatCents(candidate.amountMinor)}`; select.append(option); }
        const link = document.createElement("button"); link.type = "button"; link.className = "text-button"; link.textContent = "Vincular pagamento";
        link.addEventListener("click", () => { const selectedItem = candidates.find((entry) => String(entry.id) === select.value);
          if (!selectedItem) { byId("invoice-message").textContent = "Escolha um pagamento de fatura do mês."; return; }
          writeFinance("PAYMENT", null, {invoiceId: invoice.id, transactionId: selectedItem.id, transactionRevision: selectedItem.revision}); });
        row.append(select, link);
      }
      return row;
    });
    byId("invoice-list").replaceChildren(...rows);
    byId("invoice-status").textContent = rows.length ? "" : "Nenhuma fatura cadastrada.";
    if (pending) byId("invoice-message").textContent = pendingDelete ? "Há uma desvinculação não confirmada; repita-a." : "Há uma operação não confirmada; repita os dados originais ou cancele a tentativa.";
    loadInvoiceDue(byId("month").value);
  } catch (error) {
    if (version !== invoiceVersion || session !== sessionVersion) return;
    byId("invoice-list").replaceChildren(); byId("invoice-status").textContent = "Cartões e faturas indisponíveis. Atualize a lista.";
    invalidateInvoiceDue("Faturas por vencimento indisponíveis. Atualize a lista.", "Indisponível");
  }
}

function invalidateInvoiceDue(message, count = "A confirmar") {
  invoiceDueVersion++;
  byId("due-count").textContent = count;
  byId("due-detail").textContent = "";
  byId("invoice-due-summary").textContent = "";
  byId("invoice-due-list").replaceChildren();
  byId("invoice-due-status").textContent = message;
}

function renderDueSummary(invoices) {
  const count = byId("due-count"), detail = byId("due-detail");
  const summary = byId("invoice-due-summary");
  if (!invoices.length) {
    count.textContent = "Nenhuma";
    detail.textContent = "Sem fatura registrada com vencimento no mês.";
    summary.textContent = "Sem faturas registradas para somar.";
    return;
  }
  const first = invoices.reduce((date, invoice) => invoice.dueDate < date ? invoice.dueDate : date, invoices[0].dueDate);
  const known = invoices.filter(invoice => invoice.totalMinor !== null);
  const unknown = invoices.length - known.length;
  count.textContent = invoices.length === 1 ? "1 fatura" : invoices.length + " faturas";
  const date = first.split("-").reverse().join("/");
  detail.textContent = (invoices.length === 1 ? "Vencimento em " : "Primeiro vencimento em ") + date
    + (unknown ? " · " + unknown + " sem valor informado" : "");
  const coverage = `${known.length} de ${invoices.length} ${invoices.length === 1 ? "fatura" : "faturas"} com valor`;
  if (!known.length) {
    summary.textContent = `Soma indisponível · ${coverage}`;
    return;
  }
  const sum = known.reduce((total, invoice) => total + BigInt(invoice.totalMinor), 0n);
  summary.textContent = `Soma dos valores informados: ${formatBigCents(sum)} · ${coverage}`
    + (unknown ? " · soma parcial" : "");
}

async function loadInvoiceDue(month) {
  if (monthIndex(month) === null) return invalidateInvoiceDue(invalidMonth, "—");
  invalidateInvoiceDue("Carregando faturas por vencimento…", "Carregando…");
  const version = invoiceDueVersion, session = sessionVersion, owner = invoiceOwnerToken;
  const reference = byId("month").value;
  try {
    if (!owner || invoiceWriting || localStorage.getItem(`gastos-finance-operation:${owner}`)) throw new Error("não confirmado");
    const response = await fetchLedger(`/api/manual-invoice-due?month=${encodeURIComponent(month)}`, {cache: "no-store"});
    if (version !== invoiceDueVersion || session !== sessionVersion) return;
    if (response.status === 401) { showLogin(); return; }
    if (!response.ok) throw new Error("indisponível");
    const data = await response.json();
    if (version !== invoiceDueVersion || session !== sessionVersion || owner !== invoiceOwnerToken) return;
    if (reference !== byId("month").value) return invalidateInvoiceDue("Mês alterado. Atualize a lista.");
    if (invoiceWriting || localStorage.getItem(`gastos-finance-operation:${owner}`)) throw new Error("não confirmado");
    if (data.month !== month || data.currency !== "BRL" || !Array.isArray(data.invoices)) throw new Error("inválido");
    const ids = new Set();
    const rows = data.invoices.map((invoice) => {
      if (typeof invoice.id !== "string" || !invoice.id.trim() || ids.has(invoice.id) || typeof invoice.cardName !== "string"
          || !validBalanceDate(invoice.periodStart) || !validBalanceDate(invoice.periodEnd) || invoice.periodStart > invoice.periodEnd
          || !validBalanceDate(invoice.dueDate) || !invoice.dueDate.startsWith(month + "-")
          || (invoice.totalMinor !== null && (!Number.isSafeInteger(invoice.totalMinor) || invoice.totalMinor < 0 || invoice.totalMinor > 99999999999))) throw new Error("inválido");
      const row = document.createElement("li"); row.className = "category-item";
      const label = document.createElement("span");
      ids.add(invoice.id);
      const amount = invoice.totalMinor === null ? "valor desconhecido" : `valor informado ${formatCents(invoice.totalMinor)}`;
      label.textContent = `${invoice.cardName} · vencimento ${invoice.dueDate.split("-").reverse().join("/")} · período ${invoice.periodStart} a ${invoice.periodEnd} · ${amount}`;
      row.append(label); return row;
    });
    byId("invoice-due-list").replaceChildren(...rows);
    renderDueSummary(data.invoices);
    byId("invoice-due-status").textContent = rows.length ? "" : "Nenhuma fatura manual com vencimento neste mês.";
  } catch (error) {
    if (version !== invoiceDueVersion || session !== sessionVersion) return;
    invalidateInvoiceDue("Faturas por vencimento indisponíveis ou não confirmadas. Atualize a lista.", "Indisponível");
  }
}

async function writeFinance(kind, id, payload) {
  const draft = kind === "CARD" ? cardDraft : kind === "INVOICE" ? invoiceDraft : null;
  const fields = draft?.capture();
  if (!invoiceOwnerToken || !navigator.locks) { byId("invoice-message").textContent = "Atualize a lista em um navegador com envio seguro entre abas."; return; }
  let refreshAfter = false;
  await withSessionLock("gastos-finance-operation", async (lock) => {
    if (!lock) { byId("invoice-message").textContent = "Outra aba está enviando uma operação."; return; }
    const session = sessionVersion, ownerToken = invoiceOwnerToken, storageKey = `gastos-finance-operation:${ownerToken}`;
    let previous;
    try { previous = localStorage.getItem(storageKey); } catch (error) { byId("invoice-message").textContent = "Não foi possível acessar a chave de segurança."; return; }
    if (previous && !previous.startsWith(`${kind}:`)) { byId("invoice-message").textContent = "Resolva a operação anterior antes de continuar."; return; }
    const opId = previous ? previous.split(":")[1] : id || crypto.randomUUID();
    const deleting = kind === "DELETE" || kind === "UNPAY";
    if (deleting && previous && previous !== `${kind}:${id}`) { byId("invoice-message").textContent = "Repita a desvinculação pendente."; return; }
    let digest = null;
    if (!deleting) {
      try {
        digest = await financeCommitment(opId, payload);
      } catch (error) { byId("invoice-message").textContent = "Este navegador não permite verificar a operação com segurança."; return; }
      if (previous && previous.split(":")[2] !== digest) { byId("invoice-message").textContent = "Repita os mesmos dados da operação anterior ou cancele a tentativa."; return; }
    }
    if (session !== sessionVersion || ownerToken !== invoiceOwnerToken) return;
    const operation = previous || (deleting ? `${kind}:${opId}` : `${kind}:${opId}:${digest}`);
    try { localStorage.setItem(storageKey, operation); } catch (error) { byId("invoice-message").textContent = "Não foi possível guardar a chave de segurança."; return; }
    if (!previous) {
      pendingFinanceForm = draft ? {operation, draft, fields} : null;
    } else if (pendingFinanceForm?.operation !== previous) {
      pendingFinanceForm = null;
    }
    invoiceWriting = true; invoiceVersion++;
    invalidateInvoiceDue("Faturas por vencimento não confirmadas. Aguarde a operação.");
    invoiceFields.forEach((field) => { byId(field).disabled = true; });
    byId("invoice-list").replaceChildren(); byId("invoice-status").textContent = "Operação não confirmada. Aguarde o resultado.";
    try {
      const endpoint = kind === "CARD" ? "manual-cards" : kind === "INVOICE" ? "manual-invoices" : kind === "PAYMENT" || kind === "UNPAY" ? "manual-invoice-payments" : "manual-invoice-items";
      const response = await send(`/api/${endpoint}/${encodeURIComponent(opId)}`, deleting ? "DELETE" : "PUT", deleting ? null : JSON.stringify(payload), "application/json");
      if (session !== sessionVersion) return;
      if (response.status === 401) { showLogin(); return; }
      if (!response.ok) {
        if (!previous && [400, 404, 409].includes(response.status)) {
          localStorage.removeItem(storageKey);
          settleFinanceForm(operation, false);
        }
        byId("invoice-message").textContent = previous ? "Operação anterior não confirmada. Atualize ou cancele a tentativa." : "Dados rejeitados ou período sobreposto. Confira e tente novamente.";
      } else {
        if (localStorage.getItem(storageKey) === operation) localStorage.removeItem(storageKey);
        settleFinanceForm(operation, true);
        byId("invoice-message").textContent = "Operação registrada."; refreshAfter = true;
      }
    } catch (error) { if (session === sessionVersion) byId("invoice-message").textContent = "Resultado não confirmado. Atualize a lista ou repita os dados originais."; }
    finally { if (session === sessionVersion) { invoiceWriting = false; invoiceVersion++; invoiceFields.forEach((field) => { byId(field).disabled = false; }); } }
    if (session === sessionVersion && (refreshAfter || previous)) refreshAfter = true;
  });
  if (refreshAfter) await loadInvoices();
}

byId("card-form").addEventListener("submit", async (event) => {
  event.preventDefault();
  try { await writeFinance("CARD", null, financeFormPayload("CARD")); }
  catch (error) { byId("invoice-message").textContent = error.message || "Confira os dados."; }
});
byId("invoice-form").addEventListener("submit", async (event) => {
  event.preventDefault();
  try {
    await writeFinance("INVOICE", null, financeFormPayload("INVOICE"));
  } catch (error) { byId("invoice-message").textContent = error.message || "Confira os dados."; }
});
byId("invoice-refresh").addEventListener("click", () => loadInvoices());
byId("invoice-retry-delete").addEventListener("click", () => {
  try { const pending = localStorage.getItem(`gastos-finance-operation:${invoiceOwnerToken}`); if (pending && /^(DELETE|UNPAY):/.test(pending)) writeFinance(pending.split(":")[0], pending.split(":")[1]); } catch (error) { byId("invoice-message").textContent = "Não foi possível acessar a chave de segurança."; }
});
byId("invoice-cancel-pending").addEventListener("click", async () => {
  if (!invoiceOwnerToken || !navigator.locks) return;
  let refresh = false;
  await withSessionLock("gastos-finance-operation", async (lock) => {
    if (!lock) { byId("invoice-message").textContent = "Outra aba está enviando uma operação."; return; }
    const session = sessionVersion, storageKey = `gastos-finance-operation:${invoiceOwnerToken}`;
    let pending;
    try { pending = localStorage.getItem(storageKey); } catch (error) { return; }
    if (!pending || /^(DELETE|UNPAY):/.test(pending)) return;
    invoiceWriting = true; invoiceVersion++;
    invalidateInvoiceDue("Faturas por vencimento não confirmadas. Aguarde a operação.");
    byId("invoice-list").replaceChildren(); byId("invoice-status").textContent = "Cancelamento não confirmado.";
    try {
      const response = await send(`/api/manual-finance-operations/${encodeURIComponent(pending.split(":")[1])}/cancel`, "PUT");
      if (session !== sessionVersion) return;
      if (response.status === 401) { showLogin(); return; }
      if (response.ok) {
        if (localStorage.getItem(storageKey) === pending) localStorage.removeItem(storageKey);
        settleFinanceForm(pending, false);
        byId("invoice-message").textContent = "Tentativa cancelada."; refresh = true;
      } else if (response.status === 409) refresh = true;
      else byId("invoice-message").textContent = "Cancelamento não confirmado. Atualize ou tente novamente.";
    } catch (error) { if (session === sessionVersion) byId("invoice-message").textContent = "Cancelamento não confirmado. Atualize ou tente novamente."; }
    finally { if (session === sessionVersion) { invoiceWriting = false; invoiceVersion++; } }
  });
  if (refresh) await loadInvoices();
});
if (typeof window !== "undefined" && typeof window.addEventListener === "function") window.addEventListener("storage", (event) => {
  if (!invoiceOwnerToken || event.key !== `gastos-finance-operation:${invoiceOwnerToken}`) return;
  invalidateInvoiceDue("Faturas por vencimento alteradas em outra aba. Atualize a lista.");
  invoiceVersion++; byId("invoice-list").replaceChildren(); byId("invoice-status").textContent = "Dados alterados em outra aba. Atualize a lista.";
});

async function writeInstallmentLink(method, id, payload) {
  if (!installmentOwnerToken || !navigator.locks) { byId("installment-message").textContent = "Atualize a lista em um navegador com envio seguro entre abas."; return; }
  let refreshAfter = false;
  await withSessionLock("gastos-installment-link", async (lock) => {
    if (!lock) { byId("installment-message").textContent = "Outra aba está alterando um vínculo."; return; }
    const session = sessionVersion, ownerToken = installmentOwnerToken;
    const storageKey = `gastos-installment-link:${ownerToken}`;
    let previous;
    try { previous = localStorage.getItem(storageKey); } catch (error) { byId("installment-message").textContent = "Não foi possível guardar a chave de segurança."; return; }
    if (previous && !previous.startsWith(`${method}:`)) { byId("installment-message").textContent = "Resolva o vínculo anterior antes de iniciar outra operação."; return; }
    if (method === "DELETE" && previous && previous !== `DELETE:${id}`) { byId("installment-message").textContent = "Repita a desvinculação pendente antes de continuar."; return; }
    let commitment = null;
    if (method === "PUT") {
      try {
        const canonical = JSON.stringify({planId: payload.planId, partNumber: payload.partNumber, transactionId: payload.transactionId, transactionRevision: payload.transactionRevision});
        const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(canonical));
        commitment = Array.from(new Uint8Array(digest), (byte) => byte.toString(16).padStart(2, "0")).join("");
      } catch (error) { byId("installment-message").textContent = "Este navegador não permite verificar a operação com segurança."; return; }
      if (previous && previous.split(":")[2] !== commitment) { byId("installment-message").textContent = "Escolha a mesma parcela e compra da operação anterior."; return; }
    }
    if (session !== sessionVersion || ownerToken !== installmentOwnerToken) return;
    const operation = previous || (method === "PUT" ? `PUT:${crypto.randomUUID()}:${commitment}` : `DELETE:${id}`);
    try { localStorage.setItem(storageKey, operation); } catch (error) { byId("installment-message").textContent = "Não foi possível guardar a chave de segurança."; return; }
    installmentWriting = true; installmentVersion++;
    byId("installment-list").replaceChildren(); byId("installment-status").textContent = "Vínculo não confirmado. Aguarde o resultado.";
    let refresh = false;
    try {
      const opId = operation.split(":")[1];
      const response = await send(`/api/installment-links/${encodeURIComponent(opId)}`, method, method === "PUT" ? JSON.stringify(payload) : null, "application/json");
      if (session !== sessionVersion) return;
      if (response.status === 401) { showLogin(); return; }
      if (!response.ok) {
        if (!previous && [400, 404, 409].includes(response.status)) localStorage.removeItem(storageKey);
        byId("installment-message").textContent = previous
          ? "Vínculo anterior não confirmado. Atualize a lista ou repita os dados originais."
          : "Não foi possível vincular. Confira valor, tipo e revisão do lançamento.";
      } else {
        if (localStorage.getItem(storageKey) === operation) localStorage.removeItem(storageKey);
        byId("installment-message").textContent = method === "PUT" ? "Vínculo registrado." : "Vínculo removido.";
        refresh = true;
      }
    } catch (error) {
      if (session !== sessionVersion) return;
      byId("installment-message").textContent = "Resultado do vínculo não confirmado. Atualize a lista ou repita a operação original.";
    } finally {
      if (session === sessionVersion) { installmentVersion++; installmentWriting = false; }
    }
    if (session === sessionVersion) {
      if (refresh || previous) refreshAfter = true;
      else byId("installment-status").textContent = "Vínculo não confirmado. Atualize a lista.";
    }
  });
  if (refreshAfter) await loadInstallments();
}

byId("installment-resolve").addEventListener("click", () => {
  try {
    const pending = localStorage.getItem(`gastos-installment-link:${installmentOwnerToken}`);
    if (pending && pending.startsWith("DELETE:")) writeInstallmentLink("DELETE", pending.slice(7));
  } catch (error) { byId("installment-message").textContent = "Não foi possível acessar a chave de segurança."; }
});

byId("installment-abort").addEventListener("click", async () => {
  if (!installmentOwnerToken || !navigator.locks) return;
  let refresh = false;
  await withSessionLock("gastos-installment-link", async (lock) => {
    if (!lock) { byId("installment-message").textContent = "Outra aba está alterando um vínculo."; return; }
    const session = sessionVersion, key = `gastos-installment-link:${installmentOwnerToken}`;
    let pending;
    try { pending = localStorage.getItem(key); } catch (error) { return; }
    if (!pending || !pending.startsWith("PUT:")) return;
    installmentWriting = true; installmentVersion++;
    byId("installment-list").replaceChildren(); byId("installment-status").textContent = "Cancelamento não confirmado. Aguarde o resultado.";
    try {
      const response = await send(`/api/installment-links/${encodeURIComponent(pending.split(":")[1])}/cancel`, "PUT");
      if (session !== sessionVersion) return;
      if (response.status === 401) { showLogin(); return; }
      if (response.ok) {
        if (localStorage.getItem(key) === pending) localStorage.removeItem(key);
        byId("installment-message").textContent = "Tentativa de vínculo cancelada.";
        refresh = true;
      } else if (response.status === 409) refresh = true;
      else byId("installment-message").textContent = "Cancelamento não confirmado. Atualize a lista ou tente novamente.";
    } catch (error) {
      if (session === sessionVersion) byId("installment-message").textContent = "Cancelamento não confirmado. Atualize a lista ou tente novamente.";
    } finally { if (session === sessionVersion) { installmentWriting = false; installmentVersion++; } }
  });
  if (refresh) await loadInstallments();
});

if (typeof window !== "undefined" && typeof window.addEventListener === "function") window.addEventListener("storage", (event) => {
  if (!installmentOwnerToken || event.key !== `gastos-installment-link:${installmentOwnerToken}`) return;
  installmentVersion++;
  byId("installment-list").replaceChildren();
  byId("installment-status").textContent = "Vínculos alterados em outra aba. Atualize a lista.";
});

function pauseRenaming(list) {
  // The displayed buttons still point at the previous revision until the new rows arrive.
  for (const button of byId(list).querySelectorAll?.("button[data-field-edit-key]") ?? []) {
    button.disabled = true;
  }
}

async function loadAccounts() {
  const version = ++accountVersion;
  const session = sessionVersion;
  if (pendingAccountMutations.size || ledgerHasPendingOperation()) return;
  loadingAccountVersion = version;
  pauseRenaming("account-list");
  byId("balance-coverage").textContent = "Carregando…";
  try {
    const response = await fetchLedger("/api/accounts", {cache: "no-store"});
    if (version !== accountVersion || session !== sessionVersion) return;
    if (response.status === 401) { showLogin(); return; }
    if (!response.ok) throw new Error("Contas indisponíveis");
    const loaded = await response.json();
    if (version !== accountVersion || session !== sessionVersion) return;
    if (!Array.isArray(loaded) || new Set(loaded.map(item => item.id)).size !== loaded.length
        || loaded.some((item) => typeof item.id !== "string" || !item.id.trim() || typeof item.name !== "string"
        || !["ACCOUNT", "WALLET"].includes(item.kind) || item.currency !== "BRL"
        || !Number.isSafeInteger(item.balanceRevision) || item.balanceRevision < 0 || !Number.isSafeInteger(item.metadataRevision) || item.metadataRevision < 0
        || (item.balanceStatus === "UNKNOWN" && (item.balanceMinor !== null || item.balanceDate !== null))
        || (item.balanceStatus === "MANUAL" && (!Number.isSafeInteger(item.balanceMinor) || Math.abs(item.balanceMinor) > 99999999999 || typeof item.balanceDate !== "string" || !validBalanceDate(item.balanceDate)))
        || !["UNKNOWN", "MANUAL"].includes(item.balanceStatus))) {
      throw new Error("Resposta de contas inválida");
    }
    accounts = loaded;
    byId("accounts-status").textContent = "";
    renderAccounts();
    refreshAccountFilter();
  } catch (error) {
    if (version !== accountVersion || session !== sessionVersion) return;
    accounts = null;
    byId("balance-coverage").textContent = "Indisponível";
    byId("accounts-status").textContent = "Contas indisponíveis. Atualize a página para tentar novamente.";
    byId("account-list").replaceChildren();
    refreshAccountFilter();
  } finally {
    if (loadingAccountVersion === version) loadingAccountVersion = null;
  }
}

function renderBalanceCoverage() {
  if (accounts === null) {
    byId("balance-coverage").textContent = "Indisponível";
    return;
  }
  const known = accounts.filter(account => account.balanceStatus === "MANUAL").length;
  byId("balance-coverage").textContent = accounts.length ? known + " de " + accounts.length : "Sem contas";
}

function balancePending() {
  return balanceDraft !== null && pendingLedgerForm?.formIdentity === balanceDraft;
}

function updateBalanceForm() {
  const blocked = balanceWriting || balancePending();
  for (const id of ["balance-amount", "balance-sign", "balance-date", "balance-cancel"]) byId(id).disabled = blocked;
  byId("balance-submit").disabled = balanceWriting;
  byId("balance-submit").textContent = balancePending() ? "Repetir saldo" : "Confirmar saldo";
}

function clearBalanceDraft() {
  balanceDraft = null;
  byId("balance-form").hidden = true;
  for (const id of ["balance-amount", "balance-date"]) byId(id).value = "";
  byId("balance-account-name").textContent = "";
  byId("balance-message").textContent = "";
  updateBalanceForm();
}

function openBalanceForm(account) {
  if (!accounts?.includes(account) || ledgerHasPendingOperation()) return;
  if (balanceDraft) {
    if (balanceDraft.accountId !== account.id) byId("balance-message").textContent = "Conclua ou descarte o saldo em edição antes de abrir outra conta.";
    if (!balanceWriting) byId("balance-amount").focus();
    return;
  }
  balanceDraft = {accountId: account.id, revision: account.balanceRevision};
  byId("balance-account-name").textContent = account.name;
  byId("balance-amount").value = account.balanceStatus === "MANUAL" ? balanceInput(account.balanceMinor) : "";
  byId("balance-date").value = account.balanceDate || localDate();
  byId("balance-message").textContent = "";
  byId("balance-form").hidden = false;
  updateBalanceForm();
  byId("balance-amount").focus();
}

byId("balance-cancel").addEventListener("click", () => {
  if (balanceWriting || balancePending()) return;
  clearBalanceDraft();
  byId("accounts-heading").focus();
});

byId("balance-sign").addEventListener("click", () => {
  if (!balanceDraft || balanceWriting || balancePending()) return;
  const field = byId("balance-amount");
  field.value = field.value.startsWith("-") ? field.value.slice(1) : "-" + field.value;
  field.focus();
});

byId("balance-form").addEventListener("submit", async (event) => {
  event.preventDefault();
  if (!balanceDraft || balanceWriting) return;
  const message = byId("balance-message"), draft = balanceDraft, session = sessionVersion;
  if (!balancePending()) {
    const account = accounts?.find(item => item.id === draft.accountId);
    if (!account || account.balanceRevision !== draft.revision || ledgerHasPendingOperation()
        || loadingAccountVersion === accountVersion) {
      message.textContent = "Saldo não confirmado ou alterado. Atualize o mês e confira a conta antes de continuar. Descarte o rascunho para iniciar uma nova edição se a revisão mudou.";
      return;
    }
  }
  let amountMinor;
  try { amountMinor = parseBalance(byId("balance-amount").value); }
  catch (error) { message.textContent = error.message; byId("balance-amount").focus(); return; }
  const date = byId("balance-date").value;
  if (!validBalanceDate(date)) {
    message.textContent = "Informe uma data válida.";
    byId("balance-date").focus();
    return;
  }
  balanceWriting = true;
  updateBalanceForm();
  try {
    await changeAccount("ACCOUNT_BALANCE", {action: "ACCOUNT_BALANCE", ...draft, amountMinor, date}, {
      formIdentity: draft,
      onApplied() { if (balanceDraft === draft) clearBalanceDraft(); }
    });
  } finally {
    if (session === sessionVersion) { balanceWriting = false; updateBalanceForm(); }
  }
});

function renderAccounts() {
  renderBalanceCoverage();
  const rows = accounts.map((account) => {
    const row = document.createElement("li"); row.className = "category-item";
    const label = document.createElement("span");
    const balance = account.balanceStatus === "UNKNOWN" ? "Saldo desconhecido"
      : `Saldo informado manualmente em ${account.balanceDate.split("-").reverse().join("/")}: ${formatBalance(account.balanceMinor)}`;
    label.textContent = `${account.name} · ${account.kind === "ACCOUNT" ? "Conta" : "Carteira"} · ${balance}`;
    const setBalance = document.createElement("button"); setBalance.type = "button"; setBalance.className = "text-button";
    setBalance.textContent = "Informar saldo"; setBalance.setAttribute("aria-label", `Informar saldo de ${account.name}`);
    setBalance.addEventListener("click", () => openBalanceForm(account));
    const clearBalance = document.createElement("button"); clearBalance.type = "button"; clearBalance.className = "text-button";
    clearBalance.textContent = "Remover saldo"; clearBalance.setAttribute("aria-label", `Remover saldo de ${account.name}`);
    clearBalance.hidden = account.balanceStatus === "UNKNOWN";
    clearBalance.addEventListener("click", async () => {
      if (window.confirm("Remover o saldo informado? O saldo ficará desconhecido.")) {
        await changeAccount("ACCOUNT_BALANCE", {action: "ACCOUNT_BALANCE", accountId: account.id, amountMinor: null, date: null, revision: account.balanceRevision});
      }
    });
    const version = accountVersion;
    const edit = document.createElement("button"); edit.type = "button"; edit.className = "text-button";
    edit.textContent = "Renomear"; edit.setAttribute("aria-label", `Renomear ${account.name}`);
    edit.setAttribute("data-field-edit-key", account.id);
    edit.addEventListener("click", () => openFieldEdit({trigger: edit, heading: "accounts-heading", list: "account-list", key: account.id,
      title: account.kind === "ACCOUNT" ? "Renomear conta" : "Renomear carteira", context: account.name, label: "Novo nome", value: account.name,
      inputMode: "text", parse: fieldEditName, current: () => version === accountVersion && loadingAccountVersion !== accountVersion && accounts?.includes(account),
      action: "ACCOUNT_EDIT", payload: name => ({action: "ACCOUNT_EDIT", accountId: account.id, revision: account.metadataRevision, name, kind: account.kind}),
      save: payload => changeAccount("ACCOUNT_EDIT", payload)}));
    const remove = document.createElement("button"); remove.type = "button"; remove.className = "text-button";
    remove.textContent = "Excluir"; remove.setAttribute("aria-label", `Excluir ${account.name}`);
    remove.addEventListener("click", async () => {
      if (window.confirm("Excluir esta conta? Contas usadas em lançamentos não podem ser excluídas.")) {
        await changeAccount("ACCOUNT_DELETE", {action: "ACCOUNT_DELETE", accountId: account.id, revision: account.metadataRevision, balanceRevision: account.balanceRevision});
      }
    });
    row.append(label, setBalance, clearBalance, edit, remove);
    return row;
  });
  byId("account-list").replaceChildren(...rows);
}

function currentAccountCreatePayload() {
  return {action: "ACCOUNT_CREATE", name: byId("account-name").value, kind: byId("account-kind").value};
}

async function changeAccount(action, payload, options = {}) {
  const message = byId(options.formIdentity ? "balance-message" : "account-message");
  const session = sessionVersion;
  const operation = Symbol("account mutation");
  pendingAccountMutations.add(operation);
  clearTransfers("Vínculos indisponíveis enquanto a conta é alterada.");
  message.textContent = "";
  byId("form-message").textContent = "";
  accountVersion++;
  accounts = null;
  refreshCsvAccounts();
  byId("balance-coverage").textContent = "A confirmar";
  byId("accounts-status").textContent = "Confirmando contas. Atualize a lista se necessário.";
  byId("account-list").replaceChildren();
  applyTransactionFilters();
  try {
    const success = await writeLedgerOperation(action, payload, options);
    if (session !== sessionVersion) return;
    pendingAccountMutations.delete(operation);
    accountVersion++;
    if (!success) {
      message.textContent = byId("form-message").textContent.startsWith("Operação rejeitada.") ? "Operação rejeitada. Confira os dados e atualize o mês." : "Resultado não confirmado. Atualize o mês ou cancele a operação pendente.";
      return;
    }
    if (action === "ACCOUNT_CREATE" && JSON.stringify(currentAccountCreatePayload()) === JSON.stringify(payload)) byId("account-name").value = "";
    await loadMonth();
  } catch (error) {
    if (session === sessionVersion) {
      pendingAccountMutations.delete(operation);
      accountVersion++;
      accounts = null;
      byId("balance-coverage").textContent = "Indisponível";
      byId("account-list").replaceChildren();
      refreshAccountFilter();
      message.textContent = error.message || "Não foi possível confirmar a alteração da conta. Atualize o mês.";
    }
  }
}

byId("account-form").addEventListener("submit", async (event) => {
  event.preventDefault();
  await changeAccount("ACCOUNT_CREATE", currentAccountCreatePayload());
});

async function loadCategories() {
  const version = ++categoryVersion;
  if (ledgerHasPendingOperation() || pendingCategoryMutations.size) return;
  pauseRenaming("category-list");
  const session = sessionVersion;
  try {
    const response = await fetchLedger("/api/categories", {cache: "no-store"});
    if (version !== categoryVersion || session !== sessionVersion || ledgerHasPendingOperation() || pendingCategoryMutations.size) return;
    if (response.status === 401) { showLogin(); return; }
    if (!response.ok) throw new Error("Não foi possível carregar as categorias.");
    const loaded = await response.json();
    if (version !== categoryVersion || session !== sessionVersion || ledgerHasPendingOperation() || pendingCategoryMutations.size) return;
    if (!Array.isArray(loaded) || loaded.some((item) => typeof item.id !== "string" || typeof item.name !== "string")) throw new Error("Resposta de categorias inválida.");
    categories = loaded;
    for (const id of uncertainParents) {
      if (!pendingParents.has(id)) uncertainParents.delete(id);
    }
    byId("categories-status").textContent = "";
    renderCategories();
    refreshCategoryFilter();
  } catch (error) {
    if (version !== categoryVersion || session !== sessionVersion) return;
    categories = null;
    interruptedCategoryParent = byId("category-parent").value || interruptedCategoryParent;
    clearCategoryParents();
    byId("categories-status").textContent = "Categorias indisponíveis. Atualize a página para tentar novamente.";
    byId("category-list").replaceChildren();
    refreshCategoryFilter();
  }
}

function clearCategoryParents() {
  const parent = byId("category-parent");
  parent.replaceChildren();
  parent.value = "";
  parent.disabled = true;
}

function renderCategories() {
  const version = categoryVersion;
  const parentSelect = byId("category-parent");
  const currentParent = parentSelect.value || interruptedCategoryParent;
  const rootOption = document.createElement("option"); rootOption.value = ""; rootOption.textContent = "Nenhuma — criar categoria principal";
  const roots = categories.filter((category) => !category.parentId && !uncertainParents.has(category.id));
  const rootOptions = roots.map((category) => {
    const option = document.createElement("option"); option.value = category.id; option.textContent = category.name; return option;
  });
  parentSelect.replaceChildren(rootOption, ...rootOptions);
  parentSelect.disabled = false;
  if (currentParent && !roots.some((category) => category.id === currentParent)) {
    interruptedCategoryParent = currentParent;
    parentSelect.selectedIndex = -1;
    byId("category-message").textContent = "A categoria principal anterior não está disponível. Escolha outra opção.";
  } else {
    interruptedCategoryParent = "";
    parentSelect.value = currentParent;
  }
  const rows = categories.map((category) => {
    const row = document.createElement("li"); row.className = "category-item";
    const label = document.createElement("span"); label.textContent = categoryLabel(category);
    const parent = document.createElement("select");
    parent.setAttribute("aria-label", `Categoria principal de ${category.name}`);
    const none = document.createElement("option"); none.value = ""; none.textContent = uncertainParents.has(category.id) ? "Categoria principal não confirmada" : "Categoria principal"; parent.append(none);
    for (const root of roots.filter((entry) => entry.id !== category.id)) {
      const option = document.createElement("option"); option.value = root.id; option.textContent = root.name; parent.append(option);
    }
    parent.value = uncertainParents.has(category.id) ? "" : category.parentId || "";
    parent.disabled = uncertainParents.has(category.id);
    parent.addEventListener("change", async () => {
      if (!Number.isSafeInteger(category.revision) || category.revision < 0) { byId("category-message").textContent = "Revisão indisponível. Atualize a lista."; return; }
      const parentId = parent.value || null;
      await writeCategory({action:"CATEGORY_PARENT",categoryId:category.id,revision:category.revision,name:null,parentId});
    });
    const rename = document.createElement("button"); rename.type = "button"; rename.className = "text-button"; rename.textContent = "Renomear"; rename.setAttribute("aria-label", `Renomear ${category.name}`);
    rename.setAttribute("data-field-edit-key", category.id);
    rename.addEventListener("click", () => {
      if (!Number.isSafeInteger(category.revision) || category.revision < 0) { byId("category-message").textContent = "Revisão indisponível. Atualize a lista."; return; }
      openFieldEdit({trigger: rename, heading: "categories-heading", list: "category-list", key: category.id,
        title: "Renomear categoria", context: categoryLabel(category), label: "Novo nome", value: category.name, inputMode: "text", parse: fieldEditName,
        current: () => version === categoryVersion && categories?.includes(category),
        action: "CATEGORY_RENAME", payload: name => ({action:"CATEGORY_RENAME",categoryId:category.id,revision:category.revision,name,parentId:null}),
        save: payload => writeCategory(payload)});
    });
    const remove = document.createElement("button"); remove.type = "button"; remove.className = "text-button"; remove.textContent = "Excluir"; remove.setAttribute("aria-label", `Excluir categoria ${category.name}`);
    remove.addEventListener("click", async () => {
      if (window.confirm("Excluir esta categoria? Categorias em uso ou com histórico de orçamento ou estorno, mesmo desfeito, não podem ser excluídas.")) {
        if (!Number.isSafeInteger(category.revision) || category.revision < 0) { byId("category-message").textContent = "Revisão indisponível. Atualize a lista."; return; }
        await writeCategory({action:"CATEGORY_DELETE",categoryId:category.id,revision:category.revision,name:null,parentId:null});
      }
    });
    row.append(label, parent, rename, remove);
    return row;
  });
  byId("category-list").replaceChildren(...rows);
}

function categoryPath(name, parent = null) {
  const special = value => /[/\\"]/.test(value) || value === "Não categorizado";
  if (parent === null) return special(name) ? JSON.stringify(name) : name;
  if (special(name) || special(parent)) return JSON.stringify(name) + " em " + JSON.stringify(parent);
  return parent + " / " + name;
}

function categoryLabel(category) {
  if (uncertainParents.has(category.id)) return `Categoria principal não confirmada / ${category.name}`;
  if (!category.parentId) return categoryPath(category.name);
  const parent = categories.find((entry) => entry.id === category.parentId);
  return parent && !uncertainParents.has(parent.id) ? categoryPath(category.name, parent.name) : `Categoria principal indisponível / ${category.name}`;
}

async function changeCategory(url, method, payload) {
  const message = byId("category-message");
  const session = sessionVersion;
  const operation = Symbol("category mutation");
  let definiteRejection = false;
  pendingCategoryMutations.add(operation);
  markCategoryReportUncertain();
  requestVersion++;
  byId("loading").hidden = true;
  message.textContent = "";
  try {
    const response = await send(url, method, payload ? JSON.stringify(payload) : undefined, payload ? "application/json" : undefined);
    if (session !== sessionVersion) return;
    if (response.status === 401) { showLogin(); return; }
    pendingCategoryMutations.delete(operation);
    requestVersion++;
    definiteRejection = [400, 403, 404, 409, 413, 415].includes(response.status);
    if (response.status === 409) throw new Error("Nome já utilizado, categoria em uso ou com histórico de orçamento/estorno, ou hierarquia inválida.");
    if (!response.ok) throw new Error("Não foi possível salvar a categoria. Confira o nome e tente novamente.");
    byId("category-name").value = "";
    await loadMonth();
    return true;
  } catch (error) {
    if (session === sessionVersion) {
      pendingCategoryMutations.delete(operation);
      if (!definiteRejection) categoryOutcomeUnknown = true;
      requestVersion++;
      byId("loading").hidden = true;
      message.textContent = error.message || "Não foi possível confirmar a alteração.";
    }
    return false;
  }
}

byId("category-form").addEventListener("submit", async (event) => {
  event.preventDefault();
  if (!categoryCreateReady) { byId("category-message").textContent = "Altere os dados antes de criar outra categoria."; return; }
  const parent = byId("category-parent");
  if (!categories || parent.disabled || parent.selectedIndex === -1) {
    byId("category-message").textContent = byId("category-recovery").hidden
      ? "Atualize a lista e confira a categoria principal antes de criar."
      : "Confira a operação pendente em Retomar categoria não confirmada.";
    return;
  }
  const name = byId("category-name").value.trim(), parentId = parent.value || null;
  if (categories.some(category => category.name === name && (category.parentId || null) === parentId)) {
    byId("category-message").textContent = "Categoria já cadastrada. Altere os dados antes de criar outra.";
    return;
  }
  await writeCategory({action:"CATEGORY_CREATE",categoryId:null,revision:null,name,parentId});
});

loginForm.addEventListener("submit", async (event) => {
  event.preventDefault();
  const session = sessionVersion;
  const button = loginForm.querySelector("button");
  const message = byId("login-message");
  message.textContent = "";
  button.disabled = true;
  try {
    const body = new URLSearchParams({username: byId("username").value, password: byId("password").value});
    const response = await send("/login", "POST", body, "application/x-www-form-urlencoded;charset=UTF-8");
    if (session !== sessionVersion) return;
    if (response.status === 401) throw new Error("Usuário ou senha inválidos.");
    if (!response.ok) throw new Error("Não foi possível entrar. Tente novamente.");
    byId("password").value = "";
    await loadMonth();
  } catch (error) {
    if (session === sessionVersion) message.textContent = error.message || "Não foi possível entrar. Tente novamente.";
  } finally {
    if (session === sessionVersion) button.disabled = false;
  }
});

byId("logout").addEventListener("click", async () => {
  if (submissionInProgress) return;
  const session = sessionVersion;
  try {
    const response = await send("/logout", "POST");
    if (session !== sessionVersion) return;
    if (!response.ok && response.status !== 401) throw new Error("Não foi possível sair. Tente novamente.");
    showLogin(false);
    notifyTabs("session-ended");
  } catch (error) {
    if (session === sessionVersion) showError("Não foi possível sair. Tente novamente.");
  }
});

function ledgerHasPendingOperation() {
  if (ledgerRefreshRequired || ledgerExternalResolved) return true;
  try { return !!ledgerOwnerToken && !!localStorage.getItem(`gastos-ledger-operation:${ledgerOwnerToken}`); }
  catch (error) { return true; }
}

function hideLedgerUntilResolved() {
  clearMonth("Dados não confirmados. Resolva a operação pendente e atualize o mês.");
  byId("balance-coverage").textContent = "A confirmar";
  clearEvolution("Evolução não confirmada. Resolva a operação pendente e atualize o mês.");
  clearGoals("Metas não confirmadas; resolva a operação pendente.");
  accounts = null; byId("account-list").replaceChildren(); byId("accounts-status").textContent = "Contas não confirmadas; resolva a operação pendente.";
  refreshCsvAccounts();
  markCategoryReportUncertain();
}

function currentLedgerCreatePayload() {
  const description = byId("description").value.trim();
  if (!description) throw new Error("Informe uma descrição.");
  return {date: byId("date").value, description, amountMinor: parseCents(byId("amount").value), kind: byId("kind").value};
}

async function ledgerCommitment(id, payload) {
  const hash = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(JSON.stringify({id, payload})));
  return Array.from(new Uint8Array(hash), (byte) => byte.toString(16).padStart(2, "0")).join("");
}

async function accountCommitment(id, payload, session, owner, createKey, domain = "account") {
  const response = await sendLedger(`/api/ledger-operations/${encodeURIComponent(id)}/${domain}-commitment?createKey=${createKey}`, "PUT", JSON.stringify(payload), {}, session, owner);
  if (!response || session !== sessionVersion || owner !== ledgerOwnerToken) throw new Error("Sessão alterada durante a verificação.");
  if (response.status === 401) { showLogin(); throw new Error("Sessão expirada."); }
  if (response.status === 400) throw new Error("Confira os dados antes de enviar.");
  if (!response.ok) throw new Error("Chave de confirmação indisponível; preserve a operação pendente.");
  const result = await response.json();
  if (session !== sessionVersion || owner !== ledgerOwnerToken || !/^[0-9a-f]{96}$/.test(result.commitment)) throw new Error("Não foi possível conferir a operação.");
  return result.commitment;
}

async function sendLedger(url, method, body, extraHeaders, session, owner, preparedHeaders) {
  const headers = {...(preparedHeaders ?? await csrf()), ...extraHeaders};
  if (session !== sessionVersion || owner !== ledgerOwnerToken) return null;
  if (body !== undefined && !headers["Content-Type"]) headers["Content-Type"] = "application/json";
  return fetchLedger(url, {method, headers, body, cache: "no-store"});
}

async function writeLedgerOperation(action, payload, options = {}) {
  invalidateTransactionRows();
  rowWrites++;
  try { return await writeLedgerOperationUncached(action, payload, options); }
  finally { rowWrites--; invalidateTransactionRows(); }
}

async function writeLedgerOperationUncached(action, payload, {onRejected, validatePending, onApplied, formIdentity} = {}) {
  if (!ledgerOwnerToken || !navigator.locks) throw new Error("Atualize o mês em navegador com envio seguro entre abas.");
  const retry = action === "CREATE" && ledgerRefreshRequired && externalEntryNotice?.missingReceipt
    ? externalEntryNotice : null;
  const storageVersion = ledgerStorageVersion;
  function checkPending(value, expected = value, freshReservation = false) {
    // A refresh during CSRF can see this tab's first reservation. It still needs an exact 404.
    const notice = freshReservation && ledgerRefreshRequired ? externalEntryNotice : retry;
    const changed = notice && (notice !== externalEntryNotice || !notice.missingReceipt
      || ledgerExternalResolved === notice.operation || notice.operation !== value);
    if ((action === "CREATE" && (value !== expected || storageVersion !== ledgerStorageVersion))
        || changed || (ledgerRefreshRequired && !notice)) {
      throw new Error("Atualize o mês para conferir a operação realizada em outra aba.");
    }
    validatePending?.(value);
  }
  const session = sessionVersion, owner = ledgerOwnerToken;
  let success = false;
  await withSessionLock("gastos-ledger-operation", async (lock) => {
    if (session !== sessionVersion || owner !== ledgerOwnerToken) return;
    if (!lock) throw new Error("Outra aba está enviando um lançamento.");
    const storageKey = `gastos-ledger-operation:${owner}`;
    let previous;
    try { previous = localStorage.getItem(storageKey); } catch (error) { throw new Error("Não foi possível acessar a chave de segurança."); }
    if (pendingLedgerForm && pendingLedgerForm.operation !== previous) {
      throw new Error("Atualize o mês para conferir a operação anterior.");
    }
    // A shared key can become visible before the storage event reaches the form.
    if (formIdentity === entryForm && previous?.startsWith("CREATE:") && !pendingLedgerForm && !retry) {
      observeEntryCreation(previous);
      ledgerRefreshRequired = true;
    }
    checkPending(previous);
    if (previous && !previous.startsWith(`${action}:`)) throw new Error("Resolva a operação anterior antes de continuar.");
    const id = previous ? previous.split(":")[1] : crypto.randomUUID();
    let digest;
    try {
      digest = action.startsWith("ACCOUNT_") || action.startsWith("REFUND_") || action.startsWith("GOAL_") || action.startsWith("CATEGORY_") || action === "BUDGET_SET" ? await accountCommitment(id, payload, session, owner, !previous, action.startsWith("REFUND_") ? "refund" : action.startsWith("GOAL_") ? "goal" : action.startsWith("CATEGORY_") ? "category" : action === "BUDGET_SET" ? "budget" : "account") : await ledgerCommitment(id, payload);
    } catch (error) { throw new Error(action.startsWith("ACCOUNT_") || action.startsWith("REFUND_") || action.startsWith("GOAL_") || action.startsWith("CATEGORY_") || action === "BUDGET_SET" ? error.message : "Este navegador não permite verificar a operação com segurança."); }
    if (session !== sessionVersion || owner !== ledgerOwnerToken) return;
    if (action === "CREATE" || validatePending || ledgerRefreshRequired) {
      checkPending(localStorage.getItem(storageKey), previous);
    }
    if (previous && (action.startsWith("ACCOUNT_") || action.startsWith("REFUND_") || action.startsWith("GOAL_") || action.startsWith("CATEGORY_") || action === "BUDGET_SET") && previous.split(":")[2].slice(0, 32) !== digest.slice(0, 32)) throw new Error("Chave de confirmação diferente. Preserve ou cancele a operação anterior.");
    if (previous && previous.split(":")[2] !== digest) throw new Error("Repita os mesmos dados ou cancele a operação anterior.");
    const operation = previous || `${action}:${id}:${digest}${action === "BUDGET_SET" ? `:${payload.month}:${payload.categoryId}:${payload.revision === null ? "n" : payload.revision}` : ""}`;
    try { localStorage.setItem(storageKey, operation); } catch (error) { throw new Error("Não foi possível guardar a chave de segurança. Nada foi enviado."); }
    const retained = fieldEditRetained;
    if (retained?.session === session && retained.owner === owner && retained.action === action
        && JSON.stringify(retained.payload) === JSON.stringify(payload)) retained.operation = operation;
    if (action !== "IMPORT") invalidateCsvAttempt("Outra operação iniciada. Confira uma nova prévia antes de importar.");
    setLedgerCancelTarget(operation);
    hideLedgerUntilResolved();
    // Reserve a new id before CSRF so a session change cannot lose it. Check again before sending.
    let creationHeaders;
    if (action === "CREATE") {
      try { creationHeaders = await csrf(); }
      catch { throw new Error("Não foi possível iniciar o envio. Atualize o mês ou cancele a tentativa."); }
      if (session !== sessionVersion || owner !== ledgerOwnerToken) return;
      checkPending(localStorage.getItem(storageKey), operation, !previous);
    }
    // Reuse the original fields only while retrying the same form or edit.
    if (!formIdentity || pendingLedgerForm?.formIdentity !== formIdentity) {
      pendingLedgerForm = onApplied ? {operation, onApplied, formIdentity} : null;
    }
    try {
      let response;
      if (action.startsWith("CATEGORY_")) {
        response = await sendLedger(`/api/ledger-operations/${encodeURIComponent(id)}/category-reservation`, "PUT", JSON.stringify(payload), {}, session, owner);
        if (response && response.ok && session === sessionVersion && owner === ledgerOwnerToken) response = await sendLedger(`/api/ledger-operations/${encodeURIComponent(id)}/category`, "PUT", JSON.stringify(payload), {}, session, owner);
      } else if (action === "BUDGET_SET") {
        response = await sendLedger(`/api/ledger-operations/${encodeURIComponent(id)}/budget-reservation`, "PUT", JSON.stringify(payload), {}, session, owner);
        if (response && response.ok && session === sessionVersion && owner === ledgerOwnerToken) response = await sendLedger(`/api/ledger-operations/${encodeURIComponent(id)}/budget`, "PUT", JSON.stringify(payload), {}, session, owner);
      } else response = ["REFUND_CREATE", "REFUND_DELETE"].includes(action)
        ? await sendLedger(`/api/ledger-operations/${encodeURIComponent(id)}/refund`, "PUT", JSON.stringify(payload), {}, session, owner)
        : ["GOAL_CREATE", "GOAL_UPDATE"].includes(action)
        ? await sendLedger(`/api/ledger-operations/${encodeURIComponent(id)}/goal`, "PUT", JSON.stringify(payload), {}, session, owner)
        : ["ACCOUNT_CREATE", "ACCOUNT_EDIT", "ACCOUNT_DELETE", "ACCOUNT_BALANCE"].includes(action)
        ? await sendLedger(`/api/ledger-operations/${encodeURIComponent(id)}/account`, "PUT", JSON.stringify(payload), {}, session, owner)
        : action === "TRANSFER_LINK" || action === "TRANSFER_UNLINK"
        ? await sendLedger(`/api/ledger-operations/${encodeURIComponent(id)}/transfer`, "PUT", JSON.stringify(payload), {}, session, owner)
        : action === "IMPORT"
        ? await sendLedger(`/api/manual-csv/${encodeURIComponent(id)}`, "PUT", payload, {"Content-Type": "text/csv"}, session, owner)
        : action === "CREATE"
        ? await sendLedger("/api/transactions", "POST", JSON.stringify(payload), {"Idempotency-Key": id}, session, owner, creationHeaders)
        : await sendLedger(`/api/ledger-operations/${encodeURIComponent(id)}${action === "CATEGORY" || action === "ACCOUNT" ? "/assignment" : ""}`, "PUT", JSON.stringify(payload), {}, session, owner);
      if (!response || session !== sessionVersion) return;
      if (response.status === 401) { showLogin(); return; }
      if (!response.ok) {
        if (!previous && [400, 404, 409].includes(response.status)) {
          const canceled = await sendLedger(`/api/ledger-operations/${encodeURIComponent(id)}/cancel`, "PUT", undefined, {}, session, owner);
          if (!canceled || session !== sessionVersion) return;
          if (canceled.ok) {
            if (localStorage.getItem(storageKey) === operation) localStorage.removeItem(storageKey);
            setLedgerCancelTarget();
            byId("form-message").textContent = "Operação rejeitada. Confira os dados e atualize o mês.";
            settleLedgerForm(operation, "CANCELED");
            onRejected?.();
          } else byId("form-message").textContent = "Resultado não confirmado. Atualize o mês ou cancele a operação pendente.";
        } else byId("form-message").textContent = "Operação anterior não confirmada. Repita os mesmos dados ou cancele a tentativa.";
        return;
      }
      if (localStorage.getItem(storageKey) === operation) localStorage.removeItem(storageKey);
      setLedgerCancelTarget();
      byId("form-message").textContent = "";
      success = true;
      settleLedgerForm(operation, "APPLIED");
    } catch (error) {
      if (session === sessionVersion) byId("form-message").textContent = "Resultado não confirmado. Repita os mesmos dados ou cancele a operação pendente.";
    }
  });
  return success;
}

function setLedgerCancelTarget(operation) {
  // A click belongs to the operation displayed in this session, even if the lock is delayed.
  ledgerCancelTarget = operation ? {operation, session:sessionVersion, owner:ledgerOwnerToken} : null;
  byId("ledger-cancel-pending").hidden = !ledgerCancelTarget;
}

byId("ledger-cancel-pending").addEventListener("click", async () => {
  if (!ledgerOwnerToken || !navigator.locks) return;
  const target = ledgerCancelTarget;
  const storageVersion = ledgerStorageVersion;
  let refresh = false;
  await withSessionLock("gastos-ledger-operation", async (lock) => {
    if (!target || target !== ledgerCancelTarget) return;
    const {operation:pending, session, owner} = target;
    if (session !== sessionVersion || owner !== ledgerOwnerToken) return;
    if (!lock) { byId("form-message").textContent = "Outra aba está enviando um lançamento."; return; }
    const key = `gastos-ledger-operation:${owner}`;
    function stillPending(sent = false) {
      if (session !== sessionVersion || owner !== ledgerOwnerToken || storageVersion !== ledgerStorageVersion
          || (!sent && target !== ledgerCancelTarget)) return false;
      if (localStorage.getItem(key) === pending) return true;
      if (target !== ledgerCancelTarget) return false;
      setLedgerCancelTarget();
      ledgerRefreshRequired = true;
      if (externalEntryNotice) externalEntryNotice.missingReceipt = false;
      byId("form-message").textContent = "A operação pendente mudou. Atualize o mês antes de cancelar.";
      return false;
    }
    try {
      if (!stillPending()) return;
      invalidateCsvAttempt("Confira o resultado do cancelamento antes de importar.");
      hideLedgerUntilResolved();
      const headers = await csrf();
      if (!stillPending()) return;
      const response = await sendLedger(`/api/ledger-operations/${encodeURIComponent(pending.split(":")[1])}/cancel`, "PUT", undefined, {}, session, owner, headers);
      if (!response || session !== sessionVersion || owner !== ledgerOwnerToken) return;
      if (response.status === 401) { showLogin(); return; }
      // A month refresh can recreate the button while the same cancellation is in flight.
      if (!stillPending(true)) return;
      if (response.ok) {
        localStorage.removeItem(key);
        resolvePendingForms(pending, "CANCELED");
        byId("form-message").textContent = "Operação cancelada.";
        refresh = true;
      }
      else if (response.status === 409) refresh = true;
      else byId("form-message").textContent = "Cancelamento não confirmado. Atualize o mês ou tente novamente.";
    } catch (error) { if (target === ledgerCancelTarget && session === sessionVersion) byId("form-message").textContent = "Cancelamento não confirmado. Atualize o mês ou tente novamente."; }
  });
  if (refresh) await loadMonth();
});

function observeEntryCreation(operation) {
  if (externalEntryNotice?.operation !== operation) {
    externalEntryNotice = {operation, fields:inputSnapshot(entryFields), inputVersion:entryInputVersion, missingReceipt:false};
  }
}

if (typeof window !== "undefined" && typeof window.addEventListener === "function") window.addEventListener("storage", (event) => {
  if (!ledgerOwnerToken || (event.key !== null && event.key !== `gastos-ledger-operation:${ledgerOwnerToken}`)) return;
  ledgerStorageVersion++;
  setLedgerCancelTarget();
  const operation = event.newValue || event.oldValue;
  if (operation?.startsWith("CREATE:")) observeEntryCreation(operation);
  if (externalEntryNotice) externalEntryNotice.missingReceipt = false;
  if (event.oldValue && !event.newValue) {
    ledgerExternalResolved = event.oldValue;
    // A second creation can start before this tab reads the first receipt.
    resolvedEntryNotice = externalEntryNotice?.operation === event.oldValue ? externalEntryNotice : null;
    externalEntryNotice = null;
  }
  ledgerRefreshRequired = true;
  invalidateCsvAttempt("Operação alterada em outra aba. Atualize o mês e confira uma nova prévia.");
  hideLedgerUntilResolved();
  updateEntryCancel();
  byId("form-message").textContent = "Operação de lançamento em outra aba. Atualize o mês.";
  if (!authenticated && appView.hidden) loadMonth();
});

const entryFields = ["description", "amount", "date", "kind"];

function applyEntryEditConfirmation(edit, fields) {
  if (editingEntry !== edit) return;
  if (inputSnapshot(entryFields) === fields) {
    clearEntryForm();
    return;
  }
  // Only our update was confirmed. A newer revision in the list may belong to another tab.
  const revision = edit.revision + 1;
  editingEntry = {...edit, revision: Number.isSafeInteger(revision) ? revision : null};
}

function clearEntryForm() {
  resetEdit();
  entryForm.reset();
  setEntryDate();
}

entryForm.addEventListener("submit", async (event) => {
  event.preventDefault();
  if (submissionInProgress) return;
  submissionInProgress = true;
  updateEntryCancel();
  const button = entryForm.querySelector("button");
  const message = byId("form-message");
  message.textContent = "";
  button.disabled = true;
  const fields = entryFields.map(byId);
  fields.forEach((field) => { field.disabled = true; });
  let refreshMonth = false;
  const submittedEdit = editingEntry;
  const submittedChoice = monthChoiceVersion;
  const submittedInput = entryInputVersion;
  const session = sessionVersion;
  try {
    if (submittedEdit && !Number.isSafeInteger(submittedEdit.revision)) {
      throw new Error("Não foi possível representar a revisão atual. O rascunho foi mantido.");
    }
    const payload = currentLedgerCreatePayload();
    const snapshot = inputSnapshot(entryFields);
    const operation = submittedEdit ? {action: "EDIT", targetId: submittedEdit.id, revision: submittedEdit.revision, ...payload} : payload;
    const success = await writeLedgerOperation(submittedEdit ? "EDIT" : "CREATE", operation, {
      onRejected() { refreshMonth = true; },
      formIdentity: submittedEdit || entryForm,
      onApplied() {
        if (submittedEdit) applyEntryEditConfirmation(submittedEdit, snapshot);
        else if (!editingEntry && entryInputVersion === submittedInput && inputSnapshot(entryFields) === snapshot) {
          clearEntryForm();
        }
      }
    });
    if (session !== sessionVersion) return;
    if (success) {
      if (monthChoiceVersion === submittedChoice) byId("month").value = payload.date.slice(0, 7);
      refreshMonth = true;
    }
  } catch (error) {
    if (session !== sessionVersion) return;
    message.textContent = error.message || "Não foi possível preparar o lançamento.";
    try { if (ledgerOwnerToken && localStorage.getItem(`gastos-ledger-operation:${ledgerOwnerToken}`)) message.textContent += " Há uma operação anterior não confirmada."; } catch (ignored) { /* Keep the original validation message. */ }
  }
  finally {
    if (session === sessionVersion) {
      submissionInProgress = false;
      updateEntryCancel();
      button.disabled = false;
      fields.forEach((field) => { field.disabled = false; });
    }
  }
  if (refreshMonth) await loadMonth();
});

byId("cancel-edit").addEventListener("click", () => {
  if (submissionInProgress || (!editingEntry && pendingEntryCreation())) return;
  clearEntryForm();
  if (!ledgerHasPendingOperation()) byId("form-message").textContent = "";
  byId("description").focus();
});

async function deleteEntry(id, revision, button) {
  if (submissionInProgress) return;
  if (!window.confirm("Excluir este lançamento?")) return;
  button.disabled = true;
  const session = sessionVersion;
  try {
    const success = await writeLedgerOperation("DELETE", {action: "DELETE", targetId: id, revision});
    if (session !== sessionVersion) return;
    if (success) await loadMonth();
  } catch (error) {
    if (session !== sessionVersion) return;
    showError(error.message || "Não foi possível confirmar a exclusão.");
  }
  finally { button.disabled = false; }
}

let csvPreview = null;
let csvPreviewVersion = 0;
let csvAttemptVersion = 0;
let csvFileVersion = 0;
let csvFileReading = false;

function readSheetOptions() {
  const encoding = byId("sheet-encoding").value;
  const skip = byId("sheet-skip-lines").value;
  if (!["utf-8", "windows-1252"].includes(encoding) || !/^(?:[0-9]|10)$/.test(skip)) return null;
  return {encoding, skipLines: Number(skip)};
}

function sameSheetOptions(options) {
  const selected = readSheetOptions();
  return Boolean(options && selected && selected.encoding === options.encoding && selected.skipLines === options.skipLines);
}

function describeSheetOptions(options) {
  if (!options) return "Confira as opções avançadas de leitura.";
  const encoding = options.encoding === "utf-8" ? "UTF-8" : "Windows-1252";
  return encoding + " · " + options.skipLines + (options.skipLines === 1 ? " linha inicial" : " linhas iniciais");
}

function updateSheetOptionsNotice() {
  const options = readSheetOptions();
  byId("sheet-read-options").textContent = options
    ? describeSheetOptions(options) + (options.skipLines === 1 ? " será ignorada." : " serão ignoradas.")
    : describeSheetOptions(null);
}

function clearSheet({resetReadOptions = true} = {}) {
  sheetVersion++;
  sheetTable = null;
  sheetReadOptions = null;
  byId("sheet-file").value = "";
  byId("sheet-picker-label").textContent = "Escolher CSV ou TSV";
  byId("sheet-loaded").textContent = "";
  byId("sheet-mapping").hidden = true;
  byId("sheet-status").textContent = "";
  for (const id of ["sheet-bank", "sheet-source", "sheet-alias"]) byId(id).value = "";
  for (const id of ["sheet-date", "sheet-description", "sheet-amount", "sheet-id"]) byId(id).replaceChildren();
  if (resetReadOptions) {
    byId("sheet-encoding").value = "utf-8";
    byId("sheet-skip-lines").value = "0";
    byId("sheet-advanced").open = false;
  }
  updateSheetOptionsNotice();
}

function clearOfx({keepSheet = false, keepSheetReadOptions = false} = {}) {
  if (!keepSheet) clearSheet({resetReadOptions: !keepSheetReadOptions});
  sheetReviewValues = null;
  ofxVersion++;
  byId("ofx-file").value = "";
  byId("ofx-rows").replaceChildren();
  byId("ofx-actions").hidden = true;
  byId("ofx-actions").removeAttribute?.("data-passport-locked");
  byId("ofx-count").textContent = "";
  byId("ofx-reviewed").textContent = "";
  byId("ofx-source").textContent = "";
  byId("ofx-source").hidden = true;
  byId("ofx-progress").value = 0;
  byId("ofx-progress").max = 1;
  byId("ofx-pending-only").checked = false;
  byId("ofx-pending-only").onchange = null;
  byId("ofx-empty").hidden = true;
  byId("ofx-next").hidden = true;
  byId("ofx-next").onclick = null;
  byId("ofx-message").textContent = "";
  byId("ofx-prepare").disabled = true;
  byId("ofx-prepare").onclick = null;
}

function renderOfxReview(transactions, card, current, message, prepare, sourceLabel, validate,
    setReady = ready => { prepare.disabled = !ready; }) {
    const review = globalThis.ClaraOfxReview;
    const decisions = transactions.map(() => "");
    const next = byId("ofx-next"), progress = byId("ofx-progress");
    const filter = byId("ofx-pending-only"), source = byId("ofx-source");
    source.textContent = typeof sourceLabel === "string" ? sourceLabel : "";
    source.hidden = !source.textContent;
    let pendingOnly = false, decisionVersion = 0;
    filter.checked = false;
    progress.max = transactions.length;
    const focusPending = index => {
      const field = byId("ofx-kind-" + index);
      field.focus({preventScroll: true});
      field.scrollIntoView({block: "center", behavior: "instant"});
    };
    next.onclick = () => {
      if (!current()) return;
      const index = decisions.indexOf("");
      if (index >= 0) focusPending(index);
    };
    const count = () => {
      const pending = decisions.filter(v => !v).length;
      const selected = decisions.filter(v => v && v !== "SKIP").length;
      progress.value = decisions.length - pending;
      byId("ofx-reviewed").textContent = `${progress.value} de ${decisions.length} revisados`;
      next.hidden = pending === 0;
      byId("ofx-count").textContent = pending ? `Sem escolha: ${pending} · No lote: ${selected}`
        : selected ? `No lote: ${selected} · Fora do lote: ${transactions.length-selected}`
        : "Inclua ao menos um movimento para preparar o lote.";
      setReady(pending === 0 && selected > 0);
      rows.forEach((item, index) => { item.hidden = pendingOnly && !!decisions[index]; });
      byId("ofx-empty").hidden = !pendingOnly || pending > 0;
    };
    const rows = transactions.map((row, index) => {
      const item = document.createElement("li"), label = document.createElement("label");
      const amount = document.createElement("strong"), select = document.createElement("select");
      label.htmlFor = select.id = "ofx-kind-" + index;
      const date = document.createElement("small");
      date.textContent = row.date.split("-").reverse().join("/");
      label.append(date, document.createTextNode(row.description));
      if (row.history) {
        const history = document.createElement("small");
        history.className = "bank-review-state";
        history.textContent = row.history === "IMPORTED" ? "Já importado" :
          row.history === "NEW" ? "Sem importação com esta referência" :
          row.history === "CHECK" ? "Registro divergente ou alterado. Confira no diário." :
          "Comparação indisponível. Confira no diário.";
        label.append(history);
      }
      amount.textContent = review.money(row.amountMinor);
      amount.id = "ofx-amount-" + index;
      select.setAttribute("aria-describedby", amount.id);
      select.add(new Option("Escolha o tipo", ""));
      for (const value of review.choices(row.type, card)) {
        select.add(new Option(review.labels[value], value));
      }
      select.addEventListener("change", () => {
        if (!current()) { select.value = decisions[index]; return; }
        const focused = document.activeElement === select;
        decisions[index] = select.value;
        decisionVersion++;
        count();
        if (item.hidden && focused) {
          const following = decisions.indexOf("", index + 1);
          const pending = following < 0 ? decisions.indexOf("") : following;
          if (pending >= 0) focusPending(pending);
          else (prepare.disabled ? filter : prepare).focus({preventScroll: true});
        }
      });
      item.append(label, amount);
      if (card && row.type !== "DEBIT") {
        const reason = document.createElement("small");
        reason.id = "ofx-skip-" + index;
        reason.textContent = "Crédito ou pagamento de fatura. Este item fica fora das compras.";
        select.setAttribute("aria-describedby", amount.id + " " + reason.id);
        item.append(reason);
      }
      item.append(select);
      return item;
    });
    byId("ofx-rows").replaceChildren(...rows);
    byId("ofx-actions").hidden = false;
    filter.onchange = () => {
      if (!current()) { filter.checked = pendingOnly; return; }
      pendingOnly = filter.checked;
      count();
    };
    count();
    message.textContent = card
      ? "Cartão de crédito: confirme somente compras. Créditos, estornos e pagamentos ficam fora do lote para evitar duplicação. Preparar não envia nem grava."
      : "Confira cada movimento. Preparar o lote não envia nem grava os lançamentos.";
    let validating = false;
    // The standalone rehearsal has no editable CSV preview.
    const draftVersion = () => typeof csvPreviewVersion === "undefined" ? 0 : csvPreviewVersion;
    const canReplace = () => {
      if (!ledgerHasPendingOperation() && !csvFileReading && !byId("csv-preview").disabled) return true;
      message.textContent = "Resolva a operação pendente ou aguarde a leitura do CSV.";
      return false;
    };
    prepare.onclick = async () => {
      if (!current() || prepare.disabled || validating || !canReplace()) return;
      const input = byId("csv-input"), original = input.value;
      const draft = draftVersion(), choices = decisionVersion;
      let value;
      try { value = review.csv(transactions, decisions); }
      catch (error) { message.textContent = error.message; return; }
      if (original && !window.confirm("Substituir o conteúdo CSV pelos movimentos escolhidos?")) return;
      if (!current()) return;
      if (validate) {
        // The owner may revoke access on the PC while the phone shows the confirmation.
        validating = true;
        try {
          if ((await validate()) !== true || !current() || prepare.disabled) return;
        } catch (error) {
          if (current()) message.textContent = "Não foi possível confirmar a conexão. A revisão foi mantida.";
          return;
        } finally {
          validating = false;
        }
        if (!canReplace()) return;
        if (input.value !== original || draftVersion() !== draft || decisionVersion !== choices) {
          message.textContent = "O CSV ou as escolhas mudaram. Confira a revisão e prepare o lote novamente.";
          return;
        }
      }
      input.value = value;
      input.dispatchEvent(new Event("input", {bubbles: true}));
      clearOfx();
      byId("csv-message").textContent = "Lote preparado. Conferir prévia envia ao diário local as linhas abaixo. Só a confirmação grava.";
      byId("csv-heading").focus();
    };
}

const sheetErrors = {
  FORMAT: "Confira o formato, as linhas iniciais, o cabeçalho e o limite de 200 movimentos.",
  ENCODING: "Confira a codificação do arquivo. Use UTF-8 ou escolha Windows-1252 nas opções avançadas.",
  DATE: "Confira as datas no formato dia/mês/ano ou AAAA-MM-DD.",
  FITID: "Confira os identificadores e o apelido estável.",
  AMOUNT: "Confira as moedas e os valores. Use somente reais e confira o sinal das compras.",
  DESCRIPTION: "Confira as descrições de até 120 caracteres sem aspas ou vírgulas.",
  CRYPTO: "Use o endereço local ou HTTPS privado.",
  MAPPING: "Escolha banco, origem e colunas. Use o valor de cada movimento, sem saldos."
};
function sheetError(error) {
  return Object.hasOwn(sheetErrors, error?.code) ? sheetErrors[error.code] : "Não foi possível ler a planilha. Confira o formato e o mapeamento.";
}
byId("sheet-clear").addEventListener("click", () => {
  if ((sheetTable || !byId("ofx-actions").hidden) && !window.confirm("Descartar a planilha e a revisão atual?")) return;
  clearOfx();
  byId("sheet-file").focus();
});
byId("sheet-file").addEventListener("change", async () => {
  const picker = byId("sheet-file"), file = picker.files[0];
  picker.value = "";
  if (!file) return;
  if ((sheetTable || !byId("ofx-actions").hidden) && !window.confirm("Descartar a leitura atual para abrir outra planilha?")) return;
  const options = readSheetOptions();
  clearOfx({keepSheetReadOptions: true});
  const session = sessionVersion, owner = ledgerOwnerToken, version = sheetVersion;
  const current = () => session === sessionVersion && owner === ledgerOwnerToken && version === sheetVersion && sameSheetOptions(options);
  const message = byId("sheet-status");
  if (!owner) { message.textContent = "Atualize o mês para confirmar sua sessão."; return; }
  if (!file.size || file.size > 65536) { message.textContent = "Escolha um arquivo não vazio de até 64 KiB."; return; }
  if (!options) { message.textContent = "Confira as opções avançadas de leitura."; return; }
  sheetReadOptions = options;
  message.textContent = "Lendo a planilha neste aparelho. " + describeSheetOptions(options) +
    (options.skipLines === 1 ? " será ignorada." : " serão ignoradas.");
  try {
    const [bytes] = await Promise.all([file.arrayBuffer(), import("/bank-sheet.js")]);
    if (!current()) return;
    const table = globalThis.ClaraSheet.read(bytes, options);
    if (!current()) return;
    sheetTable = table;
    for (const id of ["sheet-date", "sheet-description", "sheet-amount", "sheet-id"]) {
      const select = byId(id);
      select.replaceChildren(new Option("Escolha a coluna", ""));
      if (id === "sheet-id") select.add(new Option("Sem identificador", "-1"));
      table.headers.forEach((header, index) => select.add(new Option((index + 1) + " · " + header, String(index))));
    }
    byId("sheet-mapping").hidden = false;
    byId("sheet-picker-label").textContent = "Trocar planilha";
    byId("sheet-loaded").textContent = "Planilha lida no aparelho · " + table.rows.length +
      (table.rows.length === 1 ? " movimento" : " movimentos");
    message.textContent = describeSheetOptions(options) + (options.skipLines === 1 ? " ignorada" : " ignoradas") + " · " + table.rows.length +
      " movimento(s) para conferir. Escolha explicitamente o banco, a origem e cada coluna.";
  } catch (error) { if (current()) message.textContent = sheetError(error); }
});
function changeSheetOptions() {
  if (!sheetReadOptions || sameSheetOptions(sheetReadOptions)) {
    updateSheetOptionsNotice();
    return;
  }
  if (sheetReviewValues && !byId("ofx-actions").hidden &&
      !window.confirm("Alterar as opções de leitura e descartar a planilha e as escolhas da revisão?")) {
    byId("sheet-encoding").value = sheetReadOptions.encoding;
    byId("sheet-skip-lines").value = String(sheetReadOptions.skipLines);
    updateSheetOptionsNotice();
    return;
  }
  clearOfx({keepSheetReadOptions: true});
  byId("sheet-status").textContent = "Opções alteradas. Escolha o arquivo novamente para conferir a nova leitura.";
}
for (const id of ["sheet-encoding", "sheet-skip-lines"]) {
  byId(id).addEventListener("input", changeSheetOptions);
  byId(id).addEventListener("change", changeSheetOptions);
}
const sheetFields = ["sheet-bank", "sheet-source", "sheet-alias", "sheet-date", "sheet-description", "sheet-amount", "sheet-id"];
for (const id of sheetFields) {
  const changed = () => {
    if (!sheetTable) return;
    if (sheetReviewValues && !byId("ofx-actions").hidden) {
      if (sheetFields.every(field => byId(field).value === sheetReviewValues[field])) return;
      if (!window.confirm("Alterar o mapeamento e descartar as escolhas da revisão?")) {
        for (const field of sheetFields) byId(field).value = sheetReviewValues[field];
        return;
      }
    }
    sheetVersion++;
    clearOfx({keepSheet: true});
    byId("sheet-status").textContent = "Mapeamento alterado. Abra uma nova revisão para conferir.";
  };
  byId(id).addEventListener("input", changed);
  byId(id).addEventListener("change", changed);
}
byId("sheet-review").addEventListener("click", async () => {
  if (!sheetTable) return;
  if (!sameSheetOptions(sheetReadOptions)) {
    changeSheetOptions();
    return;
  }
  const readOptions = sheetReadOptions;
  const table = sheetTable, owner = ledgerOwnerToken, session = sessionVersion;
  const value = id => byId(id).value;
  const bank = value("sheet-bank"), source = value("sheet-source"), alias = value("sheet-alias");
  const columns = ["sheet-date", "sheet-description", "sheet-amount", "sheet-id"].map(value);
  const message = byId("sheet-status");
  if (!owner || !["btg", "rico", "xp"].includes(bank) || !["account", "card-negative", "card-positive"].includes(source)
      || !/^[A-Za-z0-9_-]{1,32}$/.test(alias) || columns.some(v => !/^-?\d+$/.test(v))
      || columns.slice(0, 3).some(v => Number(v) < 0 || Number(v) >= table.headers.length)
      || Number(columns[3]) < -1 || Number(columns[3]) >= table.headers.length
      || new Set(columns.filter(v => v !== "-1")).size !== columns.filter(v => v !== "-1").length) {
    message.textContent = sheetErrors.MAPPING; return;
  }
  if (!byId("ofx-actions").hidden && !window.confirm("Substituir a revisão atual?")) return;
  clearOfx({keepSheet: true});
  const version = ++sheetVersion, reviewVersion = ofxVersion;
  const current = () => session === sessionVersion && owner === ledgerOwnerToken
    && version === sheetVersion && reviewVersion === ofxVersion && sameSheetOptions(readOptions);
  message.textContent = "Preparando revisão local…";
  try {
    await Promise.all([import("/bank-sheet.js"), import("/ofx-review.js")]);
    if (!current()) return;
    const [date, description, amount, id] = columns.map(Number);
    const result = await globalThis.ClaraSheet.parse(table, {bank, source, alias, date, description, amount, id});
    if (!current()) return;
    renderOfxReview(result.transactions, result.accountType === "CREDIT_CARD", current,
      byId("ofx-message"), byId("ofx-prepare"));
    sheetReviewValues = Object.fromEntries(sheetFields.map(field => [field, value(field)]));
    message.textContent = "Revise cada movimento abaixo antes de preparar o lote.";
    byId("ofx-actions").scrollIntoView({block: "start"});
  } catch (error) { if (current()) message.textContent = sheetError(error); }
});
byId("ofx-clear").addEventListener("click", () => { clearOfx(); byId("ofx-file").focus(); });
byId("ofx-file").addEventListener("change", async () => {
  const picker = byId("ofx-file"), file = picker.files[0];
  picker.value = "";
  if (!file) return;
  if ((!byId("ofx-actions").hidden || sheetTable) && !window.confirm("Descartar a leitura atual para abrir outro extrato?")) return;
  clearOfx();
  const session = sessionVersion, owner = ledgerOwnerToken, version = ofxVersion;
  const current = () => session === sessionVersion && owner === ledgerOwnerToken && version === ofxVersion;
  const message = byId("ofx-message"), prepare = byId("ofx-prepare");
  if (!owner) { message.textContent = "Atualize o mês para confirmar sua sessão."; return; }
  if (!file.size || file.size > 65536) { message.textContent = "Escolha um arquivo não vazio de até 64 KiB."; return; }
  message.textContent = "Lendo o extrato neste aparelho…";
  try {
    const [bytes] = await Promise.all([file.arrayBuffer(), import("/ofx.js"), import("/ofx-review.js")]);
    if (!current()) return;
    const {transactions, accountType} = await globalThis.ClaraOfx.parse(bytes);
    const card = accountType === "CREDIT_CARD";
    if (!current()) return;
    renderOfxReview(transactions, card, current, message, prepare);
  } catch (error) {
    if (!current()) return;
    const errors = {
      ENCODING: "Confira a codificação declarada do arquivo. Use UTF-8 ou Windows-1252.",
      DATE: "Confira as datas e o período do extrato.",
      FITID: "Falta um identificador único ou há identificadores repetidos.",
      CARD_ISSUER: "O cartão tem identificação parcial e o arquivo não informa o emissor nem a chave. Confira os lançamentos manualmente ou use um OFX com identificação do emissor.",
      AMOUNT: "O valor ou o sinal diverge do tipo de movimento. Confira os centavos.",
      DESCRIPTION: "Confira as descrições. Use até 120 caracteres sem aspas ou vírgulas.",
      CRYPTO: "Use o acesso privado HTTPS ou o endereço local do aplicativo."
    };
    message.textContent = Object.hasOwn(errors, error?.code) ? errors[error.code] :
      "Não foi possível ler todo o extrato. Confira a sessão e use um OFX de uma conta corrente ou de um cartão de crédito em reais.";
  }
});

function cancelCsvFileRead() {
  csvFileVersion++;
  csvFileReading = false;
}

function clearCsvPreview(message) {
  csvPreview = null;
  csvPreviewVersion++;
  byId("csv-list").replaceChildren();
  byId("csv-warning-choice").hidden = true;
  byId("csv-warning-accept").checked = false;
  byId("csv-apply").disabled = true;
  byId("csv-message").textContent = message;
}

function canonicalCsvAccount(value) {
  return typeof value === "string" && value.length === 36
    && /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/.test(value);
}

function csvAccountBody(body) {
  if (typeof body !== "string") return null;
  const lines = body.split("\n"), trailing = lines.at(-1) === "";
  if (trailing) lines.pop();
  const base = "id,date,description,amount_minor,kind";
  const linked = lines[0] === base + ",account_id";
  if ((!linked && lines[0] !== base) || lines.length < 2 || lines.length > 201) return null;
  let accountId = null;
  for (const line of lines.slice(1)) {
    const fields = line.split(",");
    if (fields.length !== (linked ? 6 : 5) || fields.some(field => !field || /[\x00-\x1f\x7f"]/.test(field))) return null;
    if (linked) {
      if (!canonicalCsvAccount(fields[5]) || (accountId !== null && accountId !== fields[5])) return null;
      accountId = fields[5];
    }
  }
  return {lines, trailing, linked, accountId, base};
}

function availableCsvAccount(id) {
  return canonicalCsvAccount(id) && Array.isArray(accounts)
    ? accounts.find(account => account.id === id && account.kind === "ACCOUNT" && account.currency === "BRL") || null : null;
}

function applyCsvAccount(body, accountId) {
  const parsed = csvAccountBody(body);
  if (!parsed || (accountId !== "" && !canonicalCsvAccount(accountId))) return null;
  const lines = [parsed.base + (accountId ? ",account_id" : "")];
  for (const line of parsed.lines.slice(1)) {
    const fields = line.split(",").slice(0, 5);
    if (accountId) fields.push(accountId);
    lines.push(fields.join(","));
  }
  const result = lines.join("\n") + (parsed.trailing ? "\n" : "");
  return new TextEncoder().encode(result).length <= 65536 ? result : null;
}

function refreshCsvAccounts() {
  const select = byId("csv-account");
  const previous = select.value || csvAccountBody(byId("csv-input").value)?.accountId;
  if (!Array.isArray(accounts)) {
    select.replaceChildren();
    select.value = "";
    select.disabled = true;
    return;
  }
  select.disabled = false;
  const option = (value, label) => {
    const node = document.createElement("option");
    node.value = value; node.textContent = label; return node;
  };
  const choices = (Array.isArray(accounts) ? accounts : []).filter(account => availableCsvAccount(account.id));
  select.replaceChildren(option("", "Sem vínculo"), ...choices.map(account => option(account.id, account.name)));
  select.value = choices.some(account => account.id === previous) ? previous : "";
}

byId("csv-account-apply").addEventListener("click", () => {
  const message = byId("csv-account-message"), input = byId("csv-input"), id = byId("csv-account").value;
  if (!ledgerOwnerToken || ledgerHasPendingOperation() || csvFileReading || byId("csv-preview").disabled) {
    message.textContent = "Finalize a operação pendente antes de alterar o lote."; return;
  }
  if (id && !availableCsvAccount(id)) { message.textContent = "Escolha uma conta disponível."; return; }
  const result = applyCsvAccount(input.value, id);
  if (result === null) { message.textContent = "Confira o CSV e a coluna de conta antes de aplicar."; return; }
  input.value = result;
  input.dispatchEvent(new Event("input", {bubbles:true}));
  message.textContent = id ? "Conta aplicada ao lote em edição. Confira a nova prévia." : "Lote sem vínculo. Confira a nova prévia.";
});

function resetCsvAccountSelection() {
  const parsed = csvAccountBody(byId("csv-input").value);
  byId("csv-account").value = parsed?.linked && availableCsvAccount(parsed.accountId) ? parsed.accountId : "";
  byId("csv-account-message").textContent = "";
}

byId("csv-account").addEventListener("change", () => {
  clearCsvPreview("Confira a seleção de conta antes da prévia.");
  byId("csv-account-message").textContent = "Use Aplicar conta ao lote para modificar o CSV.";
});

function invalidateCsvAttempt(message) {
  csvAttemptVersion++;
  if (byId("csv-input").value || byId("csv-message").textContent) clearCsvPreview(message);
}

// Only this tab knows the submitted form. Both a direct response and its receipt
// must settle the same attempt, and only once.
function settleLedgerForm(operation, status) {
  if (fieldEditRetained?.operation === operation) {
    if (status === "APPLIED") clearFieldEditRetained();
    else if (status === "CANCELED") fieldEditRetained.operation = null; // A rejected write is still available for review.
  }
  if (externalEntryNotice?.operation === operation) externalEntryNotice = null;
  if (resolvedEntryNotice?.operation === operation) resolvedEntryNotice = null;
  const attempt = pendingLedgerForm;
  if (attempt?.operation === operation) {
    pendingLedgerForm = null;
    if (status === "APPLIED") attempt.onApplied();
    if (attempt.formIdentity === balanceDraft && status !== "APPLIED") {
      byId("balance-message").textContent = "Tentativa encerrada. Confira o saldo e os dados antes de enviar novamente.";
      updateBalanceForm();
    }
  } else if (status === "APPLIED" && operation.startsWith("GOAL_CREATE:")) {
    goalCreateReady = false;
  } else if (status === "APPLIED" && operation.startsWith("CATEGORY_CREATE:")) {
    categoryCreateReady = false;
    byId("category-message").textContent = "Categoria anterior confirmada. Altere os dados antes de criar outra.";
  }
}

function resolvePendingForms(pending, status) {
  if (status === "CANCELED" && fieldEditRetained?.operation === pending) clearFieldEditRetained();
  settleLedgerForm(pending, status);
  // The next month read may fail or the month may be incomplete.
  setLedgerCancelTarget();
  updateEntryCancel();
  const result = !pending.startsWith("IMPORT:") ? "" : status === "APPLIED" ? "Importação anterior confirmada. "
    : status === "CANCELED" ? "Importação anterior cancelada. " : "Identificador usado por outra operação. ";
  invalidateCsvAttempt(result + "Confira uma nova prévia antes de importar.");
}

let pocketVersion = 0;
function resetPocket() {
  pocketVersion++;
  for (const name of ["create", "restore", "import", "clean", "remove", "disable"]) byId("pocket-" + name).onclick = null;
  for (const name of ["key", "repeat", "restore-key", "file"]) byId("pocket-" + name).value = "";
  byId("pocket-recovery").open = false;
  for (const name of ["tools", "new", "saved", "open", "disable"]) byId("pocket-" + name).hidden = true;
  byId("pocket-setup").disabled = false;
  byId("pocket-setup").hidden = false;
  byId("pocket-feedback").textContent = "";
}

document.addEventListener?.("visibilitychange", () => {
  if (!document.hidden) return;
  // Android may hide the page while a system file picker is open.
  if (byId("pocket-recovery").open && !byId("pocket-restore").disabled) {
    for (const name of ["key", "repeat", "restore-key"]) byId("pocket-" + name).value = "";
  } else resetPocket();
});
if (typeof window !== "undefined") window.addEventListener?.("pagehide", resetPocket);

byId("pocket-setup").addEventListener("click", async () => {
  resetPocket();
  const version = pocketVersion, session = sessionVersion, owner = ledgerOwnerToken;
  const current = () => version === pocketVersion && session === sessionVersion && owner === ledgerOwnerToken;
  const message = byId("pocket-feedback");
  byId("pocket-setup").disabled = true;
  message.textContent = "Preparando a tela de captura neste navegador…";
  try {
    if (!owner) throw new Error();
    await import("/pocket-panel.js");
    if (!current()) return;
    await globalThis.ClaraPocketPanel.start({
      owner, current, reset: resetPocket, fetchLedger, csrf, matchesCsvPreview,
      busy: () => ledgerHasPendingOperation() || csvFileReading || byId("csv-preview").disabled,
      staged: () => byId("csv-input").value,
      stage: body => {
        const input = byId("csv-input");
        input.value = body;
        input.dispatchEvent(new Event("input", {bubbles: true}));
        byId("csv-message").textContent = "Lote do aparelho preparado. Confira a prévia e confirme para gravar no diário.";
        byId("csv-heading").focus();
      }
    });
  } catch {
    if (current()) message.textContent = "Não foi possível preparar. Confira a conexão e a sessão. Se o worker estiver desatualizado, feche as abas da Clara, reabra após a atualização do navegador e tente novamente. O cofre foi preservado.";
  } finally {
    if (current()) byId("pocket-setup").disabled = false;
  }
});

function matchesCsvPreview(rows, body) {
  if (!Array.isArray(rows) || !rows.length || rows.length > 200) return false;
  const parsed = csvAccountBody(body);
  if (!parsed || parsed.lines.length !== rows.length + 1 || (parsed.linked && !availableCsvAccount(parsed.accountId))) return false;
  const lines = parsed.lines;
  const ids = new Set();
  return rows.every((row, index) => {
    if (!row || !["NEW", "REPEATED", "CONFLICT"].includes(row.state)
        || typeof row.possibleDuplicate !== "boolean" || (row.possibleDuplicate && row.state !== "NEW")
        || (row.state === "REPEATED" ? typeof row.matchesCurrent !== "boolean" : row.matchesCurrent !== undefined)
        || typeof row.id !== "string" || !/^[A-Za-z0-9_-]{1,80}$/.test(row.id) || ids.has(row.id)
        || typeof row.date !== "string" || !validBalanceDate(row.date)
        || typeof row.description !== "string" || !row.description || row.description.length > 120 || /[,"]/.test(row.description)
        || !Number.isSafeInteger(row.amountMinor) || row.amountMinor < 1 || row.amountMinor > 99999999999
        || typeof row.kind !== "string" || !Object.hasOwn(kinds, row.kind)
        || (parsed.linked ? row.accountId !== parsed.accountId : row.accountId != null)) return false;
    ids.add(row.id);
    return lines[index + 1] === [row.id, row.date, row.description, row.amountMinor, row.kind,
      ...(parsed.linked ? [row.accountId] : [])].join(",");
  });
}

async function canConfirmCsv(pending, body) {
  if (!pending) return true;
  const [action, id, digest] = pending.split(":");
  return action === "IMPORT" && digest === await ledgerCommitment(id, body);
}

byId("csv-input").addEventListener("input", () => {
  cancelCsvFileRead();
  resetCsvAccountSelection();
  clearCsvPreview(byId("csv-preview").disabled ? "Aguarde o resultado do lote anterior." : "Confira uma nova prévia antes de importar.");
});
byId("csv-file").addEventListener("change", async () => {
  const picker = byId("csv-file"), file = picker.files[0];
  picker.value = "";
  cancelCsvFileRead();
  if (!file) return;
  clearCsvPreview("Confira uma nova prévia antes de importar.");
  const input = byId("csv-input");
  if (input.value && !window.confirm("Substituir o conteúdo CSV atual pelo arquivo escolhido?")) return;
  const session = sessionVersion, owner = ledgerOwnerToken, version = csvFileVersion, original = input.value;
  const current = () => session === sessionVersion && owner === ledgerOwnerToken
    && version === csvFileVersion && input.value === original;
  csvFileReading = true;
  byId("csv-message").textContent = "Lendo o arquivo localmente…";
  try {
    if (file.size > 65536) throw new Error();
    const bytes = await file.arrayBuffer();
    if (!current()) return;
    if (bytes.byteLength > 65536) throw new Error();
    const text = new TextDecoder("utf-8", {fatal: true}).decode(bytes).replace(/\r\n/g, "\n");
    if (text.includes("\r")) throw new Error();
    input.value = text;
    resetCsvAccountSelection();
    clearCsvPreview("Arquivo lido localmente. Confira o conteúdo e solicite uma prévia.");
  } catch (error) {
    if (current()) clearCsvPreview("Não foi possível carregar o arquivo. Verifique UTF-8, tamanho e quebras de linha.");
  } finally {
    if (version === csvFileVersion) csvFileReading = false;
  }
});
byId("csv-preview").addEventListener("click", async () => {
  if (byId("csv-preview").disabled) return;
  if (csvFileReading) { byId("csv-message").textContent = "Aguarde a leitura do arquivo local."; return; }
  const selection = csvAccountBody(byId("csv-input").value);
  if (selection?.linked && !availableCsvAccount(selection.accountId)) {
    clearCsvPreview("A conta não está disponível. Aguarde a atualização das contas ou confira o lote.");
    return;
  }
  if (selection && (selection.accountId || "") !== byId("csv-account").value) {
    clearCsvPreview("Confira a conta escolhida. Aplique ao lote ou restaure a seleção original antes de conferir a prévia.");
    return;
  }
  clearCsvPreview("Validando prévia…");
  const session = sessionVersion, owner = ledgerOwnerToken, body = byId("csv-input").value, version = csvPreviewVersion;
  const current = () => session === sessionVersion && owner === ledgerOwnerToken
    && version === csvPreviewVersion && body === byId("csv-input").value;
  try {
    const key = "gastos-ledger-operation:" + owner;
    const pending = localStorage.getItem(key);
    const headers = {...await csrf(), "Content-Type": "text/csv", "X-Clara-Pocket": "3"};
    if (!current()) return;
    const response = await fetchLedger("/api/manual-csv/preview", {method: "POST", headers, body, cache: "no-store"});
    if (!current()) return;
    if (response.status === 401) { showLogin(); return; }
    if (!response.ok) throw new Error("Arquivo inválido ou prévia indisponível. Confira formato, limites e sessão.");
    const rows = await response.json();
    if (!current()) return;
    if (!matchesCsvPreview(rows, body)) throw new Error("A prévia não corresponde ao conteúdo enviado. Confira novamente.");
    const canConfirm = await canConfirmCsv(pending, body);
    if (!current()) return;
    const destination = selection?.linked ? availableCsvAccount(selection.accountId) : null;
    if (selection?.linked && !destination) throw new Error("A conta não está disponível. Atualize o mês e confira o lote.");
    if (ledgerRefreshRequired || ledgerExternalResolved || pending !== localStorage.getItem(key)) {
      throw new Error("A operação mudou. Atualize o mês e confira uma nova prévia.");
    }
    const items = rows.map((row, index) => {
      const item = document.createElement("li");
      const state = row.state === "NEW" ? "novo" : row.state === "CONFLICT" ? "conflito"
        : row.matchesCurrent ? "já importado" : "já importado · lançamento alterado no diário";
      item.textContent = `${row.id} · ${row.date} · ${row.description} · ${formatCents(row.amountMinor)} · ${kinds[row.kind]} · ${state}`;
      if (row.accountId) {
        item.textContent += row.state === "NEW"
          ? " · Conta a atribuir: " + destination.name
          : " · Vínculo existente preservado";
      }
      if (row.possibleDuplicate) {
        item.textContent += " · Possível duplicata";
        if (!pending) {
          const remove = document.createElement("button");
          remove.textContent = "Retirar do CSV";
          remove.type = "button";
          remove.className = "text-button";
          remove.setAttribute("aria-label", "Retirar do CSV: " + row.id);
          remove.addEventListener("click", () => {
            if (!current() || ledgerHasPendingOperation() || byId("csv-preview").disabled || ledgerRefreshRequired || ledgerExternalResolved) return;
            const lines = body.split("\n");
            lines.splice(index + 1, 1);
            byId("csv-input").value = lines.join("\n");
            resetCsvAccountSelection();
            cancelCsvFileRead();
            clearCsvPreview("Linha retirada do CSV. Confira uma nova prévia antes de importar.");
            byId("csv-input").focus();
          });
          item.append(remove);
        }
      }
      return item;
    });
    byId("csv-list").replaceChildren(...items);
    if (rows.some((row) => row.state === "CONFLICT")) {
      const card = rows.some(row => row.state === "CONFLICT" && /^ofx_card_[a-f0-9]{32}(?:_[a-f0-9]{32})?$/.test(row.id));
      byId("csv-message").textContent = card
        ? "Confira o cartão e o histórico antes de importar. O movimento pode ter sido importado sem identificação do emissor, alterado ou excluído. Deixe de fora as linhas em conflito."
        : "Há IDs com dados divergentes ou lançamentos excluídos. Corrija antes de importar.";
      return;
    }
    if (!canConfirm) { byId("csv-message").textContent = "Há uma operação pendente. Atualize o mês ou retome o conteúdo original antes de importar."; return; }
    const duplicates = rows.some(row => row.possibleDuplicate);
    const requiresAcknowledgement = duplicates && !pending;
    csvPreview = {body, pending, requiresAcknowledgement};
    byId("csv-warning-choice").hidden = !requiresAcknowledgement;
    byId("csv-apply").disabled = requiresAcknowledgement;
    byId("csv-message").textContent = duplicates
      ? pending ? "Retome o mesmo lote já enviado. As possíveis duplicatas são avisos; os IDs serão revalidados."
        : "Confira as possíveis duplicatas: data, valor e tipo coincidem com outro lançamento. Retire linhas ou autorize manter todas."
      : "Confira todas as linhas. A confirmação revalida IDs. A prévia pode indicar possíveis duplicatas por data, valor e tipo.";
  } catch (error) { if (current()) byId("csv-message").textContent = error.message || "Prévia indisponível."; }
});
byId("csv-warning-accept").addEventListener("change", () => {
  if (!csvPreview?.requiresAcknowledgement || csvPreview.body !== byId("csv-input").value) return;
  byId("csv-apply").disabled = !byId("csv-warning-accept").checked;
});
byId("csv-apply").addEventListener("click", async () => {
  if (!csvPreview || csvPreview.body !== byId("csv-input").value || byId("csv-apply").disabled
      || (csvPreview.requiresAcknowledgement && !byId("csv-warning-accept").checked)) return;
  const accountColumn = csvAccountBody(csvPreview.body);
  if (!accountColumn || (accountColumn.linked && !availableCsvAccount(accountColumn.accountId))) {
    clearCsvPreview("A conta não está disponível. Atualize a lista e confira uma nova prévia."); return;
  }
  const {body, pending} = csvPreview;
  clearCsvPreview("Confirmando importação…");
  const session = sessionVersion, version = csvPreviewVersion, attempt = csvAttemptVersion;
  byId("csv-preview").disabled = true;
  const message = byId("csv-message");
  const validatePending = current => {
    if (attempt !== csvAttemptVersion || pending !== current || ledgerRefreshRequired || ledgerExternalResolved) {
      throw new Error("A operação mudou. Atualize o mês e confira uma nova prévia.");
    }
  };
  let success = false, rejected = false;
  try {
    success = await writeLedgerOperation("IMPORT", body, {onRejected() { rejected = true; }, validatePending});
    if (session !== sessionVersion || attempt !== csvAttemptVersion) return;
    const edited = version !== csvPreviewVersion || body !== byId("csv-input").value;
    if (success) message.textContent = edited ? "Lote anterior confirmado. Confira a prévia do novo conteúdo."
      : "Importação confirmada. Atualize a prévia para conferir reimportações.";
    else if (rejected) message.textContent = edited ? "Lote anterior rejeitado. Confira a prévia do novo conteúdo."
      : "Importação rejeitada. Confira os dados e solicite uma nova prévia.";
    else message.textContent = "Resultado do lote anterior não confirmado. Atualize o mês ou repita a prévia com o mesmo conteúdo.";
  } catch (error) {
    if (session === sessionVersion && attempt === csvAttemptVersion) message.textContent = error.message || "Não foi possível confirmar a importação.";
  } finally {
    if (session === sessionVersion) byId("csv-preview").disabled = false;
  }
  if (success || rejected) await loadMonth();
});

byId("month").value = localDate().slice(0, 7);
setEntryDate();
byId("more-sections").addEventListener("click", event => {
  if (event.target.closest("a")) byId("more-sections").open = false;
});
byId("more-sections").addEventListener("keydown", event => {
  if (event.key === "Escape" && byId("more-sections").open) {
    byId("more-sections").open = false;
    byId("section-toggle").focus();
  }
});
function loadSelectedMonth() {
  monthChoiceVersion++;
  return loadMonth();
}
byId("month").addEventListener("input", () => {
  monthChoiceVersion++;
  clearMonth("Mês alterado. Confirme a seleção ou escolha “Atualizar mês”.");
});
byId("month").addEventListener("change", loadSelectedMonth);
byId("composition-link").addEventListener("click", () => { byId("expense-composition").open = true; });
byId("refresh-month").addEventListener("click", loadSelectedMonth);
byId("current-month").addEventListener("click", () => {
  byId("month").value = localDate().slice(0, 7);
  return loadSelectedMonth();
});
byId("previous-month").addEventListener("click", () => moveMonth(-1));
byId("next-month").addEventListener("click", () => moveMonth(1));
byId("search-transactions").addEventListener("input", applyTransactionFilters);
byId("filter-kind").addEventListener("change", applyTransactionFilters);
byId("filter-account").addEventListener("change", applyTransactionFilters);
byId("filter-category").addEventListener("change", applyTransactionFilters);
byId("clear-filters").addEventListener("click", clearTransactionFilters);
loadMonth();

function clearGoals(message, {preserveFocus = true} = {}) {
  const focused = document.activeElement;
  const triggerFocused = preserveFocus && focused && byId("goal-list").contains(focused) && focused.hasAttribute("data-goal-history-id");
  clearGoalHistory({preserveFocus});
  goalVersion++; byId("goal-list").replaceChildren(); byId("goal-status").textContent = message;
  if (triggerFocused) byId("goal-heading").focus();
}
function goalCents(raw, allowZero) {
  const match = /^(0|[1-9]\d*)(?:[,.](\d{1,2}))?$/.exec(raw.trim());
  if (!match) throw new Error("Informe valores em reais com até duas casas decimais.");
  const cents = BigInt(match[1]) * 100n + BigInt((match[2] || "").padEnd(2, "0"));
  if ((!allowZero && cents === 0n) || cents > 9223372036854775807n) throw new Error("Valor fora do intervalo permitido.");
  return cents.toString();
}
function goalValue(value) { const n = BigInt(value); return `${n / 100n},${String(n % 100n).padStart(2, "0")}`; }
function goalPayload(action, archived) {
  const name = byId("goal-name").value.trim(), targetMinor = goalCents(byId("goal-target").value, false);
  if (!name || name.length > 120) throw new Error("Informe o nome da meta.");
  const deadline = byId("goal-deadline"), progressDate = byId("goal-progress-date");
  if (deadline.validity?.badInput || progressDate.validity?.badInput) {
    throw new Error("Complete as datas da meta ou deixe os campos opcionais vazios.");
  }
  const raw = byId("goal-progress").value.trim(), date = progressDate.value;
  if (!!raw !== !!date) throw new Error("Informe valor e data do progresso, ou deixe ambos vazios.");
  const body = {action, name, targetMinor, deadline: deadline.value || null, progressMinor: raw ? goalCents(raw, true) : null, progressDate: date || null, archived};
  if (action === "GOAL_UPDATE") { body.goalId = editingGoal.id; body.revision = editingGoal.revision; }
  return body;
}
async function loadGoals(recovery = false) {
  clearGoalHistory();
  const version = ++goalVersion, session = sessionVersion, owner = ledgerOwnerToken;
  const pending = recovery && owner ? localStorage.getItem(`gastos-ledger-operation:${owner}`) : null;
  if (!owner || (ledgerHasPendingOperation() && !(pending && pending.startsWith("GOAL_UPDATE:")))) return;
  const valid = () => version === goalVersion && session === sessionVersion && owner === ledgerOwnerToken && (pending ? localStorage.getItem(`gastos-ledger-operation:${owner}`) === pending : !ledgerHasPendingOperation());
  try {
    const response = await fetchLedger("/api/goals", {cache:"no-store"});
    if (!valid()) return;
    if (response.status === 401) { showLogin(); return; }
    if (!response.ok) throw new Error("Metas indisponíveis.");
    const goals = await response.json();
    if (!valid()) return;
    if (!Array.isArray(goals) || goals.some(g => typeof g.id !== "string" || typeof g.name !== "string" || g.currency !== "BRL" || !/^[1-9]\d{0,18}$/.test(g.targetMinor) || !/^\d+$/.test(g.revision) || (g.progressMinor !== null && !/^\d+$/.test(g.progressMinor)))) throw new Error("Resposta de metas inválida.");
    const focused = document.activeElement;
    const focusedHistoryId = focused && byId("goal-list").contains(focused) ? focused.getAttribute("data-goal-history-id") : null;
    let replacementTrigger = null;
    const rows = goals.map(g => {
      const row = document.createElement("li"), label = document.createElement("span"), edit = document.createElement("button");
      label.textContent = `${g.name} · alvo ${formatBigCents(BigInt(g.targetMinor))} · ${g.progressMinor === null ? "progresso desconhecido" : `progresso manual ${formatBigCents(BigInt(g.progressMinor))} em ${g.progressDate}`} · ${g.deadline ? `prazo ${g.deadline}` : "sem prazo"} · ${g.archived ? "arquivada" : "ativa"}`;
      edit.type = "button"; edit.textContent = "Editar"; edit.setAttribute("aria-label", `Editar meta ${g.name}`);
      edit.addEventListener("click", () => { if (editingGoal || goalFields.some(id => byId(id).value.trim() || byId(id).validity?.badInput)) { byId("goal-status").textContent = "Conclua a edição em andamento ou limpe o formulário antes de editar outra meta."; return; } editingGoal = g; byId("goal-name").value = g.name; byId("goal-target").value = goalValue(g.targetMinor); byId("goal-deadline").value = g.deadline || ""; byId("goal-progress").value = g.progressMinor === null ? "" : goalValue(g.progressMinor); byId("goal-progress-date").value = g.progressDate || ""; byId("goal-submit").textContent = "Salvar meta"; byId("goal-cancel-edit").hidden = false; byId("goal-name").focus(); });
      const archive = document.createElement("button"); archive.type = "button"; archive.textContent = g.archived ? "Reativar" : "Arquivar"; archive.setAttribute("aria-label", `${archive.textContent} meta ${g.name}`);
      archive.addEventListener("click", () => { if (editingGoal) { byId("goal-status").textContent = "Conclua ou cancele a edição em andamento."; return; } return saveGoal({action:"GOAL_UPDATE", goalId:g.id, revision:g.revision, name:g.name, targetMinor:g.targetMinor, deadline:g.deadline, progressMinor:g.progressMinor, progressDate:g.progressDate, archived:!g.archived}); });
      const history = document.createElement("button"); history.type = "button"; history.textContent = "Ver histórico"; history.setAttribute("aria-label", `Ver histórico da meta ${g.name}`);
      history.setAttribute("data-goal-history-id", g.id);
      if (g.id === focusedHistoryId) replacementTrigger = history;
      history.addEventListener("click", () => {
        if (goalHistoryBlocked()) { byId("goal-status").textContent = "Histórico indisponível enquanto houver operação não confirmada detectada neste navegador."; return; }
        goalHistoryId = g.id; goalHistoryTrigger = history; goalHistoryCursors = []; goalHistoryBefore = null;
        return loadGoalHistory(true);
      });
      row.append(label, edit, archive, history); return row;
    });
    // A history can have been opened while the goals request was in flight.
    if (goalHistoryId !== null) clearGoalHistory();
    byId("goal-list").replaceChildren(...rows);
    if (focusedHistoryId != null) (replacementTrigger || byId("goal-heading")).focus();
    const status = byId("goal-status");
    if (pending) status.textContent = "Valores não confirmados. Para reenviar, escolha a meta e informe exatamente os dados anteriores ou cancele a operação pendente.";
    else if (goalNotice) status.textContent = goalNotice;
    else if (!goalCreateReady) status.textContent = "Meta anterior confirmada. Altere os dados antes de registrar outra.";
    else status.textContent = goals.length ? "Valores informados manualmente." : "Nenhuma meta manual cadastrada.";
  } catch (error) { if (version === goalVersion && session === sessionVersion) clearGoals(error.message || "Metas indisponíveis."); }
}
function applyGoalConfirmation(edit, payload, fields) {
  if (edit !== editingGoal) return;
  const creating = payload.action === "GOAL_CREATE";
  if (!creating && (!edit || edit.id !== payload.goalId || edit.revision !== payload.revision)) return;
  let unchanged = false;
  try {
    unchanged = JSON.stringify(goalPayload(payload.action, payload.archived)) === JSON.stringify(payload);
  } catch {
    // An incomplete field also belongs to the next draft.
  }
  if (creating) {
    confirmedGoalCreation = JSON.stringify(payload);
    goalCreateReady = !unchanged;
  } else if (unchanged && fields === inputSnapshot(goalFields)) {
    clearGoalForm();
  } else {
    // The confirmed update increments exactly once. Never adopt a later edit from the list.
    editingGoal = {...edit, revision: String(BigInt(payload.revision) + 1n)};
  }
}

function clearGoalForm() {
  editingGoal = null;
  goalNotice = "";
  byId("goal-form").reset();
  byId("goal-submit").textContent = "Adicionar meta";
}

async function saveGoal(payload) {
  const session = sessionVersion, owner = ledgerOwnerToken;
  const edit = editingGoal;
  const fields = inputSnapshot(goalFields);
  let rejected = false;
  goalNotice = "";
  clearGoals("Confirmando meta…");
  try {
    const success = await writeLedgerOperation(payload.action, payload, {
      onApplied() { applyGoalConfirmation(edit, payload, fields); },
      onRejected() { rejected = true; }
    });
    if (session !== sessionVersion || owner !== ledgerOwnerToken) return;
    if (!success && !rejected) {
      byId("goal-status").textContent = "Resultado não confirmado. Atualize o mês ou cancele a operação pendente.";
      return;
    }
    if (rejected) {
      goalNotice = "Alteração rejeitada. O formulário foi mantido. Confira os dados atuais antes de tentar novamente.";
      byId("goal-status").textContent = goalNotice;
    }
    await loadMonth();
  } catch (error) {
    if (session === sessionVersion && owner === ledgerOwnerToken) {
      byId("goal-status").textContent = error.message || "Meta não confirmada.";
    }
  }
}
for (const id of goalFields) {
  byId(id).addEventListener("input", () => { goalCreateReady = true; goalNotice = ""; });
  byId(id).addEventListener("change", () => { goalCreateReady = true; goalNotice = ""; });
}
byId("goal-cancel-edit").addEventListener("click", clearGoalForm);
byId("goal-form").addEventListener("submit", async event => {
  event.preventDefault();
  try {
    const payload = goalPayload(editingGoal ? "GOAL_UPDATE" : "GOAL_CREATE", editingGoal ? editingGoal.archived : false);
    if (!editingGoal && (!goalCreateReady || JSON.stringify(payload) === confirmedGoalCreation)) {
      throw new Error("Altere os dados antes de adicionar outra meta.");
    }
    await saveGoal(payload);
  } catch (error) { byId("goal-status").textContent = error.message; }
});

function clearGoalHistory({returnToTrigger = false, preserveFocus = true} = {}) {
  const panel = byId("goal-history"), trigger = goalHistoryTrigger;
  const hadFocus = !panel.hidden && document.activeElement && panel.contains(document.activeElement);
  goalHistoryVersion++; goalHistoryId = null; goalHistoryCursors = []; goalHistoryBefore = null; goalHistoryNext = null;
  goalHistoryTrigger = null;
  const wasOpen = !panel.hidden;
  panel.hidden = true; byId("goal-history-list").replaceChildren(); byId("goal-history-status").textContent = "";
  byId("goal-history-prev").disabled = true; byId("goal-history-next").disabled = true;
  if (wasOpen && returnToTrigger && trigger?.isConnected && byId("goal-list").contains(trigger)) trigger.focus();
  else if (wasOpen && preserveFocus && (returnToTrigger || hadFocus)) byId("goal-heading").focus();
}
async function loadGoalHistory(focusHeading = false) {
  const version = ++goalHistoryVersion, session = sessionVersion, owner = ledgerOwnerToken, id = goalHistoryId, before = goalHistoryBefore;
  if (!owner || !id || goalHistoryBlocked()) { clearGoalHistory(); return; }
  const valid = () => version === goalHistoryVersion && session === sessionVersion && owner === ledgerOwnerToken && id === goalHistoryId && before === goalHistoryBefore && !goalHistoryBlocked();
  byId("goal-history").hidden = false; byId("goal-history-list").replaceChildren(); byId("goal-history-status").textContent = "Carregando histórico…";
  if (focusHeading) byId("goal-history-heading").focus();
  byId("goal-history-prev").disabled = true; byId("goal-history-next").disabled = true;
  try {
    const response = await fetchLedger(`/api/goals/${encodeURIComponent(id)}/history${before === null ? "" : `?before=${encodeURIComponent(before)}`}`, {cache:"no-store"});
    if (!valid()) return;
    if (response.status === 401) { showLogin(); return; }
    if (!response.ok) throw new Error("Histórico indisponível. Tente novamente.");
    const page = await response.json(); if (!valid()) return;
    if (!Array.isArray(page.items) || page.items.length > 20 || (page.nextBefore !== null && (typeof page.nextBefore !== "string" || !/^(0|[1-9]\d{0,18})$/.test(page.nextBefore)))) throw new Error("Resposta de histórico inválida.");
    const rows = page.items.map(item => {
      if (typeof item.name !== "string" || item.currency !== "BRL" || !/^(0|[1-9]\d{0,18})$/.test(item.revision) || !/^[1-9]\d{0,18}$/.test(item.targetMinor) || (item.progressMinor !== null && !/^(0|[1-9]\d{0,18})$/.test(item.progressMinor)) || typeof item.archived !== "boolean" || typeof item.recordedAt !== "string" || !/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d+)?Z$/.test(item.recordedAt) || (item.deadline !== null && !/^\d{4}-\d{2}-\d{2}$/.test(item.deadline)) || (item.progressDate !== null && !/^\d{4}-\d{2}-\d{2}$/.test(item.progressDate)) || ((item.progressMinor === null) !== (item.progressDate === null))) throw new Error("Resposta de histórico inválida.");
      const row = document.createElement("li");
      row.textContent = `Revisão ${item.revision} · registrada ${item.recordedAt} (UTC) · ${item.name} · alvo ${formatBigCents(BigInt(item.targetMinor))} · ${item.progressMinor === null ? "progresso desconhecido" : `progresso manual ${formatBigCents(BigInt(item.progressMinor))} em ${item.progressDate}`} · ${item.deadline === null ? "sem prazo" : `prazo ${item.deadline}`} · ${item.archived ? "arquivada" : "ativa"}`;
      return row;
    });
    byId("goal-history-list").replaceChildren(...rows); goalHistoryNext = page.nextBefore;
    byId("goal-history-status").textContent = rows.length ? "Revisões apresentadas da mais recente para a mais antiga." : "Nenhuma revisão nesta página.";
    byId("goal-history-prev").disabled = goalHistoryCursors.length === 0; byId("goal-history-next").disabled = goalHistoryNext === null;
  } catch (error) { if (valid()) { byId("goal-history-list").replaceChildren(); byId("goal-history-status").textContent = error.message || "Histórico indisponível."; } }
}
byId("goal-history-next").addEventListener("click", () => { if (goalHistoryNext === null) return; goalHistoryCursors.push(goalHistoryBefore); goalHistoryBefore = goalHistoryNext; loadGoalHistory(true); });
byId("goal-history-prev").addEventListener("click", () => { if (!goalHistoryCursors.length) return; goalHistoryBefore = goalHistoryCursors.pop(); loadGoalHistory(true); });
byId("goal-history-close").addEventListener("click", () => clearGoalHistory({returnToTrigger: true}));

function goalHistoryBlocked() {
  if (goalHistoryWrites || ledgerHasPendingOperation() || pendingLedgerMutations.size || pendingBudgetMutations.size || budgetOutcomeUnknown || pendingAccountMutations.size || pendingCategoryMutations.size || categoryOutcomeUnknown || pendingParents.size || pendingCategoryAssignments.size || pendingAccountAssignments.size || uncertainParents.size || uncertainCategories.size || uncertainAccounts.size || recurrenceWriting || recurrencePendingCreate || recurrenceOutcomeUnknown) return true;
  try {
    for (const prefix of ["gastos-finance-operation", "gastos-installment-pending", "gastos-installment-link"]) {
      if (ledgerOwnerToken && localStorage.getItem(`${prefix}:${ledgerOwnerToken}`)) return true;
    }
    return false;
  } catch (error) { return true; }
}
function guardGoalHistory(write) {
  return async (...args) => {
    goalHistoryWrites++; clearGoalHistory();
    try { return await write(...args); } finally { goalHistoryWrites--; }
  };
}
writeLedgerOperation = guardGoalHistory(writeLedgerOperation);
changeCategory = guardGoalHistory(changeCategory);
writeRecurrence = guardGoalHistory(writeRecurrence);
writeFinance = guardGoalHistory(writeFinance);
writeInstallment = guardGoalHistory(writeInstallment);
writeInstallmentLink = guardGoalHistory(writeInstallmentLink);
saveBudget = guardGoalHistory(saveBudget);
if (typeof window !== "undefined" && typeof window.addEventListener === "function") window.addEventListener("storage", event => {
  if (ledgerOwnerToken && typeof event.key === "string" && ["gastos-finance-operation", "gastos-installment-pending", "gastos-installment-link"].some(prefix => event.key === `${prefix}:${ledgerOwnerToken}`)) clearGoalHistory();
});

byId("budget-recovery-form").addEventListener("submit", async event => {
  event.preventDefault();
  const session = sessionVersion, owner = ledgerOwnerToken;
  try {
    const pending = localStorage.getItem(`gastos-ledger-operation:${owner}`);
    if (!pending || !/^BUDGET_SET:[0-9a-f-]{36}:[0-9a-f]{96}:[0-9]{4}-[0-9]{2}:[0-9a-f-]{36}:(?:n|[0-9]+)$/.test(pending)) throw new Error("Atualize o mês para conferir a operação.");
    const parts = pending.split(":"), action = byId("budget-recovery-action").value, raw = byId("budget-recovery-amount").value;
    const amountMinor = action === "remove" ? null : parseBalance(raw);
    if (amountMinor !== null && amountMinor < 0) throw new Error("Informe um limite igual ou maior que zero.");
    const revision = parts[5] === "n" ? null : Number(parts[5]);
    if (revision !== null && (!Number.isSafeInteger(revision) || revision < 0)) throw new Error("Revisão indisponível; cancele a operação.");
    const ok = await writeLedgerOperation("BUDGET_SET", {month:parts[3], categoryId:parts[4], amountMinor, revision});
    if (session !== sessionVersion || owner !== ledgerOwnerToken) return;
    if (ok) { byId("budget-recovery-message").textContent = "Operação confirmada."; await loadMonth(); }
    else byId("budget-recovery-message").textContent = "Resultado não confirmado. Atualize ou cancele a operação.";
  } catch (error) { if (session === sessionVersion && owner === ledgerOwnerToken) byId("budget-recovery-message").textContent = error.message || "Operação não confirmada."; }
});

async function loadBudgetReservation() {
  const session = sessionVersion, owner = ledgerOwnerToken;
  let pending; try { pending = localStorage.getItem(`gastos-ledger-operation:${owner}`); } catch (error) { return; }
  if (!pending || !pending.startsWith("BUDGET_SET:")) return;
  const parts = pending.split(":"), raw = byId("budget-recovery-amount").value, selected = byId("budget-recovery-action").value;
  try {
    const response = await fetchLedger(`/api/ledger-operations/${encodeURIComponent(parts[1])}/budget-reservation`, {cache:"no-store"});
    if (session !== sessionVersion || owner !== ledgerOwnerToken || localStorage.getItem(`gastos-ledger-operation:${owner}`) !== pending) return;
    if (response.status === 401) { showLogin(); return; }
    if (response.status === 404) { byId("budget-recovery-message").textContent = "Reserva ainda não encontrada. Tente carregar novamente ou cancele a operação."; return; }
    if (!response.ok) throw new Error("Rascunho indisponível.");
    const body = await response.json();
    if (session !== sessionVersion || owner !== ledgerOwnerToken || localStorage.getItem(`gastos-ledger-operation:${owner}`) !== pending) return;
    if (body.month !== parts[3] || body.categoryId !== parts[4] || String(body.revision === null ? "n" : body.revision) !== parts[5] || (body.amountMinor !== null && (!Number.isSafeInteger(body.amountMinor) || body.amountMinor < 0 || body.amountMinor > 99999999999))) throw new Error("Rascunho incompatível; preserve ou cancele a operação.");
    if (byId("budget-recovery-amount").value === raw && byId("budget-recovery-action").value === selected && raw === "" && !budgetRecoveryDirty) {
      byId("budget-recovery-action").value = body.amountMinor === null ? "remove" : "set";
      byId("budget-recovery-amount").value = body.amountMinor === null ? "" : balanceInput(body.amountMinor);
      byId("budget-recovery-message").textContent = "Rascunho recuperado do servidor. Confira e reenvie ou cancele.";
    } else byId("budget-recovery-message").textContent = "Campos preservados. Confira-os antes de reenviar.";
  } catch (error) { if (session === sessionVersion && owner === ledgerOwnerToken) byId("budget-recovery-message").textContent = error.message || "Rascunho indisponível."; }
}
byId("budget-recovery-load").addEventListener("click", loadBudgetReservation);

for (const id of ["budget-recovery-amount", "budget-recovery-action"]) {
  byId(id).addEventListener("input", () => { budgetRecoveryDirty = true; });
  byId(id).addEventListener("change", () => { budgetRecoveryDirty = true; });
}

for (const id of ["category-name", "category-parent"]) {
  const changed = () => {
    if (id === "category-parent") interruptedCategoryParent = "";
    categoryCreateReady = true;
  };
  byId(id).addEventListener("input", changed);
  byId(id).addEventListener("change", changed);
}

function applyCategoryCreation(payload, submittedName) {
  const name = byId("category-name");
  const parent = byId("category-parent").value || interruptedCategoryParent || null;
  const same = name.value === submittedName && submittedName.trim() === payload.name && parent === payload.parentId;
  categoryCreateReady = !same;
  if (same) name.value = "";
  byId("category-message").textContent = same
    ? "Categoria confirmada. Altere os dados antes de criar outra."
    : "Categoria anterior confirmada. O novo rascunho foi mantido.";
}

async function writeCategory(payload) {
  const session=sessionVersion, operation=Symbol("category durable mutation");
  pendingCategoryMutations.add(operation);
  categoryVersion++; categories=null; byId("category-list").replaceChildren(); markCategoryReportUncertain();
  try {
    const submittedName = payload === categoryRecoveryPayload ? payload.name : byId("category-name").value;
    const onApplied = payload.action === "CATEGORY_CREATE" ? () => applyCategoryCreation(payload, submittedName) : null;
    const ok = await writeLedgerOperation(payload.action, payload, {onApplied, formIdentity: byId("category-form")});
    if(session!==sessionVersion)return;
    pendingCategoryMutations.delete(operation); categoryVersion++;
    if(!ok){byId("category-message").textContent=byId("form-message").textContent.startsWith("Operação rejeitada.") ? "Categoria rejeitada. Confira os dados e atualize o mês." : "Resultado não confirmado. Atualize o mês ou cancele a operação pendente.";return;}
    await loadMonth();
  } catch(error){if(session===sessionVersion){pendingCategoryMutations.delete(operation);categoryVersion++;byId("category-message").textContent=error.message||"Categoria não confirmada.";}}
}
async function loadCategoryReservation() {
  const session=sessionVersion,owner=ledgerOwnerToken; let pending;
  try{pending=localStorage.getItem(`gastos-ledger-operation:${owner}`);}catch(error){return;}
  if(!pending || !/^CATEGORY_(CREATE|RENAME|DELETE|PARENT):[0-9a-f-]{36}:[0-9a-f]{96}$/.test(pending))return;
  categoryRecoveryPayload=null; byId("category-recovery-retry").disabled=true; byId("category-recovery-details").textContent="";
  try {
    const response=await fetchLedger(`/api/ledger-operations/${encodeURIComponent(pending.split(":")[1])}/category-reservation`,{cache:"no-store"});
    if(session!==sessionVersion || owner!==ledgerOwnerToken || localStorage.getItem(`gastos-ledger-operation:${owner}`)!==pending)return;
    if(response.status===401){showLogin();return;}
    if (response.status === 404) {
      categoryRecoveryPayload = null;
      byId("category-recovery-retry").disabled = true;
      byId("category-recovery-status").textContent = "Reserva ainda não encontrada. Tente carregar o rascunho novamente. "
        + "Para começar de novo, use “Cancelar operação não confirmada” e aguarde a confirmação do cancelamento.";
      return;
    }
    if(!response.ok)throw new Error("Rascunho indisponível.");
    const body=await response.json();
    if(session!==sessionVersion || owner!==ledgerOwnerToken || localStorage.getItem(`gastos-ledger-operation:${owner}`)!==pending)return;
    if(body.action!==pending.split(":")[0] || !["CATEGORY_CREATE","CATEGORY_RENAME","CATEGORY_DELETE","CATEGORY_PARENT"].includes(body.action) || (body.revision!==null && (!Number.isSafeInteger(body.revision) || body.revision<0)) || (body.name!==null && typeof body.name!=="string") || (body.categoryId!==null && typeof body.categoryId!=="string") || (body.parentId!==null && typeof body.parentId!=="string"))throw new Error("Rascunho inválido.");
    categoryRecoveryPayload={action:body.action,categoryId:body.categoryId,revision:body.revision,name:body.name,parentId:body.parentId};
    const labels={CATEGORY_CREATE:"Criar categoria",CATEGORY_RENAME:"Renomear categoria",CATEGORY_DELETE:"Excluir categoria",CATEGORY_PARENT:"Alterar categoria principal"};
    byId("category-recovery-details").textContent=`${labels[body.action]} · categoria ${body.categoryId||"nova"} · nome ${body.name||"não alterado"} · categoria principal ${body.parentId||"nenhuma"} · revisão ${body.revision===null?"inicial":body.revision}`;
    byId("category-recovery-status").textContent="Rascunho recuperado; confira os dados e reenvie ou cancele.";byId("category-recovery-retry").disabled=false;
  } catch(error){if(session===sessionVersion && owner===ledgerOwnerToken)byId("category-recovery-status").textContent=error.message||"Rascunho indisponível.";}
}
byId("category-recovery-load").addEventListener("click",loadCategoryReservation);
byId("category-recovery-retry").addEventListener("click",async()=>{if(categoryRecoveryPayload)await writeCategory(categoryRecoveryPayload);});

// Atalhos móveis preservam os campos existentes e o histórico de navegação.
(() => {
if (typeof document.addEventListener !== "function") return;
const mobileNav = byId("mobile-nav");
const appView = byId("app-view");
function updateMobileEditing() {
  const active = document.activeElement;
  const editing = !!active && (active.matches("input, select, textarea, [contenteditable=true]") ||
    !!document.querySelector("dialog[open]"));
  appView.classList.toggle("mobile-nav-editing", editing);
}
document.addEventListener("focusin", updateMobileEditing);
document.addEventListener("focusout", () => setTimeout(updateMobileEditing, 0));
new MutationObserver(updateMobileEditing).observe(byId("field-edit-dialog"), {attributes:true, attributeFilter:["open"]});
mobileNav.addEventListener("click", event => {
  const link = event.target.closest("a[data-mobile-destination]");
  if (!link) return;
  const target = document.querySelector(link.getAttribute("href"));
  if (!target) return;
  event.preventDefault();
  if (link.dataset.mobileDestination === "mais") byId("more-sections").open = true;
  if (target.matches("input")) target.focus();
  else {
    if (!target.hasAttribute("tabindex")) target.setAttribute("tabindex", "-1");
    target.focus({preventScroll:true});
    target.scrollIntoView({block:"start"});
  }
  if (target.matches("input")) target.scrollIntoView({block:"center"});
});

})();
