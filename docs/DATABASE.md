# Modelo de dados proposto

PostgreSQL; IDs UUID, `user_id` obrigatório e validado em todas as entidades privadas; horários UTC e datas financeiras locais explícitas, moeda ISO 4217 e valores monetários BIGINT em centavos com validação de limites. Nunca float. Campos pessoais só quando necessários. A autorização no servidor é obrigatória; RLS é defesa adicional a avaliar, não substituto.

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

## Importação manual em formato próprio (V23)

A interface aceita texto colado, não lê arquivos automaticamente. Este é um formato próprio; não há compatibilidade afirmada com exportações de instituições nem conciliação automática com lançamentos manuais ou integrações. O dono deve revisar a prévia e confirmar explicitamente. A prévia é uma fotografia consistente, mas pode ficar desatualizada; a confirmação valida novamente. O lote inteiro é aplicado ou rejeitado.

O conteúdo deve usar UTF-8, quebra LF, no máximo 65.536 bytes e 200 registros, com o cabeçalho exato `id,date,description,amount_minor,kind`. Não aceita CRLF, aspas, vírgula na descrição ou campos multilinha. Cada `id` tem 1 a 80 letras ASCII, números, `_` ou `-`, deve ser único entre todos os arquivos e instituições do mesmo usuário e deve permanecer estável para a mesma movimentação. A data é `AAAA-MM-DD`, de ano 0001 a 9998; a descrição tem 1 a 120 caracteres, sem espaços externos; o valor é um inteiro positivo de centavos BRL, até 99999999999, sem sinal ou zeros à esquerda. O tipo é um dos nomes `EXPENSE`, `CARD_PURCHASE`, `INCOME`, `OWN_TRANSFER`, `INVOICE_PAYMENT` ou `INVESTMENT_MOVEMENT`.

```csv
id,date,description,amount_minor,kind
exemplo-001,2026-01-02,Almoco sintetico,1234,EXPENSE
```

A prévia identifica IDs novos, já importados ou conflitantes. Reutilizar ID com dados originais diferentes ou com lançamento excluído rejeita todo o lote; IDs diferentes com dados iguais continuam sendo movimentos distintos. Outros lançamentos não são automaticamente deduplicados. A V23 preserva o vínculo entre ID e lançamento por dono. Recibo de operação e alterações são transacionais; reenvio idêntico usa o mesmo recibo e cancelamento serializado impede gravação atrasada. Em caso de resposta perdida, atualizar o mês consulta o recibo; enquanto estiver sem conclusão, é possível repetir exatamente o conteúdo ou cancelar a operação pendente. O navegador guarda apenas ID e compromisso criptográfico da operação, não o texto; depois de recarregar, a pessoa precisa reapresentar o mesmo conteúdo para tentar novamente. A coordenação entre abas se limita ao mesmo navegador e origem.

## Vínculo manual de transferências (V24)

Dois lançamentos existentes `OWN_TRANSFER` do mesmo dono, ativos, com o mesmo valor em centavos BRL e contas informadas diferentes podem ser vinculados explicitamente. O vínculo não declara origem ou destino, não cria lançamentos, não altera saldos nem transforma transferência em gasto. As datas podem ser diferentes e não provam correspondência; a escolha é do dono.

Cada lançamento participa de no máximo um vínculo ativo, inclusive quando a ordem dos lados é invertida. O histórico de vínculo e de desvínculo permanece. Edição, exclusão ou mudança de conta de qualquer lado são bloqueadas enquanto o vínculo estiver ativo; desfazer usa a identidade do vínculo e não afeta um vínculo posterior. A gravação e seu recibo são atômicos, e cancelamento serializado impede operação atrasada. A interface compartilha a chave de operação do ledger para recuperação após resposta perdida; outra aba ou recarga exige atualizar o mês ou cancelar a operação pendente. A sincronização entre abas vale apenas para a mesma origem e navegador.

Candidatos e vínculos são paginados separadamente; seleções podem atravessar páginas e são revalidadas pelas revisões no servidor. Cada página é uma fotografia consistente, mas alterações em outras sessões entre consultas podem deslocar itens, repetindo ou pulando linhas durante a navegação; atualizar reinicia a lista. A associação é sempre validada novamente. O aplicativo não infere pareamento por valor, datas, contas ou sentido.

A interface de contas usa operações duráveis descritas abaixo. As rotas antigas de gestão continuam disponíveis por compatibilidade e não possuem recibo; clientes legados ainda podem sofrer resultado incerto ou sobrescrever alterações concorrentes. Após alteração incerta por cliente legado, confirme os dados antes de decidir uma associação.

## Operações duráveis de contas (V25)

A interface usa recibos e cancelamento do ledger para criar, renomear, excluir e informar ou remover saldo de conta. A operação é identificada por dono e UUID; recibo e alteração são transacionais e o cancelamento impede gravação tardia. Para essas operações o navegador guarda UUID, identificador de chave e compromisso HMAC-SHA-256, sem nome ou valor em texto; o servidor calcula o HMAC com chave aleatória por dono, incluindo versão, dono, operação e corpo. A chave fica no banco e deve ser preservada no backup. Ela não é enviada ao navegador. Enquanto não houver recibo conclusivo, contas, vínculos e totais permanecem indisponíveis; em caso de perda de resposta, atualize o mês para consultar o recibo ou cancele a operação pendente. A coordenação entre abas se limita ao mesmo navegador e origem.

Um acesso autenticado ao endpoint de compromisso permite testar hipóteses, assim como acesso ao banco ou a um backup com a chave; a proteção impede esse teste por alguém que possua somente o armazenamento do navegador. A chave não tem rotação implementada: mantê-la estável é necessário para reenvios. Se estiver ausente ou for substituída, um reenvio não cria chave silenciosamente e a pendência permanece: recupere a chave original do backup ou cancele quando a operação ainda não tiver sido aplicada. Um recibo conclusivo pode resolver a pendência sem consultar a chave. Para cadastro confirmado com formulário válido preenchido, a chave é necessária para decidir se o texto corresponde ao cadastro e pode ser limpo; se a chave estiver ausente ou trocada, o formulário e a pendência são preservados. Com formulário vazio ou inválido, o recibo resolve a operação preservando o texto. Os fluxos preexistentes de lançamentos, faturas e parcelas continuam usando hashes sem chave, suscetíveis a teste offline de hipóteses sobre dados de baixa entropia; esta alteração não reinterpreta suas pendências antigas.

V25 acrescenta `metadata_revision` inicial zero para nome e tipo, separada de `balance_revision`. Edição exige a revisão de metadados; exclusão exige ambas as revisões, de modo a não apagar saldo alterado por outra sessão. O saldo informado continua em centavos inteiros BRL, com data explícita e nulo distinto de zero. As rotas legadas permanecem compatíveis: alteração legada incrementa a revisão de metadados, mas ela própria não exige revisão; exclusão legada também não exige as duas revisões e pode apagar um saldo alterado em outra sessão quando não houver vínculos que a impeçam. Elas não têm a garantia de recuperação nem proteção otimista do fluxo novo.
