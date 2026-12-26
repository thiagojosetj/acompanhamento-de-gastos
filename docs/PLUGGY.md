# Adaptador experimental Pluggy: sandbox somente leitura

O pacote `br.com.acompanhamento.integration.pluggy` contém um cliente Java independente e uma rota experimental de consulta sob demanda, desativada por padrão. A versão atual é para sandbox: o host público é fixo em `https://api.pluggy.ai`, e o item precisa declarar `connector.isSandbox=true`, `status=UPDATED`, `executionStatus=SUCCESS`, ID idêntico ao solicitado e `lastUpdatedAt` legível. Estados incompletos e erros geram exceção genérica. O timestamp informa a origem; não garante atualidade ou cobertura completa. Uma conta real não pode ser consultada por este cliente. A rota não agenda consultas, grava resultados ou altera o diário.

## Funcionamento e limites
`PluggySandboxClient.create().fetch(itemId, clientId, clientSecret)` realiza POST de autenticação `/auth`, GET do item `/items/{id}`, GET paginado `/accounts?itemId=...&page=...` e GET com cursor `/v2/transactions?accountId=...`. Não há métodos para pagamentos, transferência, atualizações ou alterações em qualquer conta financeira. O servidor de teste local é acessível somente pelo construtor package-private para testes; ele não é uma configuração de produção.

A credencial é fornecida exclusivamente ao servidor. O token é mantido somente na memória da chamada, sem persistência; exceções e `toString()` do modelo são redigidos. A chave fornecida pela Pluggy pode acessar toda a API, inclusive operações fora do escopo: o código deste adaptador não disponibiliza esses métodos, mas isso **não reduz os privilégios da chave**. Use apenas credenciais de um ambiente isolado e item comprovadamente fictício. Tokens e credenciais devem ter escopo, guarda e rotação adequados antes de qualquer integração real.

Os dois leitores recusam respostas com campos duplicados, documentos JSON excedentes ou um campo `error` preenchido, mesmo quando os outros indicadores sugerem sucesso. Cada requisição tem prazo de 10 segundos, redirecionamentos desabilitados e corpo limitado a 1 MiB; cancelamento em timeout é best-effort da API HTTP. A coleta limita 100 páginas por lista, 500 requisições e 10.000 contas/movimentos no total; se exceder, a coleta inteira falha, não retorna lista parcial como completa. Paginação de contas checa número, total, estabilidade e IDs; cursores de transações são seguidos apenas como query opaca no caminho fixo, com ID da conta solicitado e sem repetir cursor. Mudança de dados no provedor entre páginas ainda pode gerar inconsistência sem um retrato atômico; não alegar que toda a movimentação bancária foi capturada. Campos ausentes são opcionais, nunca zero. Valor somente é convertido com moeda `BRL` explícita, usando decimal exato e centavos inteiros; valores não representáveis são recusados. Não se infere gasto ou receita pelo sinal: sua semântica pode variar entre conta corrente e cartão. A resposta bruta simplificada não tem categoria nem deduplicação e não alimenta os totais do diário; antes de usar dados reais são necessários origem, revisão e reconciliação rastreáveis.

Os clientes do sandbox, do ensaio sintético e do Passport usam a mesma fábrica de `BoundedResponseBody`. Cada resposta recebe um leitor independente. O leitor copia os blocos diretamente para o espaço reservado à resposta. Solicita um lote de cada vez e aceita até 1.048.576 bytes somados entre os lotes. Se o próximo bloco exceder esse limite, o leitor rejeita a resposta inteira, pede o cancelamento e deixa de consumir os blocos seguintes. Dados que chegam depois de concluída ou interrompida a leitura são ignorados. Os testes locais simulam o fluxo em memória e verificam também respostas vazias e assinaturas repetidas.

## Consulta local autorizada sob demanda

A consulta é desativada por padrão. Para o ensaio inteiramente fictício, inicie o servidor local de testes com `SPRING_PROFILES_ACTIVE=sandbox-demo`, `CLARA_SANDBOX_ENABLED=true` e `CLARA_SANDBOX_OWNER` igual ao usuário de aplicação configurado no servidor. O perfil usa exclusivamente um dublê em memória, com uma conta bancária e um cartão de crédito fictícios, saldo zero e desconhecido, movimentos de débito, crédito e tipo desconhecido com estados distintos. Não precisa de credencial nem conexão à Pluggy. O perfil `remote` desativa este recurso.

O leitor experimental do sandbox externo exige a ativação explícita sem o perfil de demonstração, vínculo de servidor `CLARA_SANDBOX_OWNER`, `CLARA_SANDBOX_ITEM_ID` (UUID fixo de um item comprovadamente fictício), `CLARA_SANDBOX_CLIENT_ID` e `CLARA_SANDBOX_CLIENT_SECRET`. Forneça a configuração apenas ao processo do servidor, em ambiente isolado e autorizado. Não passe segredos como argumentos de linha de comando e não os grave no repositório ou no diário. Configuração ausente ou inválida desativa a consulta. Nenhuma credencial ou item é selecionado no navegador. Não foi realizado ensaio contra o serviço externo.

As rotas abaixo exigem autenticação, o mesmo `X-Ledger-Context` usado pelo diário e, nas operações POST/DELETE, CSRF. O guardião existente valida o contexto do titular por uma consulta apenas de identidade. O corpo e parâmetros de consulta são recusados; não há caminho para fornecer um item ou uma credencial pela API.

| Rota | Resultado |
|---|---|
| `GET /api/sandbox/status` | `available`, `mode` (`DISABLED`, `DEMO` ou `SANDBOX`) e `consentExpiresAt` (UTC ou `null`) |
| `POST /api/sandbox/consent` | Concede autorização local explícita por cinco minutos e devolve o estado |
| `DELETE /api/sandbox/consent` | Revoga a autorização local e devolve o estado |
| `POST /api/sandbox/query` | Consulta somente após autorização válida, devolvendo `mode`, `lastUpdatedAt` e `accounts` |

Cada conta na resposta tem `number` (posição nesta consulta, sem identidade externa), `type` (`BANK`, `CREDIT` ou `null`), `balanceMinor` (centavos BRL em string decimal exata ou `null`), `currency` (`BRL` ou `null`) e `movements` (cada movimento com `amountMinor`, `currency`, `date`, `status` e `type` (`DEBIT`, `CREDIT` ou `null`)). Valores desconhecidos continuam ausentes. A data é ISO interpretável ou `null` e o estado é `POSTED`, `PENDING` ou `null` se não reconhecido. O painel identifica o tipo de conta e o débito ou crédito fornecidos pelo provedor. Um débito no cartão representa movimento do cartão e não implica saída de caixa. Tipos ausentes ou desconhecidos são exibidos como não informados, sem inferência pelo sinal ou conversão em gasto. O retorno não inclui IDs externos nem texto de identificação, não estima o gasto e não cria lançamentos. Uma lista vazia não comprova ausência de movimentos na instituição. Todas as respostas da consulta levam `Cache-Control: no-store`.

Um pedido sem contexto válido recebe 412; sem autorização local válida ou com titular diferente, 403; uma segunda leitura simultânea, 409; uma falha de leitura, 502 sem detalhes do provedor. A autorização existe apenas na sessão autenticada, com prazo exclusivo. Revogar, renovar, trocar a sessão ou expirar invalida a geração anterior. O servidor verifica a geração antes de cada requisição ao provedor e novamente antes de devolver o resultado. Uma chamada já enviada não pode ser recolhida; a interface deve descartar respostas antigas após revogação ou logout. Nenhum resultado, token ou consentimento de consulta é salvo no banco. Este consentimento local para sandbox não é evidência de autorização da aplicação pelo provedor nem consentimento bancário, conforme [INTEGRACAO_SEGURA.md](INTEGRACAO_SEGURA.md).

## Evidência de testes e pendências
Testes `PluggySandboxClientTest` utilizam somente HTTP loopback e fixtures sintéticas: autenticação, validação de item sandbox e rejeição de campo duplicado, paginação, cursor malicioso ou ausente, moeda, centavos fracionários, limites globais, anonimização de `toString` e timeout após chegada de cabeçalhos. A leitura e a projeção dos tipos de conta e movimento têm testes locais de valores reconhecidos, ausentes e desconhecidos. Execute em `backend` com `mvn "-Dtest=PluggySandboxClientTest,SandboxQueryControllerTest" test pmd:check`. O painel sintético também verifica os rótulos. Nenhuma requisição foi feita ao sandbox real. Os resultados do portão completo e das mutações constam no [estado](ESTADO.md). Antes de qualquer uso real ainda faltam verificação de expiração/renovação e revogação de consentimento, exibição explícita de atualização e falha, limites de privacidade e retenção, armazenamento seguro de credenciais, autorização e isolamento por usuário, proteção de dados, reconciliação, testes com provedor e teste real autorizado individual por instituição.

## Referências oficiais consultadas
- [Autenticação e validade da chave](https://docs.pluggy.ai/en/reference/authentication)
- [Lista e tipos de contas](https://docs.pluggy.ai/en/reference/account/accounts-list)
- [Tipos de movimento](https://docs.pluggy.ai/en/reference/transaction/transactions-retrieve) e [lista v2](https://docs.pluggy.ai/en/reference/transaction/transactions-list-by-cursor), consultados em 2026-12-22.
- [Paginação e migração para transações v2](https://docs.pluggy.ai/en/reference/basic-concepts): novas aplicações usam `/v2/transactions`; não usar endpoint antigo.
- [Detalhes do item e indicador sandbox](https://docs.pluggy.ai/en/reference/items/items-retrieve)
- [Uso pessoal Meu Pluggy](https://docs.pluggy.ai/pt/docs/guides/meu-pluggy-personal-use)

## Preparação de consentimento

A política interna descrita em [INTEGRACAO_SEGURA.md](INTEGRACAO_SEGURA.md) avalia evidências sintéticas de três camadas, mas não está ligada ao cliente nem constitui autorização operacional. Credenciais protegidas, reconciliação e revogação efetiva permanecem pendentes.

## Ensaio de composição local

Os testes montam manualmente uma leitura HTTP loopback fictícia, guarda sintética e lote transacional; não existe ligação automática entre o cliente e a persistência. A resposta vazia continua inconclusiva, e os testes não validam escopo real de IDs, datas ou estados da Pluggy. Ver [INTEGRACAO_SEGURA.md](INTEGRACAO_SEGURA.md).


## Ensaio interno com vínculo V9

Um serviço restrito ao perfil sintético sem `remote` integra o leitor a servidor fictício em `127.0.0.1` e ao lote interno. A associação proprietário/fonte/item fica na tabela sintética V9 e é revalidada antes de gravar, junto ao consentimento local e à revisão da credencial. Não há rota nem integração com sandbox real; o perfil e o loopback não garantem que uma credencial fornecida seja fictícia. Ver [INTEGRACAO_SEGURA.md](INTEGRACAO_SEGURA.md) para corridas e requisitos pendentes.

## Validação por requisição na GAST-11

Nos fluxos internos com banco e HTTP local, o serviço confere o usuário, o vínculo, o consentimento local e a credencial antes de cada envio. A leitura pessoal verifica também as evidências de banco e de provedor simulados e a expiração informada no item. Após gravar, uma nova verificação ainda dentro da transação impede a confirmação de um lote que perdeu autorização. O cliente isolado não faz as verificações do banco.

A transação de verificação termina antes do envio. Uma revogação pode ocorrer nesse intervalo ou com a chamada em curso. O próximo envio depende de nova verificação. O prazo é de cada chamada HTTP e não abrange as esperas pelo banco nem o tempo total. A simulação não verifica mudanças de consentimento em bancos reais.

## Verificação da geração na GAST-10

A partir da V33, cada leitor guarda a geração junto do item antes da requisição. Trocar o item e retornar ao valor anterior invalida a leitura em curso. A nova geração exige confirmação explícita e o leitor pessoal também exige evidências renovadas. Uma identidade já usada em outra geração não é importada automaticamente. Ver [regras de origem](INTEGRACAO_SEGURA.md#gerações-e-revisão-de-origem-na-gast-10).
