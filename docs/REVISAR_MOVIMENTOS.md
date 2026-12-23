# Revisão dos movimentos do Passport

No Windows, abra o diário com `Abrir-Bancos.cmd`, autorize a sessão e entre na Clara. No painel, use **Bancos conectados**. A Clara compara as movimentações confirmadas com o diário no momento da consulta. A data de atualização da conexão pode ser anterior. Movimentos pendentes continuam fora da revisão.

## Quando uma parte já foi importada

Para revisar menos linhas, escolha a opção que indica quantos movimentos restam. Ela exclui da revisão atual apenas as correspondências confirmadas. Use **Revisar todos** para ver o lote inteiro. Se todas as linhas já constarem no diário, o botão de revisão completa continua disponível.

Uma correspondência exige o mesmo identificador de importação, data, descrição, valor e tipo compatível no diário ativo. Linhas excluídas, editadas, ambíguas ou sem comparação confiável permanecem entre as que precisam ser conferidas. Nenhuma classificação é preenchida automaticamente.

## Antes de confirmar

Um registro manual ou importado de planilha pode representar o mesmo pagamento com outro identificador. Isso também pode acontecer ao renovar uma conexão. Confira esses casos ao revisar, mesmo que a linha indique **Sem importação com esta referência**. Use **Deixar de fora** quando apropriado.

Para gravar no diário, prepare o lote, confira a prévia e confirme a importação. A prévia verifica novamente o conteúdo do diário e pode detectar uma importação feita depois da leitura. Os avisos da comparação ficam na tela e não entram no CSV.

O painel e os testes do navegador usam o mesmo fluxo de revisão de extratos e cartões. O exercício automatizado usa dados sintéticos, inclusive um lote misto e uma comparação que envelhece após a primeira importação.
