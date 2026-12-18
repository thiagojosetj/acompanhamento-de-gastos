# Adaptador experimental Pluggy: sandbox somente leitura

O pacote `br.com.acompanhamento.integration.pluggy` contém um cliente Java independente, não registrado como bean nem exposto por rota e sem interface, tarefa agendada, banco ou importação automática. A versão atual é para sandbox: o host público é fixo em `https://api.pluggy.ai`, e o item precisa declarar `connector.isSandbox=true`, `status=UPDATED`, `executionStatus=SUCCESS`, ID idêntico ao solicitado e `lastUpdatedAt` legível. Estados incompletos e erros geram exceção genérica; timestamp é origem, não garantia de atualidade ou cobertura completa. Uma conta real não pode ser consultada por este cliente. A autorização local por usuário, o ciclo de consentimento, validação de titularidade e associação segura de item ao usuário ainda não foram implementados; isso é obrigatório antes de criar uma rota que acione a leitura.

## Funcionamento e limites
`PluggySandboxClient.create().fetch(itemId, clientId, clientSecret)` realiza POST de autenticação `/auth`, GET do item `/items/{id}`, GET paginado `/accounts?itemId=...&page=...` e GET com cursor `/v2/transactions?accountId=...`. Não há métodos para pagamentos, transferência, atualizações ou alterações em qualquer conta financeira. O servidor de teste local é acessível somente pelo construtor package-private para testes; ele não é uma configuração de produção.

A credencial é passada pelo chamador no servidor e nunca deve ser fornecida no navegador, código, repositório ou logs. Não existe mecanismo de configuração, armazenamento, rotação, identidade, agendamento ou revogação ainda; a chamada não está ligada à aplicação. O token é mantido somente na memória da chamada, sem persistência; exceções e `toString()` do modelo são redigidos. A chave fornecida pela Pluggy pode acessar toda a API, inclusive operações fora do escopo: o código deste adaptador não disponibiliza esses métodos, mas isso **não reduz os privilégios da chave**. Tokens e credenciais devem ter escopo, guarda e rotação adequados antes de qualquer integração real.

Os dois leitores recusam respostas com campos duplicados, documentos JSON excedentes ou um campo `error` preenchido, mesmo quando os outros indicadores sugerem sucesso. Cada requisição tem prazo de 10 segundos, redirecionamentos desabilitados e corpo limitado a 1 MiB; cancelamento em timeout é best-effort da API HTTP. A coleta limita 100 páginas por lista, 500 requisições e 10.000 contas/movimentos no total; se exceder, a coleta inteira falha, não retorna lista parcial como completa. Paginação de contas checa número, total, estabilidade e IDs; cursores de transações são seguidos apenas como query opaca no caminho fixo, com ID da conta solicitado e sem repetir cursor. Mudança de dados no provedor entre páginas ainda pode gerar inconsistência sem um retrato atômico; não alegar que toda a movimentação bancária foi capturada. Campos ausentes são opcionais, nunca zero. Valor somente é convertido com moeda `BRL` explícita, usando decimal exato e centavos inteiros; valores não representáveis são recusados. Não se infere gasto ou receita pelo sinal: sua semântica pode variar entre conta corrente e cartão. A resposta bruta simplificada não tem categoria nem deduplicação e não alimenta os totais do diário; antes de usar dados reais são necessários origem, revisão e reconciliação rastreáveis.

Os dois clientes usam o mesmo leitor de resposta, `BoundedResponseBody`. Ele solicita um lote de cada vez e aceita até 1.048.576 bytes somados entre os lotes. Se o próximo bloco exceder esse limite, o leitor rejeita a resposta inteira, pede o cancelamento e deixa de consumir os blocos seguintes. Dados que chegam depois de concluída ou interrompida a leitura são ignorados. Os testes locais simulam o fluxo em memória e verificam também respostas vazias e assinaturas repetidas.

## Evidência de testes e pendências
Testes `PluggySandboxClientTest` utilizam somente HTTP loopback e fixtures sintéticas: autenticação, validação de item sandbox e rejeição de campo duplicado, paginação, cursor malicioso ou ausente, moeda, centavos fracionários, limites globais, anonimização de `toString` e timeout após chegada de cabeçalhos. Nenhuma requisição foi feita ao sandbox real. Os resultados do portão completo e das mutações constam no [estado](ESTADO.md). Antes de qualquer uso real ainda faltam verificação de expiração/renovação e revogação de consentimento, exibição explícita de atualização e falha, limites de privacidade e retenção, armazenamento seguro de credenciais, autorização e isolamento por usuário, proteção de dados, reconciliação, testes com provedor e teste real autorizado individual por instituição.

## Referências oficiais consultadas em 2026-12-01
- [Autenticação e validade da chave](https://docs.pluggy.ai/en/reference/authentication)
- [Lista de contas](https://docs.pluggy.ai/en/reference/account/accounts-list)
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
