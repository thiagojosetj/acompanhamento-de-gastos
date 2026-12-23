const test = require("node:test");
const assert = require("node:assert/strict");
const {validMovement, reviewRows, create} = require("../../main/resources/static/passport-ui.js");
const row = {id:"ofx_" + "a".repeat(32), date:"2026-12-21", description:"Movimento fictício", amountMinor:"-123", type:"DEBIT"};
test("aceita somente movimentos representáveis sem inferir tipo", () => {
  assert.equal(validMovement(row, false), true);
  for (const change of [{date:"2026-02-30"}, {amountMinor:"123"}, {type:"UNKNOWN"}, {description:"a,b"}, {id:"externo"}])
    assert.equal(validMovement({...row,...change}, false), false);
  assert.equal(validMovement({...row,id:"ofx_card_" + "b".repeat(32)}, true), true);
});
test("recusa duplicatas e lotes maiores que a revisão", () => {
  assert.equal(reviewRows({card:false,movements:[row,row]}), null);
  assert.equal(reviewRows({card:false,movements:Array(201).fill(row)}), null);
  assert.deepEqual(reviewRows({card:false,movements:[row]}), [row]);
});
test("resposta após reset não reaparece nem consulta dados", async () => {
  const nodes = new Map();
  const node = id => {
    if (!nodes.has(id)) nodes.set(id, {hidden:true, textContent:"", addEventListener(){}, replaceChildren(){}});
    return nodes.get(id);
  };
  const previous = global.document;
  global.document = {hidden:false, addEventListener(){}};
  let resolve, reads = 0;
  try {
    const ui = create({byId:node, identity:() => ({owner:"owner", session:1, authenticated:true}),
      fetchLedger:() => new Promise(r => { resolve=r; }), send:() => { reads++; },
      clearOfx(){}, ofxVersion:() => 0, hasReview:() => false, render(){}});
    ui.start(); ui.reset();
    resolve({ok:true,json:async () => ({active:true,expiresAt:new Date(Date.now()+60000).toISOString()})});
    await new Promise(r => setImmediate(r));
    assert.equal(reads, 0);
    assert.equal(node("passport-panel").hidden, true);
  } finally { global.document = previous; }
});