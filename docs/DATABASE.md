# Modelo de dados proposto

PostgreSQL; IDs UUID, `user_id` obrigatório e validado em todas as entidades privadas; horários UTC e datas financeiras locais explícitas, moeda ISO 4217 e valores monetários BIGINT em centavos com validação de limites. Nunca float. Campos pessoais só quando necessários. A autorização no servidor é obrigatória; RLS é defesa adicional a avaliar, não substituto.

## Datas civis do diário

Os dias de lançamentos, importações CSV, transferências e estornos são datas civis, sem hora nem fuso. O código utiliza `LocalDate` na leitura e na escrita das colunas `DATE` do PostgreSQL. Essa regra também se aplica aos limites do mês e à comparação com a data original de uma importação. Converter por um instante no fuso da JVM pode deslocar uma data válida, alterar o período da despesa ou gerar um conflito indevido no reenvio.

A correção não altera dados gravados. Sem evidência da data informada, não é possível identificar com segurança um eventual deslocamento anterior. O teste `LedgerIntegrationTest#civilDate*` inclui outubro de 1582 e a passagem para 1995. Para reproduzir o caso de 31/12/1994, execute também esses testes em uma JVM isolada com `-Duser.timezone=Pacific/Kiritimati`.

Saldos manuais mantêm a data de referência informada junto com o valor, ou ambos ausentes. Nas faturas, o início, o fim e o vencimento também são datas civis. A comparação de períodos e reenvios considera os dias exatos. Compras e pagamentos exibem as datas dos lançamentos de origem, independentemente do fuso do servidor.

O teste unitário `ManualInvoiceControllerTest` confirma as respostas HTTP do controlador nos limites de nome do cartão (120 caracteres após remoção de espaços externos e menos de 12 dígitos), datas das faturas (anos 0001 a 9998) e valor informado (nulo ou de 0 a 99999999999 centavos). Exercita também reenvios de vínculos de compras e pagamentos com revisão divergente, o bloqueio do lançamento correto para desvinculação e a leitura do cartão e da compra na consulta de faturas. Os nove casos usam JDBC simulado. A verificação das consultas e das garantias transacionais em PostgreSQL continua nos testes de integração.

## Tabelas e relacionamentos
- users(id, email_normalizado único, auth_ref, created_at); credenciais delegadas a serviço de identidade selecionado.
- accounts(id, user_id, instituição, tipo, moeda, estado, created_at, updated_at, deleted_at); cards(id, user_id, account_id opcional, nome, fechamento, vencimento, estado); não guardar número completo.
- sources(id, user_id, tipo, provider, estado, consent_expires_at, last_success_at); credentials(source_id único, ciphertext, key_version, rotated_at) com chave fora do banco; nunca credencial bancária.
- capture_batches(id, user_id, source_id, estado, started_at, completed_at, error_code); source_records(id, user_id, source_id, external_id opcional, captured_at, payload_minimizado protegido, status). Índice único (source_id, external_id) quando external_id não nulo; avaliar versão de evento e escopo do ID por provedor antes de aplicar.
- transactions(id, user_id, account_id, card_id opcional, kind, amount_minor, currency, occurred_on, status, description, category_id opcional, version, created_at, updated_at, deleted_at); valor não negativo, sinal determinado por kind; validação explícita para ajustes. Chaves compostas e validação devem impedir referência cruzada entre usuários.
- transaction_sources(transaction_id, source_record_id, match_status, confidence opcional, reviewed_at), relacionamento rastreável; uma origem não deve alimentar duas transações ativas sem regra explícita. reconciliation_decisions(id, user_id, registros envolvidos, ação, motivo, created_at) permite auditoria e reversão.
- invoices(id, user_id, card_id, período, due_date, status); invoice_items(invoice_id, transaction_id, installment_number, installment_count), com restrições de unicidade e integridade. installment_plans(id, user_id, compra original, total_minor, count); parcela projetada separada de confirmada e vinculada na reconciliação.
- categories(id, user_id opcional para modelo global, parent_id, nome, ativo); budgets(id, user_id, category_id opcional, mês, limit_minor, currency); recurring_rules(id, user_id, descrição, frequência, next_due, valor opcional, estado); alerts(id, user_id, tipo, estado, due_at, read_at).
- balance_snapshots(id, user_id, account_id, amount_minor, currency, observed_at, source_id, cobertura); investment_positions(id, user_id, account_id, valor_minor opcional, moeda, observed_at, origem), separar valor desconhecido de zero. investment_movements relacionam aplicação/resgate aos lançamentos correlatos.

Tombstones `deleted_at` para registros sincronizáveis; remoção lógica preserva conciliação e versionamento otimista. Exclusão definitiva e retenção são política própria com propagação a backups, limitações comunicadas e obrigações aplicáveis; tombstone não é conservação eterna. Índices por usuário/data, conta/data e fonte/ID; índices finais definidos e medidos por consultas reais.

## Migrações

Ferramenta proposta Flyway: scripts versionados imutáveis, checksum, ordenação e transação quando suportada. Testar banco vazio e atualização da versão anterior com dados sintéticos, integridade, concorrência e restauração de backup. Mudanças destrutivas exigem plano expandir/migrar/contrair, backup testado e janela de recuperação; sem reset automático. Corrigir migração já aplicada com nova versão. Testar no mesmo motor e versão principal de produção.

### V34 — recibos de decisão sintética

A [GAST-15](https://tjprojects.atlassian.net/browse/GAST-15) acrescenta `synthetic_decision_receipts`, com uma chave de operação UUID por dono. A atualização da V33 preserva os eventos anteriores sem lhes atribuir chaves. A nova restrição única dos eventos permite conferir dono, captura, revisão e ação juntos.

Cada recibo `APPLIED` identifica uma captura da fonte, uma geração do histórico e um único evento de decisão. A revisão esperada é a revisão desse evento menos um. A geração é a que o dono observou ao decidir, que pode ser diferente da geração da captura ao desfazer uma ação. Apenas `LINK` exige o lançamento do mesmo dono e a revisão manual observada. A [GAST-17](https://tjprojects.atlassian.net/browse/GAST-17) confere essa revisão sob trava. Uma edição ou exclusão lógica posterior preserva o registro histórico.

Uma recusa `DECLINED` conserva somente dono, chave e resultado. Os campos do pedido ficam nulos, inclusive quando a entrada aponta para uma referência que não pertence ao dono. A chave não volta a executar. A tabela não armazena texto livre, item ou identificador externo. Consulte o [contrato de repetição](INTEGRACAO_SEGURA.md#recibos-de-decisão) e o [teste de restauração](BACKUP.md#teste-automatizado-sintético).

### V33 — gerações de item sintético

A [GAST-10](https://tjprojects.atlassian.net/browse/GAST-10) introduz `item_generation` no vínculo por dono e fonte. A geração 1 de um vínculo V32 é apenas a primeira observação, marcada com passado desconhecido. Uma troca de item incrementa a geração e registra valor anterior, novo e instante em `synthetic_binding_history` na mesma transação. A escrita de outro valor de geração, a mudança das chaves do vínculo, a exclusão da linha e a troca no limite de `BIGINT` são recusadas. Gravar o mesmo item conserva a geração.

A primeira associação nova é explícita. Uma associação migrada ou substituída só entra em `synthetic_reviewed_bindings` após o aceite específico em `synthetic_binding_reviews`. A revisão não renova a evidência nem move capturas. As evidências novas e as proveniências dos leitores `PERSONAL` e `SANDBOX` referenciam o item e a geração do histórico. As antigas ficam sem geração, inclusive se o item coincidir. Uma segunda chave estrangeira na proveniência confere que a captura pertence à mesma fonte e dono.

O índice V6 continua único por dono, fonte, conta e registro. Antes de comparar payloads, o lote confere a origem de todas as identidades conhecidas. Uma colisão com geração ou leitor diferente ou sem proveniência impede o lote completo, preservando a captura e sem abrir divergência espúria. A limitação é deliberada. Uma identidade reutilizada em outra geração precisa de tratamento específico futuro e não pode ser importada automaticamente.

### V32 — histórico de rejeição sintética

Na GAST-9, a proveniência armazena a revisão de decisão. Os eventos `LINK`, `UNLINK`, `UNLINK_DELETED`, `REJECT` e `REOPEN` preservam a sequência por dono e captura. Um gatilho registra vínculos e desfazimentos, inclusive o causado pela exclusão manual. Proveniências anteriores à migração mantêm revisão zero e marca permanente de histórico anterior desconhecido; nenhum evento antigo é inventado. O serviço exige autenticação, origem consistente e revisão esperada e grava estado e evento na mesma transação. No limite de `BIGINT`, alterações manuais continuam possíveis, mas decisões sintéticas ficam bloqueadas e o histórico é marcado incompleto. Uma repetição antiga é recusada, mas ainda não há recibo por identificador de operação: após resposta perdida, a leitura do estado não comprova qual pedido causou uma alteração concorrente. Essa estrutura não demonstra integridade contra administração direta do banco ou restauração de backup antigo e não constitui evidência bancária real.

O repositório interno revalida rejeição e conflito aberto e segue a ordem de travas, mas não autentica o chamador nem valida item e revisão esperada. Rotas futuras devem usar o serviço sintético autenticado, não chamar o repositório diretamente.

### V31 — decisões de conciliação sintética

`synthetic_capture_provenance` associa item fictício a uma captura recém-criada, por dono; a migração não atribui item às capturas antigas. `synthetic_capture_rejections` registra a rejeição explícita de uma captura com proveniência. A escrita ocorre na transação do lote, e a decisão interna verifica o principal, dono, fonte e item, serializa a captura e mantém o lançamento manual intacto. Vínculo é bloqueado para conflito aberto ou rejeição; histórico de itens diferentes bloqueia decisões, inclusive desfazer vínculo, até existir um fluxo de revisão. São tabelas sintéticas sem proteção contra administração direta do banco, sem histórico completo de alterações de vínculo e sem interface para revisão. A V32 acrescenta reabertura versionada e a V33 distingue as gerações de item.

### V30 — evidências pessoais sintéticas

`synthetic_personal_evidence` registra, por dono, fonte e camada fictícia (`PROVIDER` ou `BANK`), o item vinculado, estado, revisão e expiração. A chave estrangeira exige uma fonte com vínculo sintético; a migração não inventa consentimentos. Esses registros não são evidências reais do provedor ou banco. A escrita de evidências pelo serviço sintético serializa na fonte e no vínculo. Antes de gravar capturas, o lote trava a fonte, verifica as revisões e expirações, confere o vencimento do item recebido, e trava e compara vínculo e revisão da credencial. O fluxo não mantém transação aberta durante HTTP; uma requisição enviada antes da revogação não pode ser recolhida. Nenhum controle aqui protege contra alteração direta por quem administra o banco.

## Esquema implementado no protótipo local
As migrações V1–V3 criam `manual_transactions` com UUID, `owner_id` do principal autenticado, data, descrição, centavos BIGINT, tipo, data de criação, `deleted_at` e `request_id`; índice único parcial por proprietário e pedido. `owner_id` é o nome de usuário configurado, não o modelo futuro de usuários por UUID; não alterar o nome sem migração planejada. Não há contas, cartões ou usuários em tabelas nesta versão; V4 prepara fontes mínimas de reconciliação. A exclusão é lógica; ainda não há função de restauração nem política de eliminação definitiva.

## Preparação de reconciliação V4

A migração V4 acrescenta fontes, capturas e vínculos mínimos sem carregar dados do provedor. Chaves estrangeiras compostas por proprietário impedem que uma captura aponte para fonte de outro proprietário ou um vínculo aponte para captura ou lançamento de outro proprietário. Um índice parcial permite no máximo um vínculo ativo por captura; `unlinked_at` preserva a linha anterior ao permitir novo vínculo. Os vínculos ainda não são uma trilha imutável: alterações arbitrárias e decisões de revisão exigem controles adicionais. O fluxo interno bloqueia o lançamento durante a vinculação e encerra vínculos ativos em sua exclusão lógica; ainda não há trilha imutável. Fontes não contêm configuração. A V6 acrescenta às capturas campos e idempotência internos limitados; não há importação, sugestões ou interface implementadas. O esquema não é autorização por usuário; qualquer acesso futuro deve filtrar pelo principal autenticado.

## Consentimento local V5

V5 acrescenta à fonte estado local inicialmente desativado, geração, concessão e expiração; fontes existentes permanecem negadas por padrão. Uma concessão ativa exige intervalo válido. O repositório interno incrementa a geração a cada concessão e revogação, exige geração e validade atuais para inserir captura e bloqueia a fonte durante a transação. A revogação e a gravação são serializadas pela linha da fonte; chamadas externas já enviadas não são canceladas. O banco não valida a origem do consentimento nem autentica o proprietário fornecido. Sem implementação de consentimentos do provedor e do banco, interface, atualização confiável e trilha de auditoria, isso não autoriza integração real.

## Captura idempotente V6

V6 preserva as capturas antigas com os novos campos desconhecidos e acrescenta chaves externas de conta e registro, centavos assinados, moeda, data e estado. As chaves são opcionais apenas em conjunto; quando presentes, um índice único as delimita por proprietário e fonte. Valor monetário requer BRL explícito; estado e valor ausentes nas linhas antigas continuam desconhecidos. O repositório interno usa a trava e a geração de consentimento local e compara os campos armazenados: repetição igual retorna a captura existente; divergência retorna conflito sem sobrescrever. Sem as duas chaves, cada nova captura permanece distinta.

Esse escopo de identidade é uma hipótese para testes sintéticos, não uma garantia sobre a Pluggy; validar IDs, versões e mudança de item antes de ligar o adaptador. O registro não contém descrição, tipo, categoria ou retrato completo do provedor, e a igualdade só cobre os campos existentes. A V7 acrescenta registros de divergência e eventos de revisão, ainda sem proteção contra alterações diretas no banco. Não existe importação de dados reais, reconciliador de candidatos ou autorização de usuário no repositório interno. A cifra experimental não protege esses campos no banco.

## Revisão interna de conflitos V7

V7 acrescenta divergências e decisões de revisão com chaves estrangeiras por proprietário. Uma divergência guarda os campos recebidos que diferem de uma captura, enquanto a captura original permanece inalterada. O índice trata valores nulos como iguais para registrar uma única divergência por combinação de campos recebidos e captura. A mesma divergência repetida continua retornando conflito, mas não é reaberta automaticamente depois de marcada como vista.

A decisão interna usa geração e estado esperados; marcar como vista ou reabrir altera o estado e acrescenta evento na mesma transação. Marcar como vista não aceita, aplica ou reconcilia a mudança. Não há rota, usuário autenticado, retenção nem proteção contra alteração direta de tabelas por um administrador; o histórico não é imutável contra acesso direto ao banco. Os dados são armazenados sem criptografia específica e não devem receber dados reais nesta fase.

## Envelopes de credenciais V8

V8 prepara uma linha de envelope cifrado por proprietário e fonte, com versão de chave, revisão e desativação lógica. A chave não é gravada no banco. Uma coluna gerada extrai o nonce do envelope e uma chave estrangeira exige reserva para a mesma versão, proprietário e fonte; o registro histórico de nonces não é removido ao substituir o envelope. A reserva pode permanecer mesmo se o prazo vencer antes da gravação, o que é conservador quanto à reutilização. A atualização V7–V8 não altera dados anteriores.

Essas tabelas são apenas preparação sintética: não são cofre operacional. O histórico no mesmo banco não resiste a rollback ou restauração de backup antigo; a unicidade por número de versão não impede reutilizar a mesma chave em outra versão ou sistema. Não guardar credenciais reais enquanto não houver gestão e recuperação de chaves separadas, política de uso, proteção contra rollback, autorização e validação externa.


A migração V9 cria `synthetic_source_bindings`, com chave por proprietário/fonte, unicidade do item por proprietário e chave estrangeira composta para a fonte. Nenhum vínculo é criado automaticamente para fontes existentes. O identificador do item fica em texto claro e a restrição não impede alteração direta no banco; a tabela é exclusivamente para dados sintéticos.

## Recorrências e planos parcelados (V16 a V18)

As recorrências e os planos são previsões em BRL. Cada descrição aceita até 120 caracteres após remover espaços nas pontas. O valor da regra ou o total do plano fica entre 1 e 99.999.999.999 centavos. A recorrência ativa aplica-se do primeiro ao último mês informado, inclusive. Sem mês final, continua nos meses seguintes. O dia escolhido vai de 1 a 31. Em meses curtos, usa-se o último dia daquele mês e preserva-se o dia original para os meses seguintes.

Um plano divide o total em 1 a 120 parcelas pelo quociente inteiro. As primeiras parcelas recebem um centavo adicional até distribuir o resto. Se houver menos centavos do que parcelas, as últimas ficam com zero. Só uma compra de cartão do mesmo dono e valor pode ser vinculada a uma parcela. O vínculo não gera outro lançamento.

O intervalo aceito vai de janeiro de 0001 a dezembro de 9998, incluindo a última parcela. O plano grava e lê a primeira data como `LocalDate` em coluna `DATE`. A consulta também lê assim a data da compra vinculada. Isso preserva datas civis como 10/10/1582 sem ajuste de calendário pelo JDBC. A correção não reescreve datas já gravadas.

## Importação manual em formato próprio (V23)

A interface aceita texto colado ou arquivo escolhido explicitamente. A leitura é local, limitada a 65.536 bytes antes da decodificação com UTF-8 estrito. Um BOM UTF-8 inicial é removido e quebras CRLF são convertidas para LF; um CR isolado é recusado. O conteúdo é colocado no campo editável, com confirmação de substituição se já houver texto. A escolha não envia dados ao servidor nem grava nomes de arquivo ou conteúdo no armazenamento do navegador. Este é um formato próprio; não há compatibilidade afirmada com exportações de instituições nem conciliação automática com lançamentos manuais ou integrações. O dono deve revisar a prévia e confirmar explicitamente. A prévia é uma fotografia consistente, mas pode ficar desatualizada; a confirmação valida novamente. O lote inteiro é aplicado ou rejeitado.

O conteúdo enviado à API deve usar UTF-8, quebra LF, no máximo 65.536 bytes e 200 registros, com o cabeçalho exato `id,date,description,amount_minor,kind`. A API não aceita CRLF, aspas, vírgula na descrição ou campos multilinha. Cada `id` tem 1 a 80 letras ASCII, números, `_` ou `-`, deve ser único entre todos os arquivos e instituições do mesmo usuário e deve permanecer estável para a mesma movimentação. A data é `AAAA-MM-DD`, de ano 0001 a 9998; a descrição tem 1 a 120 caracteres, sem espaços externos; o valor é um inteiro positivo de centavos BRL, até 99999999999, sem sinal ou zeros à esquerda. O tipo é um dos nomes `EXPENSE`, `CARD_PURCHASE`, `INCOME`, `OWN_TRANSFER`, `INVOICE_PAYMENT` ou `INVESTMENT_MOVEMENT`.

```csv
id,date,description,amount_minor,kind
exemplo-001,2026-01-02,Almoco sintetico,1234,EXPENSE
```

A prévia identifica IDs novos, já importados ou conflitantes. Reutilizar ID com dados originais diferentes ou com lançamento excluído rejeita todo o lote; IDs diferentes com dados iguais continuam sendo movimentos distintos. Outros lançamentos não são automaticamente deduplicados. A V23 preserva o vínculo entre ID e lançamento por dono. Recibo de operação e alterações são transacionais; reenvio idêntico usa o mesmo recibo e cancelamento serializado impede gravação atrasada. Em caso de resposta perdida, atualizar o mês consulta o recibo; enquanto estiver sem conclusão, é possível repetir exatamente o conteúdo ou cancelar a operação pendente. O navegador guarda apenas ID e compromisso criptográfico da operação, não o texto; depois de recarregar, a pessoa precisa reapresentar o mesmo conteúdo para tentar novamente. A coordenação entre abas se limita ao mesmo navegador e origem.

A prévia e a confirmação comparam o lote inteiro na ordem de entrada. Os identificadores antigos de cartão sem emissor conflitam com versões qualificadas da mesma chave, inclusive no próprio lote. Dois emissores explícitos diferentes continuam distintos. A prévia também calcula indícios de duplicidade e compara a versão atual de cada lançamento repetido.

Na confirmação, o bloqueio do titular serializa as importações. A consulta bloqueia os lançamentos correspondentes por ID. O servidor adquire em grupo os bloqueios das novas chaves de requisição e verifica as reservas em outra instrução com `READ COMMITTED`. Grava os lançamentos, seus valores originais e os vínculos externos na transação do recibo. O recibo aponta para o primeiro item da entrada, mesmo quando ele já existia. Sem conta opcional, o ensaio conta 10 instruções JDBC para 1 ou 200 linhas novas e 7 para 1 ou 200 repetidas com outra chave de operação. Com conta, há uma conferência adicional antes da leitura do lote.

Os limites de importação incluem de 1 a 200 registros, além do cabeçalho e da quebra LF final opcional. O servidor mede o limite de 65.536 bytes antes de interpretar o texto, inclusive com caracteres UTF-8 multibyte. Os testes conferem lotes nos limites e acima deles, além de rejeitar CR e NUL mesmo antes do cabeçalho.

## Vínculo manual de transferências (V24)

Dois lançamentos existentes `OWN_TRANSFER` do mesmo dono, ativos, com o mesmo valor em centavos BRL e contas informadas diferentes podem ser vinculados explicitamente. O vínculo não declara origem ou destino, não cria lançamentos, não altera saldos nem transforma transferência em gasto. As datas podem ser diferentes e não provam correspondência; a escolha é do dono.

Cada lançamento participa de no máximo um vínculo ativo, inclusive quando a ordem dos lados é invertida. O histórico de vínculo e de desvínculo permanece. Edição, exclusão ou mudança de conta de qualquer lado são bloqueadas enquanto o vínculo estiver ativo; desfazer usa a identidade do vínculo e não afeta um vínculo posterior. A gravação e seu recibo são atômicos, e cancelamento serializado impede operação atrasada. A interface compartilha a chave de operação do ledger para recuperação após resposta perdida; outra aba ou recarga exige atualizar o mês ou cancelar a operação pendente. A sincronização entre abas vale apenas para a mesma origem e navegador.

Candidatos e vínculos são paginados separadamente; seleções podem atravessar páginas e são revalidadas pelas revisões no servidor. Cada página é uma fotografia consistente, mas alterações em outras sessões entre consultas podem deslocar itens, repetindo ou pulando linhas durante a navegação; atualizar reinicia a lista. A associação é sempre validada novamente. O aplicativo não infere pareamento por valor, datas, contas ou sentido.

A interface de contas usa operações duráveis descritas abaixo. As rotas antigas de gestão continuam disponíveis por compatibilidade e não possuem recibo; clientes legados ainda podem sofrer resultado incerto ou sobrescrever alterações concorrentes. Após alteração incerta por cliente legado, confirme os dados antes de decidir uma associação.

## Operações duráveis de contas (V25)

A interface usa recibos e cancelamento do ledger para criar, renomear, excluir e informar ou remover saldo de conta. A operação é identificada por dono e UUID; recibo e alteração são transacionais e o cancelamento impede gravação tardia. Para essas operações o navegador guarda UUID, identificador de chave e compromisso HMAC-SHA-256, sem nome ou valor em texto; o servidor calcula o HMAC com chave aleatória por dono, incluindo versão, dono, operação e corpo. A chave fica no banco e deve ser preservada no backup. Ela não é enviada ao navegador. Enquanto não houver recibo conclusivo, contas, vínculos e totais permanecem indisponíveis; em caso de perda de resposta, atualize o mês para consultar o recibo ou cancele a operação pendente. A coordenação entre abas se limita ao mesmo navegador e origem.

Um acesso autenticado ao endpoint de compromisso permite testar hipóteses, assim como acesso ao banco ou a um backup com a chave; a proteção impede esse teste por alguém que possua somente o armazenamento do navegador. A chave não tem rotação implementada: mantê-la estável é necessário para reenvios. Se estiver ausente ou for substituída, um reenvio não cria chave silenciosamente e a pendência permanece: recupere a chave original do backup ou cancele quando a operação ainda não tiver sido aplicada. Um recibo conclusivo pode resolver a pendência sem consultar a chave. Para cadastro confirmado com formulário válido preenchido, a chave é necessária para decidir se o texto corresponde ao cadastro e pode ser limpo; se a chave estiver ausente ou trocada, o formulário e a pendência são preservados. Com formulário vazio ou inválido, o recibo resolve a operação preservando o texto. Os fluxos preexistentes de lançamentos, faturas e parcelas continuam usando hashes sem chave, suscetíveis a teste offline de hipóteses sobre dados de baixa entropia; esta alteração não reinterpreta suas pendências antigas.

V25 acrescenta `metadata_revision` inicial zero para nome e tipo, separada de `balance_revision`. Edição exige a revisão de metadados; exclusão exige ambas as revisões, de modo a não apagar saldo alterado por outra sessão. O saldo informado continua em centavos inteiros BRL, com data explícita e nulo distinto de zero. As rotas legadas permanecem compatíveis: alteração legada incrementa a revisão de metadados, mas ela própria não exige revisão; exclusão legada também não exige as duas revisões e pode apagar um saldo alterado em outra sessão quando não houver vínculos que a impeçam. Elas não têm a garantia de recuperação nem proteção otimista do fluxo novo.

## Estornos manuais (V26)

Um estorno é um registro manual separado, vinculado explicitamente a uma despesa ou compra no cartão confirmada e ativa do mesmo dono. O valor é positivo em centavos BRL, a data é igual ou posterior à do original e o total dos estornos ativos não pode exceder o original. Os dois concorrentes são serializados pela linha do original. Enquanto existir estorno ativo, edição, exclusão e mudança de categoria ou conta do original são bloqueadas; para corrigir, desfaça o estorno e registre outro. Desfazer guarda tombstone e não desfaz um estorno posterior. O histórico mantém retrato da descrição, data, tipo e valor original, além da identidade e categoria da época; registros desfeitos aparecem no mês mas não afetam os totais. A FK preserva a categoria histórica, inclusive após desfazer, portanto pode impedir sua exclusão. Nomes e hierarquia de categoria exibidos usam o cadastro atual.

O estorno reduz o gasto na sua própria data, não é receita e pode produzir gasto líquido ou gasto por categoria negativo. O orçamento compara o limite com esse gasto líquido da categoria direta; a diferença matemática não é saldo disponível. Transferências, pagamentos e investimentos continuam fora dos gastos. Um estorno não altera saldo de conta, projeção ou vínculo de parcela, valor manual de fatura, pagamento ou quitação; pode ser necessário conferi-los e atualizá-los separadamente. A interface lista candidatos paginados e estornos do mês; mudanças entre páginas podem deslocar itens, e a confirmação revalida revisão e limite. Depois de cada envio, inclusive após resposta perdida e recibo confirmado, é necessário editar deliberadamente o valor antes de outro registro; texto alterado é preservado.

A criação e o desfazimento usam recibos e cancelamento transacionais do ledger; o compromisso no navegador usa a chave HMAC por dono descrita em V25, com domínio separado para estornos e sem dados financeiros em texto no armazenamento local. Chave, backup, sessão, rotação e escopo entre abas seguem os limites descritos acima; operações legadas de outros domínios mantêm seus próprios limites.

## Gastos líquidos por conta e carteira

As representações de diagnóstico (`toString`) do resumo mensal, dos lançamentos, estornos, grupos de conta e categoria, rótulos de conta e orçamentos omitem os dados dos registros. A resposta JSON autenticada continua expondo os campos funcionais ao titular. O identificador da conta usado para calcular o estorno permanece interno ao relatório.

O resumo mensal de `GET /api/transactions` inclui `expensesByAccount`. Cada grupo informa `accountId`, `accountName`, `accountKind` (`ACCOUNT` ou `WALLET`) e `amountMinor` em centavos inteiros na moeda do resumo (BRL). Os três campos de identificação são nulos juntos para o grupo sem conta atribuída. Uma conta referenciada que não possa ser lida impede concluir o resumo.

Entram despesas e compras confirmadas na data do lançamento, menos estornos ativos na data do estorno. Mesmo em meses diferentes, o estorno usa a conta do lançamento original do mesmo dono. A conta do original fica bloqueada enquanto o estorno estiver ativo. O nome e o tipo vêm do cadastro atual na mesma leitura `REPEATABLE READ` que gera os totais. Nenhum saldo é calculado ou alterado.

Grupos com gasto e estorno que se compensam mantêm o valor zero. Um grupo pode ser negativo. Sem despesas, compras ou estornos ativos, a lista fica vazia. Os valores seguem o contrato numérico do resumo mensal. Clientes JavaScript devem recusar inteiros fora da faixa segura e conferir a soma dos grupos em `BigInt` contra `expensesMinor`.

## Evolução mensal de registros manuais

O relatório consulta o período em uma instrução SQL, agrupando lançamentos ativos por mês e tipo e estornos ativos por mês com `UNION ALL`. Os dois lados filtram pelo proprietário e por limites de data inclusivo e exclusivo. O serviço recebe apenas os grupos, aplica a classificação de tipos do domínio e verifica os limites de `long` nos gastos brutos e nas receitas antes de descontar os estornos. A transação mantém `REPEATABLE READ`.

O relatório aceita início e fim inclusivos, no formato `AAAA-MM`, entre os anos 0001 e 9998, com no máximo 12 meses. O período inteiro usa um único snapshot do proprietário. Cada mês segue a regra do resumo mensal. As despesas e compras no cartão são reduzidas pelos estornos ativos na data do estorno, inclusive se o resultado ficar negativo. As receitas ficam separadas. Transferências, pagamentos de fatura, investimentos, previsões, faturas e parcelas não são somados como gasto ou receita. Estornos desfeitos não afetam os totais.

Mês sem lançamentos ativos e sem estornos ativos é apresentado como ausência de movimentos registrados, com valores ausentes; mês com registros que não afetam os totais ou que se compensam mostra zero. Nenhum desses estados prova cobertura de instituições externas. Os valores do endpoint são strings decimais em centavos BRL e a interface usa BigInt para evitar perda de precisão acima de `Number.MAX_SAFE_INTEGER`; overflow além do intervalo `long` resulta em erro explícito. A API mensal preexistente mantém seu contrato anterior.

A primeira consulta usa o mês do painel. Os atalhos para 3, 6 e 12 meses incluem o mês selecionado e acompanham a navegação. Se o início cair antes de janeiro de 0001, o painel pede um intervalo menor. Editar as datas fixa o intervalo até escolher outro atalho ou sair da sessão.

A interface soma os registros disponíveis em `BigInt`, mesmo quando o total do período supera o limite de um `long`. Informa quantos meses têm ou não registros e omite os totais se todos estiverem vazios. As barras comparam a magnitude dos valores na mesma escala. O texto mantém os centavos exatos e o sinal do gasto líquido quando os estornos superam os gastos.

Cada mês após o primeiro do período mostra a diferença em reais entre seu gasto líquido registrado e o do mês imediatamente anterior. A diferença usa `BigInt`, inclusive ao comparar valores negativos ou quando supera o limite de um `long`. São apresentados aumentos, reduções e igualdade. A comparação fica indisponível quando qualquer um dos dois meses não tem movimentos registrados.

A interface descarta a evolução e os totais ao alterar o período, trocar o mês do painel, sair da sessão ou detectar uma operação pendente do diário. Respostas antigas, incompletas ou inválidas não repõem resultados. A coordenação entre abas funciona na mesma origem e navegador. Mudanças externas, em outros dispositivos ou por rotas antigas sem recibo podem exigir nova consulta.

## Metas manuais (V27, em validação)

`manual_goals` guarda a fotografia atual por proprietário e identificador. O alvo é inteiro positivo em centavos de BRL; progresso é um inteiro não negativo com data manual, ou ambos são nulos quando desconhecido. Prazo opcional e arquivamento não implicam conclusão. `manual_goal_history` registra cada revisão da fotografia na mesma transação da operação, sem exclusão automática. O histórico não é apresentado na interface inicial. As operações usam revisão otimista e recibo compartilhado; o compromisso local de reenvio é HMAC calculado no servidor, cuja chave também deve ser preservada no backup. Quem tem acesso à chave e ao banco pode testar hipóteses sobre valores; o endpoint autenticado também permite verificações durante uma sessão autorizada.

O histórico de metas é consultado por proprietário e UUID da meta, com cursor exclusivo de revisão e até 20 fotografias por página. `recorded_at` é apresentado em UTC; prazo e data do progresso são datas civis. O histórico reflete cada revisão registrada, sem afirmar proteção contra alterações administrativas diretas no banco.

## Operações duráveis de orçamento (V28, em validação)

A operação mantém o tombstone e a revisão do limite mensal, inclusive zero distinto de ausência. Uma reserva por dono e UUID guarda temporariamente mês, categoria, revisão e valor em claro no banco; é inerte e não altera o orçamento. Ela é removida na mesma transação que registra o recibo de aplicação ou cancelamento. Reservas sem resultado conclusivo permanecem até sua resolução e são incluídas no backup. O recibo aplicado preserva o payload para comparar reenvios. O navegador guarda UUID da operação, compromisso HMAC, mês, UUID da categoria e revisão: esses metadados podem revelar contexto, mas não incluem nome ou valor. A chave do compromisso fica no banco e também no backup; acesso a ambos permite testar hipóteses.

Se uma aba ou sessão terminar antes que a reserva chegue ao servidor, o orçamento ainda não pode ter sido executado, mas o valor digitado pode ser perdido porque não é guardado no navegador. Dados de formulário alterados enquanto uma consulta está pendente são preservados na sessão. O endpoint legado de orçamento permanece disponível e mantém revisão otimista, mas não possui recibo durável nem recuperação de resposta perdida. A coordenação de abas usa a mesma origem e navegador, não garante sincronização instantânea entre dispositivos.

## Categorias duráveis (V29, em validação)

Cada categoria possui revisão; um gatilho a incrementa também quando uma rota legada altera nome ou hierarquia. As operações duráveis verificam revisão sob trava e serializam mudanças hierárquicas por proprietário. Identidades antigas e novas são registradas em `category_identity_tombstones` e não podem ser reutilizadas após exclusão; o registro é permanente e preservado em backup. Referências de lançamentos, filhos, orçamentos e estornos continuam impedindo exclusões incompatíveis.

Uma reserva inerte em `category_operation_reservations` guarda temporariamente ação, identificadores, revisão e nome no banco para recuperar o rascunho do dono. Ela é removida atomicamente quando a operação é aplicada ou cancelada; reservas não resolvidas permanecem até decisão e são incluídas no backup. O recibo aplicado preserva o payload para verificar reenvio. O navegador armazena ação, UUID da operação e compromisso HMAC de domínio próprio, sem nome ou dados do rascunho. A chave fica no banco e no backup; quem acessa ambos pode testar hipóteses. Se a sessão terminar antes da reserva chegar ao servidor, o rascunho pode ser perdido, mas a alteração não é aplicada.

Clientes legados mantêm as rotas e a atualização da revisão, mas não exigem revisão otimista nem possuem recibo ou recuperação durável. Coordenação de abas vale na mesma origem e navegador, sem sincronização instantânea entre dispositivos. Revisões fora do intervalo inteiro exato do navegador impedem a edição na interface; o servidor mantém `BIGINT`.

A identidade de operação é exclusiva por proprietário entre reservas de categoria, orçamento, recibos e lançamentos legados. As verificações ocorrem sob a mesma trava transacional; cancelamento continua resolvendo reservas existentes. Recibo conclusivo de outra ação libera somente a chave local correspondente, sem apagar o rascunho. Operações legadas mantêm suas limitações próprias de reenvio.
