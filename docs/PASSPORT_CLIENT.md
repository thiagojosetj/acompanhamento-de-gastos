# Leitor pessoal de dados do Passport

## Conferência da paginação

A [referência de movimentos v2](https://docs.pluggy.ai/en/reference/transaction/transactions-list-by-cursor) exemplifica um campo `next` contendo a conta e o cursor `after`. O leitor aceita esse formato curto e também o formato que repete as duas datas originais. A segunda requisição sempre usa o mesmo caminho, a conta selecionada e o período inicial de 30 dias. Só o cursor opaco é aproveitado da resposta, sem decodificá-lo novamente.

A Clara descarta o lote da instituição se uma página tentar trocar a conta ou o período, omitir só uma data, repetir parâmetros ou reapresentar um cursor já usado em outra ordem. Os testes usam um servidor local e verificam o caminho efetivamente solicitado. Não há confirmação de qual variante cada conexão real devolverá.

O adaptador `PassportClient` prepara movimentos para revisão. A criação de conexões e a seleção de quais itens ficam acessíveis pela API são feitas pelo titular no Passport. O leitor não cadastra, atualiza, renova ou remove itens do provedor e não grava no diário.

## Escopo e autorização

O método `fetch(bank, itemId, clientId, clientSecret, check)` recebe um UUID de item previamente selecionado e aceita somente `btg`, `rico` ou `xp`. Esses nomes correspondem aos conectores Open Finance 675, 605 e 602, respectivamente. O item deve identificar a origem real esperada, com `isOpenFinance=true`, `isSandbox=false`, estado `UPDATED`, execução `SUCCESS`, data de atualização válida, sem estar no futuro, e cobertura dos produtos consultados.

O acesso ao consentimento usa `GET /consents?itemId=...`. Todos os registros recuperados devem pertencer ao item. O leitor seleciona o consentimento de criação mais recente e recusa qualquer empate entre datas de criação, independentemente da ordem dos registros, revogação, validade vencida ou metadados de validade ausentes. O consentimento sem prazo precisa declarar `expiresAt: null`. Para os produtos efetivamente utilizados, exige permissões `ACCOUNTS_ALL` ou `ACCOUNTS_LIST` e `ACCOUNTS_TRANSACTIONS`; para cartões, `CREDIT_CARDS_ALL` ou `CREDIT_CARDS_LIST` e `CREDIT_CARDS_TRANSACTIONS`. O campo efetivamente concedido `openFinancePermissionsGranted` é considerado separadamente dos produtos solicitados. O item e o consentimento são lidos novamente ao fim e o estado, a revisão temporal e todo o escopo relevante devem continuar iguais. O prazo recebido é verificado antes de cada envio subsequente. Detalhes de produto que indicam ausência, falha de atualização ou avisos relevantes impedem a publicação de resultados incompletos.

A chamada executa `check.run()` antes de cada pedido externo e imediatamente antes de retornar resultados. A política local que fornece essa função é responsabilidade do chamador. A única origem de produção é `https://api.pluggy.ai`, sem redirecionamentos, proxy ou configuração de URL. O Client ID e Client Secret são enviados exclusivamente em `POST /auth`; as leituras seguintes usam o token no cabeçalho `X-API-KEY`. Os erros são fixos e os modelos têm representação textual redigida. A conexão de teste aceita somente loopback literal e credenciais fictícias.

## Pré-verificação de acesso

O método interno `checkAccess(bank, itemId, clientId, clientSecret)` verifica os metadados de um item pré-selecionado de BTG, Rico ou XP. Usa `POST /auth`, `GET /items/{id}` e `GET /consents?itemId=...`, incluindo as páginas de consentimento quando houver. Reutiliza as validações de identidade, conexão, validade, escopo, permissões e o limite acumulado de 25 segundos do leitor. A verificação termina nos metadados, sem buscar contas, cartões, movimentos ou extratos.

O retorno é um estado fixo. `ACCOUNT`, `CARD` e `BOTH` indicam quais grupos de produtos passaram na verificação de item e consentimento. Esses estados indicam o escopo autorizado naquele momento. A existência de contas ou cartões, a validade futura da autorização e a cobertura dos movimentos exigem verificações próprias. `CONSENT` e `CONNECTION` indicam problemas reconhecidos na autorização ou conexão. `TRY_LATER` corresponde a limite de requisições ou falha temporária informada pelo provedor. `UNAVAILABLE` cobre respostas inválidas e outras falhas sem classificação segura. Os estados não contêm detalhes, nomes, identificadores, credenciais ou mensagens do provedor.

O [console de verificação](VERIFICAR_PASSPORT.md) chama `checkAccess` para cada instituição selecionada após a confirmação do titular. No Windows, `Verificar-Bancos.cmd` inicia esse modo com `--verificar-passport`, sem abrir o diário nem o servidor. A suíte usa credenciais e respostas fictícias em loopback e confere que as requisições se limitam à autenticação, ao item e ao consentimento.

## Movimentações e limites

A suíte sintética também confere consentimentos renovados em ordem variável, titularidade do item, escopo exclusivo de cartão na Rico, alertas de atualização na XP e limites de centavos, moeda e datas no BTG. Esses cenários verificam as regras do leitor e não comprovam o conteúdo de uma conexão real.

Quando o provedor informa recursos aguardando autorização, a Clara recusa a leitura. As consultas retornam os dados disponíveis no provedor. Cada fonte com leitura disponível informa updatedAt (instante de lastUpdatedAt do item), from e to (limites civis inclusivos da janela consultada). A data de consulta e a última atualização do item não comprovam cobertura completa ou atualização recente na instituição. A falta de metadados opcionais de atualização não é tratada como evidência de completude. Para fontes indisponíveis, os três campos são nulos. Após renovar ou recriar uma conexão, compare as linhas com o diário, pois os identificadores externos podem mudar.

O leitor recebe exclusivamente contas `BANK` em BRL (corrente ou poupança) ou `CREDIT` em BRL com subtipo cartão de crédito. A consulta `GET /v2/transactions` delimita uma janela de 30 dias civis inclusivos até o dia atual de São Paulo. A paginação só aceita cursores do caminho previsto, com os filtros originais preservados. As datas usam a parte civil da data ISO retornada pela API. Somente movimentos `POSTED` entram na revisão; os `PENDING` dentro da janela são contados, sem importar seus detalhes. Outros estados, moedas, sinais incompatíveis ou dados inválidos impedem a entrega do lote. O leitor não consulta investimentos.

O sinal bruto documentado para `BANK` é negativo para débito e positivo para crédito. No cartão, a convenção é positiva para compras/debitos e negativa para créditos/pagamentos. O tipo explícito deve concordar com a convenção; a saída normaliza centavos para débito negativo e crédito positivo em ambas as famílias. Valores são decimais exatos, não podem ser zero e seguem o limite de 99.999.999.999 centavos. Vírgulas na descrição são substituídas por espaço e aspas duplas por apóstrofos para permitir o CSV restrito; outros controles e descrições acima do limite são recusados. A classificação e a revisão continuam explícitas.

Os identificadores de conta são `account_` e os de movimento são `ofx_` ou `ofx_card_`, seguidos de 32 caracteres hexadecimais derivados de SHA-256. Os domínios são separados por origem e incluem o banco e as identidades do provedor. A referência original não é devolvida separadamente; o hash não garante anonimato e alterações de IDs na reconexão podem exigir conciliação. A revisão existente da Clara recebe a lista de movimentos com data, descrição, valor em centavos como string e tipo.

Limites de uma leitura: dez contas, 200 movimentos por conta (incluindo pendentes), mil no conjunto, vinte páginas por lista, 120 requisições totais, 1 MiB por resposta e dez segundos por pedido. Cada fonte (BTG, Rico ou XP) tem, adicionalmente, um prazo acumulado de 25 segundos medido por relógio monotônico, que inclui autenticação, paginação, validação dos dados e conferência final do consentimento. O pedido e a espera da resposta usam o menor prazo entre seu próprio limite e o tempo restante da fonte. Se o prazo se esgotar, a fonte falha integralmente, inclusive quando a resposta já tiver chegado. Exceder outro limite ou detectar lista incompleta, cursores repetidos ou identidades duplicadas também resulta em falha integral. Uma lista vazia ainda não comprova ausência de movimentação. Não há saldo nem totais no resultado, somente lotes para revisão.

O cliente consulta dados previamente sincronizados pela Pluggy. Autorizações do banco podem mudar entre chamadas ou sem que a API reflita a revogação imediatamente. Conferir as respostas inicial e final reduz o risco de usar uma sessão alterada durante a leitura, sem transformar a consulta em um retrato atômico da instituição. Nunca usar credenciais pessoais em testes ou em código-fonte.

## Verificação

A suíte confere a paginação de consentimentos, inclusive os limites de vinte páginas e duzentos itens. Uma autorização mais recente revogada na segunda página impede tanto o início da consulta quanto a devolução de resultados se a revogação aparecer na conferência final. A prova de revogação concorrente libera a leitura pendente mesmo quando uma asserção falha.

Os testes de `PassportClientTest` usam HTTP loopback, dados e credenciais sintéticas. O teste do prazo acumulado avança um relógio monotônico injetado, sem esperar 25 segundos. Nenhum item real foi consultado. Com Java 21, a partir da raiz:

```powershell
mvn -B -C --settings .github/maven-settings.xml -f backend/pom.xml test "-Dtest=PassportClientTest"
mvn -B -C --settings .github/maven-settings.xml -f backend/pom.xml verify "-DskipTests"
```

Referências oficiais:

- [Acesso pessoal](https://docs.pluggy.ai/en/docs/guides/meu-pluggy-personal-use)
- [Cobertura de instituições](https://docs.pluggy.ai/en/docs/open-finance/institutions-coverage)
- [Item](https://docs.pluggy.ai/en/reference/items/items-retrieve) e [lista de consentimentos](https://docs.pluggy.ai/en/reference/consent/consents-list)
- [Permissões de consentimento](https://docs.pluggy.ai/en/reference/consent/consent-retrieve)
- [Contas](https://docs.pluggy.ai/en/reference/account/accounts-list) e [tipos de conta](https://docs.pluggy.ai/en/reference/account/accounts-retrieve)
- [Movimentos e sinal dos cartões](https://docs.pluggy.ai/en/docs/products/transactions) e [paginação v2](https://docs.pluggy.ai/en/reference/transaction/transactions-list-by-cursor)
