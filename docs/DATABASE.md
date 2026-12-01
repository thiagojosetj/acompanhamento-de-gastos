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
As migrações V1–V3 criam `manual_transactions` com UUID, `owner_id` do principal autenticado, data, descrição, centavos BIGINT, tipo, data de criação, `deleted_at` e `request_id`; índice único parcial por proprietário e pedido. `owner_id` é o nome de usuário configurado, não o modelo futuro de usuários por UUID; não alterar o nome sem migração planejada. Não há contas, cartões, fontes ou usuários em tabelas nesta versão. A exclusão é lógica; ainda não há função de restauração nem política de eliminação definitiva.
