# Leitura local de extrato OFX

O módulo `backend/src/main/resources/static/ofx.js` lê bytes em memória. Ele não usa rede, armazenamento ou APIs da aplicação. O chamador deve apresentar os movimentos para revisão e escolher a classificação financeira de cada um. Crédito e débito representam o sinal informado pelo banco e não determinam receita ou despesa.

## Contrato

```js
const {currency, transactions} = await ClaraOfx.parse(bytes);
// {currency: "BRL", transactions: [
//   {id: "ofx_<32 hex>", date: "2026-06-12", description: "Café",
//    amountMinor: "-1234", type: "DEBIT"}
// ]}
```

`bytes` aceita `ArrayBuffer` ou `Uint8Array`. O segundo argumento opcional aceita `{encoding: "utf-8"}` ou `{encoding: "windows-1252"}` e deve concordar com a declaração do arquivo. O resultado usa centavos inteiros com sinal em texto e a data civil de `DTPOSTED`, sem conversão de fuso. O módulo expõe também `module.exports` para testes Node. Erros são `OfxError` com código fixo e sem conteúdo do arquivo.

## Subconjunto aceito

- Um único extrato em BRL, com status bem-sucedido e intervalo completo: conta corrente (`CHECKING`, com banco, conta e agência quando disponível) ou cartão de crédito (`CREDITCARDMSGSRSV1/CCSTMTTRNRS/CCSTMTRS`, com `CCACCTFROM/ACCTID` e `ACCTKEY` opcional).
- OFX 1.x SGML com cabeçalho `OFXHEADER:100`, UTF-8 ou US-ASCII com `CHARSET:1252`; OFX XML 2.x com declaração XML UTF-8 ou Windows-1252. Quando presente, a instrução `<?OFX ...?>` exige `OFXHEADER="200"` e `VERSION` da série 2.x. Declarações repetidas ou BOM incompatível com a codificação são recusados. Tags escalares SGML podem omitir o fechamento.
- De 1 a 200 movimentos, até 65.536 bytes. Cada movimento exige FITID único, data válida dentro do intervalo, descrição em NAME ou MEMO e TRNAMT decimal exato. O deslocamento de fuso, se presente, aceita até 14 horas em magnitude; a data civil é preservada. Aceitam-se `DEBIT` negativo e `CREDIT` positivo, além de `PAYMENT` positivo apenas no cartão. Todos são diferentes de zero e de até 99.999.999.999 centavos. Descrições têm até 120 caracteres e não podem conter vírgulas ou aspas, conforme o CSV manual.
- O ID da conta corrente permanece um resumo SHA-256 truncado a 128 bits de uma representação com versão, banco, agência, conta e FITID. O cartão usa o prefixo `ofx_card_` e domínio próprio de versão, ACCTID, ACCTKEY (quando presente) e FITID. O resultado do cartão inclui `accountType: "CREDIT_CARD"`. Esses identificadores não são retornados separadamente. O resumo permite reconhecer a mesma linha em reimportações; não é criptografia nem garantia de anonimato. Mudanças na identificação da conta ou na presença da agência podem gerar IDs diferentes.

Tags desconhecidas, correções, movimentos pendentes, extratos mistos, múltiplos cartões, outras modalidades de conta, moeda ambígua, DTD, entidades externas, campos vazios, IDs repetidos e estruturas incompletas são recusados. O leitor é deliberadamente restrito e não substitui um processador OFX geral. Alguns arquivos válidos de bancos podem ficar fora deste subconjunto.

Referência de formato [OFX Banking Specification 2.3, Financial Data Exchange](https://financialdataexchange.org/wp-content/uploads/2025/12/OFX-Banking-Specification-v2.3.pdf).

## Revisão do cartão

O sinal original aparece na revisão. Cada débito exige uma escolha entre compra no cartão e deixar de fora. Créditos e pagamentos só podem ser deixados de fora, inclusive estornos que o banco classificou como crédito. Isso evita lançar uma receita, duplicar o pagamento de fatura ou criar um estorno sem a compra correspondente. O lote contém somente as compras confirmadas, e não vincula compras a faturas ou registra estornos automaticamente. O leitor recusa descrições de cartão que repetem literalmente a identificação da conta, a chave ou o FITID da linha. Examine também os demais dados livres das descrições.

## Testes

```powershell
node --test backend/src/test/js/ofx.test.cjs
```

Os exemplos de teste são inteiramente fictícios.
