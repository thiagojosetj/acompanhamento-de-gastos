# Conferência de importações do Passport

O resultado de `POST /api/passport/read` inclui em cada movimento o campo `history`, calculado com o diário do titular autenticado. A consulta é somente leitura. O conjunto de movimentos recebidos do Passport permanece disponível para revisão.

| Estado | Significado |
| --- | --- |
| NEW | Nenhuma importação CSV com esse identificador foi encontrada no diário do titular. |
| IMPORTED | A importação original está ativa, a data, a descrição e o valor absoluto em centavos coincidem, e o tipo original é compatível com a direção. Esses quatro campos permanecem iguais no lançamento atual. |
| CHECK | A importação identificada foi excluída, diverge do movimento recebido ou o lançamento atual sofreu alteração de data, descrição, valor ou tipo. Também exige conferência quando a direção não permite validar o tipo. |
| UNKNOWN | A comparação ficou indisponível. Os movimentos recebidos continuam revisáveis. |

A comparação admite débito de conta com despesa ou pagamento de fatura, crédito de conta com receita e débito de cartão com compra de cartão. Um crédito de cartão exige conferência quando existe importação com o mesmo identificador. Transferências próprias, investimentos e demais tipos não são presumidos equivalentes. Alterações apenas de categoria ou atribuição de conta não tornam os quatro campos comparados diferentes.

O identificador consultado é o mesmo gerado para a revisão CSV do Passport. A consulta combina `manual_csv_rows` e `manual_transactions` pelo dono e pelo lançamento, em uma instrução parametrizada por fonte. O PostgreSQL verifica as contas da mesma fonte em uma única consulta. A autorização local é conferida antes e depois de comparar. Nenhum identificador interno do diário, conteúdo divergente ou erro de banco é incluído na resposta.

O estado NEW indica ausência do identificador específico na tabela de importações. Pode já haver lançamento manual, a mesma movimentação de outro arquivo ou uma conexão refeita que mudou de identificador. O estado IMPORTED também não prova conciliação de saldo, classificação econômica ou ausência de duplicidade em outras fontes. O conteúdo do diário pode mudar depois da consulta. A comparação preserva todas as linhas e a importação exige revisão e confirmação.
