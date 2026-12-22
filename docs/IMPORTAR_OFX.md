# Conferir um extrato bancário

1. Em **Mais seções**, abra **Extrato OFX**. Selecione um extrato fictício de conta corrente em BRL com até 64 KiB e 200 débitos ou créditos. O leitor aceita um subconjunto de OFX SGML 1.x ou XML 2.x. Extratos de cartão, outras moedas, lançamentos de tipo não reconhecido e arquivos ambíguos exigem conferência manual.
2. Escolha como tratar cada linha. Marque transferências próprias e pagamentos de fatura separadamente. Deixe de fora o que já foi lançado manualmente ou pelo CSV. O app não deduz o tipo a partir do texto.
3. Clique em **Preparar para conferência**. Revise a descrição de cada linha antes de enviar. Em **Conferir prévia**, vão ao servidor do diário os campos preparados, inclusive descrições e identificadores derivados. O arquivo original fica no navegador. O texto do banco pode conter nomes e números, mesmo sem os campos de identificação da conta.
4. Só **Confirmar importação** grava os movimentos. Verifique o mês correspondente às datas do arquivo. O saldo de conta informado manualmente continua independente.

A barra mostra quantos movimentos você já revisou, incluindo os que decidiu deixar de fora. No fim da lista, **Ir ao primeiro movimento sem escolha** leva ao primeiro campo pendente. Se excluir todos os movimentos, o lote permanece desativado.

Ao repetir o mesmo arquivo, os identificadores ajudam a reconhecer os movimentos. Se o banco alterar os identificadores ou os dados de identificação da conta, ou se um lançamento veio de outro formato, compare antes de confirmar. Nunca publique seu extrato em issues, commits ou diagnósticos.

O teste do navegador usa somente o exemplo inventado em `scripts/panel/synthetic-statement.xml`. Para experimentar, salve uma cópia com extensão `.ofx` e use a prévia descartável. Julho de 2026 deve mostrar R$ 12,34 em despesa e R$ 150,00 em receita se escolher esses tipos.
