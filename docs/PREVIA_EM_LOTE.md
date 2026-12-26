# Consulta em lote da prévia CSV

A prévia de importação aceita até 200 linhas e preserva sua ordem original. Uma única consulta parametrizada ao PostgreSQL resolve a identificação dos registros já importados e a possibilidade de duplicação; a prévia vazia interna não realiza consulta.

Cada linha é enviada como parâmetros de um `VALUES`, incluindo posição, identificador externo, data, valor e tipo. As junções de registros importados e lançamentos usam o mesmo titular. A comparação em Java com os valores originais mantém os estados anteriores:

- `NEW` quando não existe vínculo do identificador externo para um lançamento do titular nem ambiguidade entre versões do cartão.
- `REPEATED` quando o vínculo existe, o movimento permanece ativo e os valores originais coincidem, mesmo depois de edição dos valores atuais.
- `CONFLICT` quando o movimento vinculado foi excluído, os valores originais divergem ou há [ambiguidade entre versões do ID de cartão OFX](OFX.md#identidade-e-histórico-do-cartão). Se uma linha com emissor e outra sem emissor compartilham a mesma base, o conflito prevalece inclusive dentro do lote.

Somente as linhas `REPEATED` incluem o booleano `matchesCurrent`. Ele vale `true` quando data civil, descrição, valor em centavos e tipo ainda coincidem com o lançamento ativo no diário. Uma edição que altere qualquer um desses campos produz `false`, sem expor os dados atuais. Se os quatro campos voltarem aos valores originais, a comparação volta a ser positiva. Alterações de conta e categoria não participam da comparação. A [limpeza do cofre](CAPTURA.md) exige igualdade explícita antes e depois da confirmação.

Uma linha do cofre tem identificador `pocket_` seguido de um UUID em minúsculas. Quando uma ou mais linhas têm esse formato, a prévia exige o cabeçalho `X-Clara-Pocket: 3`. Uma aba antiga, que poderia limpar itens apenas pelo estado `REPEATED`, recebe HTTP 409 e deve ser recarregada. O cabeçalho indica compatibilidade do painel. O painel continua enviando o contexto do titular. A sessão e a proteção CSRF continuam obrigatórias. Outros identificadores não exigem esse cabeçalho. A confirmação da importação mantém a regra de repetição original.

O SQL agrupa apenas os registros `NEW` por data civil, centavos e tipo. Para cada chave distinta, verifica a presença de mais de uma linha nova no lote ou de um movimento ativo do mesmo titular com os valores atuais correspondentes. Registros repetidos ou conflitantes mantêm `possibleDuplicate=false`, e movimentos apagados não geram alertas de duplicidade. A descrição não participa da indicação de possível duplicidade. Assim, a prévia elimina as chamadas SQL por linha e as comparações em Java de uma linha com todas as demais.

A consulta usa uma leitura transacional e parâmetros vinculados, sem interpolar valores do CSV no texto SQL. A confirmação revalida os conflitos antes de gravar. Reimportar o mesmo movimento preserva as edições feitas no diário. O aviso de duplicidade permanece consultivo.

## Verificação

Os testes `csvPreviewUsesOneStatementAtTheLimitAndPreservesMixedRows`, `csvPossibleDuplicatesAreAdvisoryOwnerScopedAndUseCurrentActiveValues`, `csvBatchIsAtomicIdempotentOwnerScopedAndCancelable` e `civilDateCsvAcceptsReimportAndRejectsAOneDayConflictAtomically` verificam a prévia e regras existentes no PostgreSQL de testes, com titulares e dados fictícios. A primeira prova também usa uma conexão de teste com contagem de instruções JDBC, confirmando uma instrução para 200 linhas e nenhuma para a prévia vazia. `ManualCsvTest` mantém a validação de limites do formato.

Com o PostgreSQL de testes já configurado, execute na raiz:

```powershell
mvn -B -f backend/pom.xml "-Dtest=LedgerIntegrationTest#csvPreviewUsesOneStatementAtTheLimitAndPreservesMixedRows+csvPossibleDuplicatesAreAdvisoryOwnerScopedAndUseCurrentActiveValues+csvBatchIsAtomicIdempotentOwnerScopedAndCancelable+csvReimportPreservesEditsAndComparesEachCurrentPocketField+civilDateCsvAcceptsReimportAndRejectsAOneDayConflictAtomically,ManualCsvTest" test pmd:check
```
