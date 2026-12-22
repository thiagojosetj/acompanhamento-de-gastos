(function () {
  "use strict";
  const labels = Object.freeze({
    EXPENSE: "Despesa", INCOME: "Receita", CARD_PURCHASE: "Compra no cartão",
    INVOICE_PAYMENT: "Pagamento de fatura", OWN_TRANSFER: "Transferência própria",
    INVESTMENT_MOVEMENT: "Movimento de investimento"
  });
  function validDate(value) {
    if (typeof value !== "string" || !/^\d{4}-\d{2}-\d{2}$/.test(value)) return false;
    const [year, month, day] = value.split("-").map(Number);
    if (year < 1 || year > 9998 || month < 1 || month > 12) return false;
    const leap = year % 4 === 0 && (year % 100 !== 0 || year % 400 === 0);
    return day >= 1 && day <= [31, leap ? 29 : 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31][month - 1];
  }
  function cents(raw) {
    if (typeof raw !== "string") return null;
    const match = /^(0|[1-9]\d{0,8})(?:[,.](\d{1,2}))?$/.exec(raw);
    if (!match) return null;
    const value = BigInt(match[1]) * 100n + BigInt((match[2] || "").padEnd(2, "0"));
    return value >= 1n && value <= 99999999999n ? Number(value) : null;
  }
  function validDescription(value) {
    return typeof value === "string" && value.length > 0 && value.length <= 120
      && value === value.trim() && !/[,"\p{Cc}\p{Cs}\u2028\u2029]/u.test(value);
  }
  function validRow(row) {
    return !!row && typeof row.id === "string"
      && /^pocket_[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/.test(row.id)
      && validDate(row.date) && validDescription(row.description)
      && Number.isSafeInteger(row.amountMinor) && row.amountMinor >= 1 && row.amountMinor <= 99999999999
      && Object.hasOwn(labels, row.kind);
  }
  function validRows(rows) {
    return Array.isArray(rows) && rows.length <= 100 && rows.every(validRow)
      && new Set(rows.map(row => row.id)).size === rows.length;
  }
  function money(value) {
    const digits = String(value).padStart(3, "0");
    return "R$ " + digits.slice(0, -2).replace(/\B(?=(\d{3})+(?!\d))/g, ".") + "," + digits.slice(-2);
  }
  function localDate(now = new Date()) {
    return [String(now.getFullYear()).padStart(4, "0"), String(now.getMonth() + 1).padStart(2, "0"),
      String(now.getDate()).padStart(2, "0")].join("-");
  }
  if (typeof module === "object" && module.exports) {
    module.exports = {validDate, cents, validDescription, validRow, validRows, money, localDate};
    return;
  }
  const el = id => document.getElementById(id);
  const store = globalThis.ClaraPocket;
  let session = null, rows = [], generation = 0, timer, busy = false;
  const status = message => { el("pocket-status").textContent = message; };
  function lock(message = "Cofre bloqueado.") {
    generation++;
    clearTimeout(timer);
    if (session) session.close();
    session = null;
    rows = [];
    busy = false;
    el("pocket-password").value = "";
    el("pocket-entry-form").reset();
    el("pocket-list").replaceChildren();
    el("pocket-count").textContent = "";
    el("pocket-workspace").hidden = true;
    el("pocket-login").hidden = false;
    el("pocket-unlock").disabled = false;
    status(message);
  }
  function touch() {
    if (!session) return;
    clearTimeout(timer);
    timer = setTimeout(() => lock("Cofre bloqueado por inatividade."), 120000);
  }
  function render() {
    const list = el("pocket-list");
    list.replaceChildren();
    el("pocket-count").textContent = rows.length + " de 100 pendências";
    el("pocket-add").disabled = busy || rows.length >= 100;
    el("pocket-backup").disabled = busy || !rows.length;
    for (const field of ["date", "description", "amount", "kind"]) el("pocket-" + field).disabled = busy;
    for (const row of rows) {
      const li = document.createElement("li");
      const text = document.createElement("span");
      text.textContent = row.date + " · " + row.description + " · " + money(row.amountMinor) + " · " + labels[row.kind];
      const button = document.createElement("button");
      button.type = "button";
      button.className = "remove";
      button.textContent = "Excluir";
      button.disabled = busy;
      button.addEventListener("click", () => {
        if (busy || !session || !window.confirm("Excluir esta pendência do cofre?")) return;
        save(rows.filter(item => item.id !== row.id), "Pendência excluída.");
      });
      li.append(text, button);
      list.append(li);
    }
  }
  async function save(next, message) {
    if (!session || busy || !validRows(next)) return;
    const active = session, version = generation;
    busy = true;
    render();
    try {
      await active.save(next);
      if (version !== generation || session !== active) return;
      rows = next;
      if (message === "Lançamento guardado.") {
        el("pocket-entry-form").reset();
        el("pocket-date").value = localDate();
      }
      status(message);
    } catch {
      if (version === generation) { lock("Não foi possível guardar. Desbloqueie para conferir o cofre."); }
    } finally {
      if (version === generation) { busy = false; render(); touch(); }
    }
  }
  const exists = !!store && store.exists();
  el("pocket-setup").hidden = exists;
  el("pocket-login-form").hidden = !exists;
  if (!exists) status("Crie o cofre no painel do diário.");
  el("pocket-login-form").addEventListener("submit", async event => {
    event.preventDefault();
    const password = el("pocket-password").value;
    el("pocket-password").value = "";
    if (!exists || [...password].length < 12 || [...password].length > 128) { status("Informe uma senha de 12 a 128 caracteres."); return; }
    const version = ++generation;
    el("pocket-unlock").disabled = true;
    try {
      const opened = await store.unlock(password);
      if (version !== generation || document.hidden) { opened.close(); return; }
      const entries = opened.entries();
      if (!validRows(entries)) { opened.close(); throw new Error(); }
      session = opened;
      rows = entries;
      el("pocket-login").hidden = true;
      el("pocket-workspace").hidden = false;
      el("pocket-date").value = localDate();
      render(); touch(); status("Cofre desbloqueado.");
      el("pocket-description").focus();
    } catch {
      if (version === generation) status("Não foi possível abrir o cofre. Confira a senha.");
    } finally {
      if (version === generation) el("pocket-unlock").disabled = false;
    }
  });
  el("pocket-entry-form").addEventListener("submit", event => {
    event.preventDefault();
    if (!session || busy || rows.length >= 100) return;
    const date = el("pocket-date").value, description = el("pocket-description").value;
    const amountMinor = cents(el("pocket-amount").value), kind = el("pocket-kind").value;
    if (!validDate(date) || !validDescription(description) || amountMinor === null || !Object.hasOwn(labels, kind)) {
      status("Confira a data, a descrição sem aspas ou vírgulas e o valor em reais."); return;
    }
    const row = {id: "pocket_" + crypto.randomUUID(), date, description, amountMinor, kind};
    save([...rows, row], "Lançamento guardado.");
  });
  el("pocket-lock").addEventListener("click", () => { lock(); el("pocket-password").focus(); });
  el("pocket-backup").addEventListener("click", () => {
    if (busy || !session || !rows.length) return;
    let url;
    try {
      const content = new Blob([session.backup()], {type: "application/octet-stream"});
      url = URL.createObjectURL(content);
      const link = document.createElement("a");
      link.href = url;
      link.download = "Clara-" + localDate() + ".claracofre";
      link.click();
      status("Confira o arquivo .claracofre nos downloads antes de remover qualquer item.");
    } catch {
      status("Não foi possível gerar a cópia. Desbloqueie novamente para conferir o cofre.");
    } finally {
      if (url) setTimeout(() => URL.revokeObjectURL(url), 30000);
    }
  });
  el("pocket-back").addEventListener("click", () => lock());
  window.addEventListener("pagehide", () => lock());
  document.addEventListener("visibilitychange", () => { if (document.hidden) lock(); });
  for (const name of ["pointerdown", "keydown", "input"]) document.addEventListener(name, touch, {passive: true});
})();
