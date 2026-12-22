# Conta bancária na importação

A seleção acompanha o conteúdo ao digitar, escolher um arquivo ou preparar outro lote. Um CSV de cinco colunas volta a mostrar **Sem vínculo**. A prévia fica indisponível enquanto a escolha de conta divergir do conteúdo em edição.

Na área de importação manual, escolha uma conta bancária cadastrada e pressione **Aplicar conta ao lote**. A ação modifica o CSV em edição, acrescentando ou substituindo a coluna `account_id`. Para retirar o vínculo, escolha **Sem vínculo** e aplique novamente.

A ação funciona também com lotes preparados por OFX, planilha ou captura offline. Confira a nova prévia antes de confirmar. A conta indicada é atribuída somente a lançamentos novos. Itens já importados mantêm seus vínculos.

O CSV com vínculo usa o cabeçalho `id,date,description,amount_minor,kind,account_id`. Todas as linhas devem conter o mesmo UUID canônico em minúsculas. Durante uma operação pendente, conclua ou cancele a operação antes de alterar o lote.
