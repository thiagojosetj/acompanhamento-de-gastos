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

- Um único extrato de conta corrente (`CHECKING`) em BRL, com resposta de status bem-sucedido, intervalo completo e identificação de banco e conta. A agência é usada quando presente.
- OFX 1.x SGML com cabeçalho `OFXHEADER:100`, UTF-8 ou US-ASCII com `CHARSET:1252`; OFX XML 2.x com declaração XML UTF-8 ou Windows-1252. Quando presente, a instrução `<?OFX ...?>` exige `OFXHEADER="200"` e `VERSION` da série 2.x. Declarações repetidas ou BOM incompatível com a codificação são recusados. Tags escalares SGML podem omitir o fechamento.
- De 1 a 200 movimentos, até 65.536 bytes. Cada movimento exige FITID único, data válida dentro do intervalo, descrição em NAME ou MEMO e TRNAMT decimal exato. O deslocamento de fuso, se presente, aceita até 14 horas em magnitude; a data civil é preservada. Aceitam-se apenas `DEBIT` negativo e `CREDIT` positivo, não zero, até 99.999.999.999 centavos. Descrições têm até 120 caracteres e não podem conter vírgulas ou aspas, conforme o CSV manual.
- O ID é um resumo SHA-256 truncado a 128 bits de uma representação com versão, banco, agência, conta e FITID. Esses identificadores não são retornados separadamente. O resumo permite reconhecer a mesma linha em reimportações; não é criptografia nem garantia de anonimato. Mudanças na identificação da conta ou na presença da agência podem gerar IDs diferentes.

Tags desconhecidas, correções, movimentos pendentes, outras modalidades de conta, moeda ambígua, DTD, entidades externas, campos vazios, IDs repetidos e estruturas incompletas são recusados. O leitor é deliberadamente restrito e não substitui um processador OFX geral. Alguns arquivos válidos de bancos podem ficar fora deste subconjunto.

Referência de formato [OFX Banking Specification 2.3, Financial Data Exchange](https://financialdataexchange.org/wp-content/uploads/2025/12/OFX-Banking-Specification-v2.3.pdf).

## Testes

```powershell
node --test backend/src/test/js/ofx.test.cjs
```

Os exemplos de teste são inteiramente fictícios.
