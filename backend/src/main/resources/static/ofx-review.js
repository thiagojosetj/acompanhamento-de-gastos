/* Convert only explicitly reviewed rows to the existing manual import format. */
(function (root) {
  "use strict";
  const labels = {
    EXPENSE: "Despesa", INCOME: "Receita", OWN_TRANSFER: "Transferência própria",
    INVOICE_PAYMENT: "Pagamento de fatura", INVESTMENT_MOVEMENT: "Movimento de investimento",
    SKIP: "Deixar de fora"
  };
  function choices(type) {
    if (type !== "DEBIT" && type !== "CREDIT") throw new Error("Direção desconhecida.");
    return [...(type === "DEBIT" ? ["EXPENSE", "INVOICE_PAYMENT"] : ["INCOME"]),
      "OWN_TRANSFER", "INVESTMENT_MOVEMENT", "SKIP"];
  }
  function csv(rows, types) {
    if (!Array.isArray(rows) || !rows.length || rows.length > 200 || types.length !== rows.length)
      throw new Error("Confira a lista de movimentos.");
    const result = ["id,date,description,amount_minor,kind"], ids = new Set();
    rows.forEach((row, index) => {
      const type = types[index];
      if (!choices(row.type).includes(type)) throw new Error("Escolha o tratamento de cada movimento.");
      if (type === "SKIP") return;
      if (!/^ofx_[a-f0-9]{32}$/.test(row.id) || ids.has(row.id) || !/^\d{4}-\d{2}-\d{2}$/.test(row.date)
          || !row.description || row.description.length > 120 || /[\x00-\x1f\x7f",]/.test(row.description)
          || row.description.trim() !== row.description || !/^-?[1-9][0-9]{0,10}$/.test(row.amountMinor)
          || (row.type === "DEBIT") !== row.amountMinor.startsWith("-")) throw new Error("Movimento inválido.");
      ids.add(row.id);
      result.push([row.id, row.date, row.description, row.amountMinor.replace(/^-/, ""), type].join(","));
    });
    if (result.length === 1) throw new Error("Inclua ao menos um movimento.");
    const value = result.join("\n");
    if (new TextEncoder().encode(value).length > 65536) throw new Error("O lote excedeu 64 KiB. Escolha menos movimentos.");
    return value;
  }
  function money(minor) {
    const value = minor.replace(/^-/, "").padStart(3, "0");
    return (minor.startsWith("-") ? "−" : "+") + " R$ " +
      value.slice(0, -2).replace(/\B(?=(\d{3})+(?!\d))/g, ".") + "," + value.slice(-2);
  }
  const api = {choices, labels, csv, money};
  root.ClaraOfxReview = api;
  if (typeof module === "object" && module.exports) module.exports = api;
})(globalThis);
