const test = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const vm = require("node:vm");
const path = require("node:path");
const source = fs.readFileSync(path.join(__dirname, "../../main/resources/static/app.js"), "utf8");
const start = source.indexOf("function canonicalCsvAccount(");
const end = source.indexOf('byId("csv-account-apply").addEventListener', start);
const context = vm.createContext({TextEncoder, accounts:[
  {id:"123e4567-e89b-42d3-a456-426614174000", name:"Conta teste", kind:"ACCOUNT", currency:"BRL"},
  {id:"123e4567-e89b-42d3-a456-426614174001", name:"Carteira", kind:"WALLET", currency:"BRL"}
]});
vm.runInContext(source.slice(start, end), context);
const base = "id,date,description,amount_minor,kind\na,2026-01-01,Café,123,EXPENSE\nb,2026-01-02,Pão,456,EXPENSE\n";
const id = "123e4567-e89b-42d3-a456-426614174000";
test("aplicação explícita adiciona, troca e retira a coluna sem alterar outras células", () => {
  const linked = context.applyCsvAccount(base, id);
  assert.match(linked, /kind,account_id\n/);
  assert.equal(context.applyCsvAccount(linked, ""), base);
  const second = "123e4567-e89b-42d3-a456-426614174001";
  assert.equal(context.applyCsvAccount(linked, second), linked.replaceAll(id, second));
  assert.equal(context.availableCsvAccount(second), null);
  assert.equal(context.availableCsvAccount(id).name, "Conta teste");
});
test("recusa UUID não canônico, contas mistas e linhas incompletas", () => {
  const linked = context.applyCsvAccount(base, id);
  assert.equal(context.applyCsvAccount(base, id.toUpperCase()), null);
  assert.equal(context.applyCsvAccount(linked.replace(id, ""), ""), null);
  assert.equal(context.applyCsvAccount(linked.replace(id, "123e4567-e89b-42d3-a456-426614174001"), ""), null);
  assert.equal(context.applyCsvAccount(base + "\n", id), null);
});
