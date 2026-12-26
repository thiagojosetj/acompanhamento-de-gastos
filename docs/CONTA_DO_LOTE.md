# Conta opcional na importação CSV

O formato original de cinco colunas continua aceito com o mesmo limite, validação, prévia e confirmação:

```csv
id,date,description,amount_minor,kind
exemplo-1,2026-06-01,Movimento sintético,1234,EXPENSE
```

Para selecionar uma conta ou carteira do diário no lote, use o segundo cabeçalho literal e informe o mesmo UUID canônico minúsculo em todas as linhas:

```csv
id,date,description,amount_minor,kind,account_id
exemplo-1,2026-06-01,Movimento sintético,1234,EXPENSE,1234abcd-1234-4000-8000-123456789abc
```

O campo é obrigatório e constante no formato de seis colunas. Misturar os formatos, omitir uma conta em alguma linha, usar um identificador não canônico ou informar contas diferentes invalida o lote. Continuam válidos os limites de 200 linhas e 65.536 bytes.

## Prévia e confirmação

A prévia verifica a existência da conta do titular autenticado. Para a conta inexistente ou alheia, devolve HTTP 404 sem distinguir esses casos. No formato de seis colunas, as respostas das linhas incluem `accountId` com o valor solicitado, inclusive no estado `REPEATED` ou `CONFLICT`. Isso representa a seleção do lote. O vínculo atual de um movimento repetido pode ser diferente da seleção. No formato de cinco colunas, a prévia omite `accountId`. Em ambos, o [indicador de igualdade atual](PREVIA_EM_LOTE.md) das linhas `REPEATED` compara data, descrição, valor e tipo.

A confirmação de uma nova operação revalida e bloqueia a conta do mesmo titular contra remoção concorrente até o fim da transação. Somente os registros `NEW` recebem `account_id` no momento da inserção. Registros `REPEATED` mantêm o vínculo e a revisão existentes, inclusive quando continuam sem conta ou quando o novo lote seleciona outra conta. Um conflito posterior reverte também as linhas novas inseridas durante aquela confirmação.

O recibo continua associado ao SHA-256 do corpo CSV completo. Reenviar exatamente o mesmo corpo com a mesma operação já aplicada devolve sucesso pelo recibo, inclusive se a conta selecionada tiver sido excluída posteriormente. Alterar a conta, tabela ou qualquer outro conteúdo da requisição com a mesma operação gera conflito. Uma nova prévia ou operação exige que a conta selecionada ainda exista. Utilizar um novo identificador de operação para uma reimportação equivalente não cria lançamentos duplicados nem altera os vínculos já existentes. Mudar a associação de um lançamento existente continua sujeito às operações próprias do diário.

## Verificação

Os testes Java de sintaxe e integração verificam os dois cabeçalhos, UUID canônico, conta constante, limite de 200 linhas, escopo do titular, ausência de conta, conta removida após a prévia, preservação de associações, reimportação idempotente inclusive após excluir uma conta sem vínculos e rollback de um lote que encontra conflito depois de uma linha nova. O ensaio da prévia simples continua verificando uma única instrução SQL.

Com o PostgreSQL de testes já configurado, execute na raiz:

```powershell
mvn -B -f backend/pom.xml "-Dtest=LedgerIntegrationTest#csvAccountSelectionLinksOnlyNewRowsAndPreservesIdempotentReceipts+csvAccountSelectionHonorsAppliedReceiptAfterUnusedAccountIsDeleted+csvAccountSelectionRejectsForeignMissingAndDeletedAccountsEqually+csvAccountSelectionRollsBackNewLinkedRowsWhenALaterRowConflicts+csvPreviewUsesOneStatementAtTheLimitAndPreservesMixedRows+csvPossibleDuplicatesAreAdvisoryOwnerScopedAndUseCurrentActiveValues+csvBatchIsAtomicIdempotentOwnerScopedAndCancelable+civilDateCsvAcceptsReimportAndRejectsAOneDayConflictAtomically,ManualCsvTest" test pmd:check
```

Os exemplos e testes usam somente dados sintéticos.
