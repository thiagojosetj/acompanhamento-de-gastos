"use strict";
const {test} = require("node:test");
const assert = require("node:assert/strict");
const {sourceDates, accountLabels, reviewRows} = require("../../main/resources/static/passport-ui.js");

const checked = "2026-01-08T14:30:00Z";
const source = {state:"OK", from:"2025-12-10", to:"2026-01-08", updatedAt:"2026-01-07T14:30:00Z"};

test("período mantém as datas civis e a idade compara instantes do servidor", () => {
  const dates = sourceDates(source, checked);
  assert.equal(dates.period, "10/12/2025 a 08/01/2026");
  assert.equal(dates.delayed, true);
  assert.equal(sourceDates({...source, updatedAt:"2026-01-07T14:30:00.001Z"}, checked).delayed, false);
  assert.equal(sourceDates({...source, updatedAt:checked}, checked).delayed, false);
  assert.equal(sourceDates({...source, updatedAt:checked}, "2026-01-08T14:30:00.111222333Z").delayed, false);
});
test("não inventa data de atualização nem exibe períodos quebrados", () => {
  for (const change of [{state:"UNAVAILABLE"}, {from:"2025-12-09"}, {to:"2026-01-07"},
      {from:"2026-02-30"}, {to:null}, {updatedAt:null}, {updatedAt:"2026-01-08T14:30:01Z"},
      {updatedAt:"2026-01-07"}, {updatedAt:"2026-02-30T12:30:00Z"}]) {
    assert.equal(sourceDates({...source,...change}, checked), null);
  }
  assert.equal(sourceDates(source, null), null);
});
test("as referências distinguem contas mesmo se inverter a ordem da resposta", () => {
  const one = {key:"account_" + "a".repeat(32), card:false};
  const two = {key:"account_" + "b".repeat(32), card:false};
  const card = {key:"account_" + "c".repeat(32), card:true};
  assert.deepEqual(accountLabels([one,card]), ["Conta", "Cartão"]);
  const labels = accountLabels([one,two,card]);
  assert.deepEqual(labels, ["Conta · ref. AAAAAA", "Conta · ref. BBBBBB", "Cartão"]);
  assert.deepEqual(accountLabels([card,two,one]), [...labels].reverse());
  assert.equal(accountLabels([one, {...two,key:two.key.slice(0,-6)+"aaaaaa"}]), null);
  assert.equal(accountLabels([one, {...one,card:true}]), null);
});
test("a revisão usa a janela da fonte e não aceita lote parcialmente fora dela", () => {
  const row = {id:"ofx_" + "d".repeat(32), date:source.from, amountMinor:"-1", type:"DEBIT", description:"Fictício"};
  const account = {card:false,movements:[row,{...row,id:"ofx_"+"e".repeat(32),date:source.to}]};
  assert.equal(reviewRows(account, source).length, 2);
  for (const date of ["2025-12-09","2026-01-09"]) {
    account.movements[1].date = date;
    assert.equal(reviewRows(account, source), null);
  }
});
