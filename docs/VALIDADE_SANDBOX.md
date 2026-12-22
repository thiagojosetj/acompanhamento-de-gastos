# Validade e cobertura da leitura de sandbox

O leitor continua exigindo um item de sandbox, atualizado e com execução bem-sucedida. A consulta pode retornar apenas parte dos dados. O saldo informado pelo provedor pode diferir do saldo disponível para uso, inclusive em cartões. A ausência de movimentos nesta consulta não comprova ausência de movimentação.

## Validade

Quando o item fornece `consentExpiresAt`, a Clara exige uma data ISO válida e posterior ao horário atual. Se o campo estiver ausente ou for nulo, o leitor não conhece um prazo aplicável e mantém a compatibilidade anterior. Uma data explícita inválida ou vencida interrompe a consulta antes de buscar contas. O prazo recebido é verificado novamente imediatamente antes de cada envio subsequente e antes da entrega do resultado. A autorização local da sessão continua sendo verificada pelo fluxo existente.

Essa comparação usa a validade observada no item; ela não detecta uma revogação remota ainda não refletida no status, uma alteração posterior do prazo ou uma requisição já enviada. Não existe renovação ou atualização automática do item.

## Produtos

Se o item declara `products`, a lista precisa incluir `TRANSACTIONS` e pelo menos um dos produtos `ACCOUNTS` ou `CREDIT_CARDS`. O endpoint de contas lista contas bancárias e de crédito, então um item só de cartão é compatível. Se `statusDetail` contém detalhes de um produto relevante, a Clara recusa um produto declarado indisponível, `isUpdated: false` ou um dos avisos gerais de falha de atualização `004` e `005`. O detalhe nulo de um produto não solicitado é permitido. Campos opcionais omitidos, a lista de produtos nula e o detalhe geral nulo não são prova de falta de produto.

Outros avisos podem sinalizar cobertura parcial mesmo com uma execução bem-sucedida. A leitura não interpreta códigos específicos de instituições nem transmite mensagens do provedor. Produtos que não pertencem à consulta, como investimentos, não são exigidos.

## Verificação

Execute em `backend`:

```powershell
mvn "-Dtest=PluggySandboxClientTest,SandboxQueryControllerTest" test pmd:check
```

Os testes usam exclusivamente respostas sintéticas de um servidor loopback e relógio controlado, incluindo prazo expirado, inválido, nulo, vencimento durante as páginas e no fim da coleta, lista de produtos insuficiente, detalhes contraditórios, avisos de falha e compatibilidade com metadados ausentes. Nenhuma conta real foi consultada.

Referências oficiais consultadas em 22/12/2026:

- [Detalhes de item e produtos coletados](https://docs.pluggy.ai/en/reference/items/items-retrieve)
- [Validade do consentimento](https://docs.pluggy.ai/en/docs/connections/consents)
- [Erros de atualização e detalhes por produto](https://docs.pluggy.ai/en/docs/connections/errors-validations)
- [Avisos e códigos de atualização](https://docs.pluggy.ai/en/docs/connections/warnings-status-codes)
- [Lista de contas bancárias e de crédito](https://docs.pluggy.ai/en/reference/account/accounts-list)
