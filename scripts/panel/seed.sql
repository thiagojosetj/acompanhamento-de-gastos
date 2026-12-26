BEGIN;
INSERT INTO manual_accounts (id, owner_id, name, kind, balance_minor, balance_date) VALUES
('10000000-0000-0000-0000-000000000001','qa-ui','Principal fictícia','ACCOUNT',0,'2025-12-15'),
('10000000-0000-0000-0000-000000000002','qa-ui','Dinheiro fictício','WALLET',NULL,NULL);
INSERT INTO manual_categories(id, owner_id, name) VALUES ('20000000-0000-0000-0000-000000000001','qa-ui','Lazer fictício'),('20000000-0000-0000-0000-000000000002','qa-ui','Sem limite');
INSERT INTO monthly_category_budgets(owner_id, category_id, budget_month, amount_minor) VALUES ('qa-ui','20000000-0000-0000-0000-000000000001','2025-12-01',4000);
INSERT INTO manual_transactions(id,owner_id,occurred_on,description,amount_minor,kind,account_id,category_id) VALUES
('30000000-0000-0000-0000-000000000001','qa-ui','2025-12-01','Café Exemplo',4500,'EXPENSE','10000000-0000-0000-0000-000000000001','20000000-0000-0000-0000-000000000001'),
('30000000-0000-0000-0000-000000000002','qa-ui','2025-12-01','Bilhete Exemplo',2000,'CARD_PURCHASE','10000000-0000-0000-0000-000000000002',NULL),
('30000000-0000-0000-0000-000000000003','qa-ui','2025-12-02','Despesa sem conta',1000,'EXPENSE',NULL,NULL),
('30000000-0000-0000-0000-000000000004','qa-ui','2025-12-02','Receita Exemplo',10000,'INCOME',NULL,NULL),
('30000000-0000-0000-0000-000000000005','qa-ui','2025-12-15','Pagamento Exemplo',3400,'INVOICE_PAYMENT',NULL,NULL),
('30000000-0000-0000-0000-000000000006','qa-outro','2025-12-20','Invisível Exemplo',45000,'EXPENSE',NULL,NULL),
('30000000-0000-0000-0000-000000000007','qa-ui','2026-01-01','Despesa de janeiro',100,'EXPENSE',NULL,NULL);
INSERT INTO manual_refunds(owner_id,id,original_id,occurred_on,amount_minor,original_date,original_description,original_amount_minor,original_kind,category_id)
VALUES ('qa-ui','40000000-0000-0000-0000-000000000001','30000000-0000-0000-0000-000000000001','2026-01-02',3000,'2025-12-01','Café Exemplo',4500,'EXPENSE','20000000-0000-0000-0000-000000000001');
INSERT INTO manual_cards(id, owner_id, name) VALUES ('50000000-0000-0000-0000-000000000001','qa-ui','Cartão de ensaio'), ('50000000-0000-0000-0000-000000000002','qa-ui','Outro cartão fictício');
INSERT INTO manual_invoices(id, owner_id, card_id, period_start, period_end, due_date, total_minor) VALUES
('60000000-0000-0000-0000-000000000001','qa-ui','50000000-0000-0000-0000-000000000001','2025-11-01','2025-11-30','2025-12-15',NULL),
('60000000-0000-0000-0000-000000000002','qa-ui','50000000-0000-0000-0000-000000000002','2025-11-02','2025-12-01','2025-12-06',0);
INSERT INTO manual_categories(id, owner_id, name, parent_id) VALUES
('20000000-0000-0000-0000-000000000003','qa-ui','Casa',NULL),
('20000000-0000-0000-0000-000000000004','qa-ui','Casa / Obras',NULL),
('20000000-0000-0000-0000-000000000005','qa-ui','Obras / Materiais','20000000-0000-0000-0000-000000000003'),
('20000000-0000-0000-0000-000000000006','qa-ui','Materiais','20000000-0000-0000-0000-000000000004');
-- Both ends of this synthetic transfer are on different candidate pages.
INSERT INTO manual_transactions(id, owner_id, occurred_on, description, amount_minor, kind, account_id)
SELECT ('31000000-0000-4000-8000-' || lpad(i::text, 12, '0'))::uuid,
       'qa-ui', DATE '2024-01-01' + i, 'Transferência fictícia ' || i, 6320, 'OWN_TRANSFER',
       CASE WHEN i = 1 THEN '10000000-0000-0000-0000-000000000002'::uuid
            ELSE '10000000-0000-0000-0000-000000000001'::uuid END
FROM generate_series(1, 201) AS i;
COMMIT;
