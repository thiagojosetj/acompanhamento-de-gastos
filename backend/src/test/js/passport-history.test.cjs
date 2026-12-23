"use strict";
const {test} = require("node:test");
const assert = require("node:assert/strict");
const {reviewOptions} = require("../../main/resources/static/passport-ui.js");
const {csv} = require("../../main/resources/static/ofx-review.js");

const bank = (...states) => ({card:false, movements:states.map((history, index) => ({
  id:"ofx_"+String(index).padStart(32,"0"), date:"2026-07-02", type:"DEBIT",
  description:"Compra de teste", amountMinor:"-101", history
}))});
const windowDates = {from:"2026-06-03",to:"2026-07-02"};

test("só a correspondência exata é retirada da opção de revisar os restantes", () => {
  const input = bank("IMPORTED", "CHECK", "NEW", "UNKNOWN", undefined, "OUTRO");
  const {all, remaining, imported, uncertain} = reviewOptions(input, windowDates);
  assert.equal(imported, 1);
  assert.equal(uncertain, 4);
  assert.deepEqual(remaining.map(r=>r.history), ["CHECK","NEW","UNKNOWN","UNKNOWN","UNKNOWN"]);
  assert.deepEqual(all.map(r=>r.id), input.movements.map(r=>r.id));
  assert.deepEqual(remaining.map(r=>r.id), all.slice(1).map(r=>r.id));
  const value = csv(remaining, remaining.map(()=>"EXPENSE"));
  assert.ok(!value.includes(all[0].id));
  assert.ok(value.includes(all[1].id));
  assert.doesNotMatch(value, /IMPORTED|CHECK|NEW|UNKNOWN/);
});
test("toda a leitura continua disponível mesmo se o diário já contiver todos os movimentos", () => {
  const result = reviewOptions(bank("IMPORTED", "IMPORTED"), windowDates);
  assert.equal(result.all.length, 2);
  assert.deepEqual(result.remaining, []);
  assert.equal(result.uncertain, 0);
  assert.throws(() => csv(result.all, ["", ""]));
});
test("a indicação de importação não contorna a validação de data, identificador e sinal do lote", () => {
  for (const change of [{date:"2026-07-03"}, {id:"id-inválido"}, {amountMinor:"101"}]) {
    const input = bank("IMPORTED","NEW");
    Object.assign(input.movements[0], change);
    assert.equal(reviewOptions(input, windowDates), null);
  }
});
