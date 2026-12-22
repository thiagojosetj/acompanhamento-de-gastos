# Leitura local de planilhas de movimentos

O módulo `backend/src/main/resources/static/bank-sheet.js` interpreta arquivos de texto delimitado em memória, sem acesso à rede. Ele não afirma conhecer um layout oficial do BTG, Rico ou XP. O titular seleciona o banco, a origem e as colunas correspondentes aos movimentos. Arquivos binários XLSX, PDF, fórmulas, saldos e outras moedas estão fora do formato de importação.

## Contrato

```js
const table = ClaraSheet.read(arrayBuffer);
const parsed = await ClaraSheet.parse(table, {
  bank: "btg", source: "account", alias: "carteira-01",
  date: 0, description: 1, amount: 2, id: -1
});
```

O leitor aceita UTF-8 com ou sem BOM, terminadores LF ou CRLF, uma linha de cabeçalho com nomes distintos e não vazios, e entre um e 200 registros em até 65.536 bytes. Detecta exatamente um separador entre ponto e vírgula, vírgula ou tabulação que produza uma tabela retangular válida. Aspas duplas podem delimitar um campo e ser representadas por duas aspas dentro dele. Campos multilinha, separação ambígua, cabeçalhos duplicados, linhas vazias adicionais e caracteres de controle incompatíveis são recusados. O resultado da leitura contém `headers` e `rows`, como textos.

Os índices de mapeamento começam em zero e são distintos. O índice `id: -1` indica ausência de identificador do provedor. O apelido deve conter de um a 32 caracteres ASCII, letras, dígitos, hífen ou sublinhado, e precisa permanecer estável para a mesma carteira. Não use números de cartão ou outros identificadores sensíveis como apelido.

As datas aceitas seguem `D[D]/M[M]/AAAA` ou `AAAA-MM-DD`, com ano entre 0001 e 9998. Valores têm vírgula decimal e exatamente dois algarismos fracionários, com ponto de milhares opcional e corretamente agrupado, e `R$` opcional. Um sinal menos indica valor negativo e valores sem sinal ou com mais são positivos. Exemplos válidos incluem `-1.234,56`, `1234,56`, `R$ +1234,56` e `-R$ 1234,56`. Zeros, agrupamentos inválidos, formatos ambíguos, valores superiores a 99.999.999.999 centavos e outras moedas são recusados. A coluna de valor não pode indicar saldo e descrições de saldo isolado são recusadas. A descrição segue as restrições do CSV da Clara, com até 120 caracteres e sem controles, vírgulas ou aspas. Fórmulas nunca são executadas, e valores mapeados que se apresentam como fórmulas são recusados.

Escolha a convenção de origem:

- `account` mantém o sinal das movimentações de conta corrente.
- `card-negative` mantém o sinal, interpretando compras negativas como débito.
- `card-positive` inverte o sinal, interpretando compras positivas como débito.

O resultado possui `currency: "BRL"` e `transactions` com `id`, `date`, `description`, `amountMinor` em string e `type` (`DEBIT` ou `CREDIT`). Cartões incluem `accountType: "CREDIT_CARD"`. Ele pode ser utilizado pelo módulo `ofx-review.js` para revisão explícita e geração do CSV da Clara. Os sinais não determinam gastos ou receitas automaticamente. No cartão, somente débitos confirmados como compras podem entrar no lote; créditos são deixados de fora. O saldo e a fatura não são atualizados por essa leitura.

## Identidade dos registros

O identificador fica no mesmo formato que o leitor OFX, prefixo `ofx_` ou `ofx_card_` seguido pelos primeiros 128 bits de SHA-256 em hexadecimal. O domínio separado `clara-sheet-v1` incorpora banco, apelido e tipo de origem (conta ou cartão). Quando existe uma coluna de identificador, o texto normalizado é usado para obter um ID estável mesmo se o valor mudar, permitindo detectar conflitos na importação. IDs duplicados no mesmo arquivo são recusados. Alterar a orientação do cartão não cria outro ID para um mesmo identificador explícito.

Sem coluna de identificador, o leitor usa a data civil, a descrição normalizada (NFC, sem espaços nas extremidades), o valor em centavos com sinal e a sequência de ocorrências idênticas no arquivo, começando em um. Assim é possível reimportar o mesmo conjunto de linhas. Arquivos com intervalos sobrepostos, uma ocorrência idêntica omitida, descrições ou valores alterados, troca do apelido, de banco ou do tipo de origem podem resultar em falhas de reconhecimento ou duplicação. OFX e planilha têm domínios diferentes; confira movimentos que já foram registrados em outro formato. Um hash de identidade não garante anonimato.

Sem ID estável, uma compra igual em data, descrição e valor a outra em um arquivo diferente pode aparecer como já importada, mesmo sendo distinta. Confira também esses casos e registre manualmente o que faltar. Examine cada descrição. O conteúdo dela será enviado à prévia do diário, mesmo se repetir o identificador ou incluir dados pessoais.

O leitor recusa cabeçalhos de saldo e alguns indicadores explícitos de moeda estrangeira no campo de valor. Colunas usuais de moeda, como Moeda, Moeda da transação, Currency e CurrencyCode, precisam indicar BRL, R$, real ou reais em todas as linhas. Cabeçalhos personalizados podem não ser reconhecidos. Confirme que a planilha contém só valores em reais e não misture moedas. Não há conversão cambial.

## Verificação

Execute `node --test backend/src/test/js/bank-sheet.test.cjs`. Os testes usam três disposições de colunas inventadas para BTG, Rico e XP, testando contrato do CSV de revisão, separadores, codificação, limites, datas reais, valores monetários, identidade e erros sem conteúdo do arquivo. A compatibilidade com arquivos efetivamente exportados por cada instituição ainda precisa de validação com exemplos preparados pelo titular fora do repositório.
