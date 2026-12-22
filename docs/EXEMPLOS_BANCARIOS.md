# Exercício de importação de planilhas bancárias

Os três CSV de agosto de 2026 distribuídos com a Clara contêm exclusivamente dados inventados. São tabelas pequenas com colunas fictícias para experimentar o mapeamento manual. Os cabeçalhos, valores e identificadores não representam exportações oficiais de BTG, Rico ou XP.

Use a prévia descartável do Windows, em agosto de 2026. Em **Mais seções → Extrato OFX**, abra **Importar planilha CSV do banco**. Selecione apenas um exemplo de cada vez e siga o respectivo mapeamento.

| Arquivo | Banco | Origem | Apelido | Data | Descrição | Valor | Identificador |
| --- | --- | --- | --- | --- | --- | --- | --- |
| `Exemplo-BTG-Agosto-2026.csv` | BTG | Conta digital | `btg-exemplo` | Data | Histórico | Valor | Identificador |
| `Exemplo-Rico-Agosto-2026.csv` | Rico | Cartão · compra negativa | `rico-exemplo` | Dia | Detalhe | Movimento | ID |
| `Exemplo-XP-Agosto-2026.csv` | XP | Cartão · compra positiva | `xp-exemplo` | Lançamento | Descrição | Valor em reais | Transação |

Cada arquivo traz duas linhas de movimentos em BRL e um identificador explícito fictício. Os valores dos cartões usam convenções opostas de sinal para exercitar a interpretação do arquivo. Após selecionar as colunas, clique em **Abrir revisão manual** e faça as seguintes escolhas.

| Origem | Movimento | Valor original | Escolha na revisão |
| --- | --- | ---: | --- |
| BTG | Feira fictícia | − R$ 42,75 | Despesa |
| BTG | Receita fictícia | + R$ 123,40 | Receita |
| Rico | Compra fictícia | − R$ 31,60 | Compra no cartão |
| Rico | Crédito fictício | + R$ 8,25 | Deixar de fora |
| XP | Compra fictícia | + R$ 26,90 | Compra no cartão |
| XP | Crédito fictício | − R$ 6,55 | Deixar de fora |

Para cada arquivo, selecione **Preparar para conferência**, depois **Conferir prévia** e **Confirmar importação**. Confira antes de gravar. Na revisão XP, o sinal da compra é invertido pelo mapeamento para mostrar a direção de débito do cartão.

Em um diário descartável inicialmente vazio, os três lotes devem produzir quatro lançamentos em agosto de 2026: R$ 42,75 de despesa de conta digital, R$ 58,50 em compras de cartão, gasto total de R$ 101,25 e receita de R$ 123,40. Os dois créditos de cartão são deixados de fora, sem vínculo ou alteração de fatura. Se preparar novamente os mesmos exemplos com os mesmos apelidos e opções, os quatro IDs devem ser reconhecidos como já importados. Formatos reais precisam de conferência individual, e IDs de planilha e OFX são diferentes.

Os exemplos ficam na raiz da pasta Clara no ZIP do Windows e em `scripts/local` nos fontes. Nunca use um extrato com dados pessoais no repositório público.
