const test = require("node:test");
const assert = require("node:assert/strict");
const {guidance} = require("../../main/resources/static/passport-ui.js");

test("orienta separadamente sobre compartilhamento, instituição e nova tentativa", () => {
  assert.match(guidance("CONSENT"), /renove a autorização/);
  assert.match(guidance("CONNECTION"), /item escolhido no computador/);
  assert.match(guidance("TRY_LATER"), /Aguarde alguns minutos/);
});

test("código ausente, desconhecido ou malformado mantém aviso geral sem mostrar conteúdo externo", () => {
  const fallback = "Confira o compartilhamento no Passport e tente novamente.";
  for (const value of [undefined, null, "__proto__", "constructor", "consent", ["CONSENT"],
    {nextStep:"CONNECTION"}, "<script>exemplo</script>", "TRY_LATER "]) {
    assert.equal(guidance(value), fallback);
  }
});
