const assert = require("node:assert/strict");
const test = require("node:test");
const {csv, money, choices} = require("../../main/resources/static/ofx-review.js");
const debit = {id:"ofx_"+"a".repeat(32), date:"2026-06-15", description:"Mercado", amountMinor:"-1001", type:"DEBIT"};
const credit = {...debit, id:"ofx_"+"b".repeat(32), description:"Entrada", amountMinor:"900", type:"CREDIT"};
test("OFX requires explicit compatible decisions, never infers income or expense", () => {
  for (const types of [["", "INCOME"], ["EXPENSE"], ["INCOME","INCOME"], ["EXPENSE","INVOICE_PAYMENT"], ["SKIP","SKIP"]])
    assert.throws(() => csv([debit, credit], types));
});
test("OFX preserves neutral transfers and exports only selected rows", () => {
  assert.equal(csv([debit, credit], ["SKIP","OWN_TRANSFER"]),
    "id,date,description,amount_minor,kind\n" + credit.id + ",2026-06-15,Entrada,900,OWN_TRANSFER");
  assert.ok(csv([debit], ["INVOICE_PAYMENT"]).endsWith(",1001,INVOICE_PAYMENT"));
});
test("OFX retains cents at the limit, rejects inconsistent signs and duplicate ids", () => {
  assert.equal(money("-99999999999"), "− R$ 999.999.999,99");
  assert.equal(money("1"), "+ R$ 0,01");
  assert.throws(() => csv([{...credit,amountMinor:"-1"}],["INCOME"]));
  assert.throws(() => csv([debit,debit],["EXPENSE","EXPENSE"]));
});
test("OFX prevents additional fields or an oversized UTF-8 batch", () => {
  for (const description of ["a,b","x\ny",'"x"']) assert.throws(() => csv([{...debit,description}], ["EXPENSE"]));
  const rows = Array.from({length:200}, (_,i) => ({...debit,id:"ofx_"+i.toString(16).padStart(32,"0"),description:"本".repeat(120)}));
  assert.throws(() => csv(rows,rows.map(() => "EXPENSE")),/64 KiB/);
});

test("review card purchases explicitly and leave card credits and payments outside the batch", () => {
  const purchase = {...debit, id:"ofx_card_" + "a".repeat(32)};
  const refund = {...credit, id:"ofx_card_" + "b".repeat(32)};
  const payment = {...refund, id:"ofx_card_" + "c".repeat(32), type:"PAYMENT"};
  const rows = [purchase, refund, payment];
  assert.deepEqual(choices("DEBIT", true), ["CARD_PURCHASE","SKIP"]);
  assert.deepEqual(choices("CREDIT", true), ["SKIP"]);
  assert.deepEqual(choices("PAYMENT", true), ["SKIP"]);
  assert.equal(csv(rows, ["CARD_PURCHASE","SKIP","SKIP"]),
    "id,date,description,amount_minor,kind\n" + purchase.id + ",2026-06-15,Mercado,1001,CARD_PURCHASE");
  for (const types of [["","SKIP","SKIP"],["EXPENSE","SKIP","SKIP"],["CARD_PURCHASE","INCOME","SKIP"],
      ["CARD_PURCHASE","SKIP","INVOICE_PAYMENT"],["SKIP","SKIP","SKIP"],["CARD_PURCHASE","","SKIP"]])
    assert.throws(() => csv(rows, types));
  assert.throws(() => csv([{...purchase,amountMinor:"1001"}],["CARD_PURCHASE"]));
  assert.throws(() => csv([purchase, debit],["CARD_PURCHASE","EXPENSE"]));
  assert.throws(() => csv([debit],["CARD_PURCHASE"]));
});

test("issuer-qualified purchases reject duplicate IDs, mixed generations and invalid qualifiers", () => {
  const old = {...debit, id:"ofx_card_" + "a".repeat(32)};
  const scoped = {...old, id:old.id + "_" + "b".repeat(32)};
  const otherIssuer = {...old, id:old.id + "_" + "c".repeat(32)};
  assert.ok(csv([scoped], ["CARD_PURCHASE"]).includes(scoped.id));
  assert.equal(csv([scoped, otherIssuer], ["CARD_PURCHASE","CARD_PURCHASE"]).split("\n").length, 3);
  for (const other of [old, scoped]) assert.throws(() => csv([scoped, other], ["CARD_PURCHASE","CARD_PURCHASE"]));
  assert.throws(() => csv([old, scoped], ["CARD_PURCHASE","CARD_PURCHASE"]));
  for (const suffix of ["b", "B".repeat(32), "c".repeat(33), "x".repeat(32)]) {
    assert.throws(() => csv([{...old, id:old.id + "_" + suffix}], ["CARD_PURCHASE"]));
  }
  assert.throws(() => csv([scoped], ["EXPENSE"]));
});
