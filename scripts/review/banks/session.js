// This file is bundled inside build.cjs. All session state and bank responses live in memory.
const byId = id => document.getElementById(id);
let ofxVersion = 0, sheetReviewValues = null;
const csvFileReading = false, clearSheet = () => {}, ledgerHasPendingOperation = () => false;
const hour = 3600000;
let offset = 0, deadline, reads, allowed, selected, session = 0;
class DemoClock extends Date {
  static now() { return Date.now() + offset; }
}
const instant = value => new Date(value).toISOString();
const bank = loadBankPanel(DemoClock, {confirm:window.confirm.bind(window), ClaraOfxReview:window.ClaraOfxReview});
const now = () => DemoClock.now();
const active = () => allowed && now() < deadline;
const saoPaulo = new Intl.DateTimeFormat("sv-SE", {timeZone:"America/Sao_Paulo"});
const day = days => saoPaulo.format(now() - days * 86400000);
function source(name, index, descriptions) {
  const reason = {rico:"CONSENT", xp:"TRY_LATER", btg:"CONNECTION"}[name];
  if (name === selected || selected === "all") {
    return {bank:name, state:"UNAVAILABLE", accounts:[], nextStep:reason};
  }
  const card = name === "xp";
  const movements = descriptions.map(([description, value], i) => ({
    id:(card ? "ofx_card_" : "ofx_") + String(index * 10 + i).padStart(32,"0"),
    date:day(i + 1), description, amountMinor:String(value), type:value < 0 ? "DEBIT" : "CREDIT", history:"NEW"
  }));
  return {bank:name, state:"OK", from:day(29), to:day(0), updatedAt:instant(now()-600000),
    accounts:selected === "products" && name === "btg" ? [] : [{
      card, key:"account_" + String(index).padStart(32,"0"),
      movements:selected === "products" && name === "rico" ? [] : movements, pending:0
    }]};
}
function status() {
  return {ok:true, json:async () => active()
    ? {active:true, mobile:true, expiresAt:instant(deadline), sources:["btg","rico","xp"]}
    : {active:false, mobile:false, expiresAt:null, sources:[]}};
}
function count() {
  byId("reads").textContent = String(reads);
  byId("offset").textContent = "+" + offset / hour + " h";
  byId("advance").disabled = byId("withdraw").disabled = !active();
}
async function simulatedSend(url) {
  if (url === "/api/passport/revoke") { allowed = false; count(); return {status:204}; }
  if (url !== "/api/passport/read" || !active()) return {status:410};
  reads++;
  count();
  const sources = [
    source("btg",1,[["Mercado da Praça",-7290],["Passagem de ônibus",-540]]),
    source("rico",2,[["Reembolso de almoço",3450],["Padaria do Bairro",-1750]]),
    source("xp",3,[["Livraria do Centro",-4590],["Pagamento de fatura",15200]])
  ];
  return {ok:true, json:async () => ({expiresAt:instant(deadline), checkedAt:instant(now()), sources})};
}
const panel = bank.create({byId, fetchLedger:async () => status(), send:simulatedSend,
  identity:() => ({owner:"demo", session, authenticated:true}),
  clearOfx() { clearOfx(); byId("review").hidden = true; }, ofxVersion:() => ofxVersion,
  hasReview:() => !byId("ofx-actions").hidden,
  render(...args) { byId("review").hidden = false; renderOfxReview(...args); }
});
function start() {
  panel.reset();
  session++;
  selected = byId("scenario").value;
  offset = reads = 0;
  allowed = true;
  deadline = now() + 2 * hour;
  clearOfx();
  byId("review").hidden = byId("batch").hidden = true;
  byId("csv-input").value = byId("csv-message").textContent = "";
  byId("rows").replaceChildren();
  count();
  panel.start();
}
byId("ofx-clear").onclick = () => { clearOfx(); byId("review").hidden = true; };
byId("csv-input").addEventListener("input", event => {
  const rows = event.target.value.split("\n").slice(1);
  byId("rows").replaceChildren(...rows.map(line => {
    const [, , description, amount, type] = line.split(",");
    const row = document.createElement("li");
    row.textContent = description + " · " + ClaraOfxReview.labels[type] + " · " + ClaraOfxReview.money(amount).slice(2);
    return row;
  }));
  byId("review").hidden = true;
  byId("batch").hidden = false;
});
byId("advance").onclick = () => {
  offset += hour;
  count();
  document.dispatchEvent(new Event("visibilitychange"));
};
byId("withdraw").onclick = () => {
  allowed = false; count(); byId("passport-status").click();
};
byId("restart").onclick = start;
byId("scenario").onchange = start;
byId("accounts").onclick = () => {
  const results = byId("passport-results");
  const target = results.childElementCount ? results : byId("passport-message");
  target.tabIndex = -1;
  target.focus({preventScroll:true});
  target.scrollIntoView();
};
byId("back").onclick = () => {
  byId("scenario").focus({preventScroll:true});
  window.scrollTo(0,0);
};
start();
