import os
import pathlib
import shutil
import subprocess
import tempfile
import unittest
import uuid

ROOT = pathlib.Path(__file__).resolve().parents[2]
TOOL = ROOT / "scripts" / "backup" / "FinanceBackup.java"


class BackupIntegration(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.container = "codex-backup-test-" + uuid.uuid4().hex
        cls.directory = pathlib.Path(tempfile.mkdtemp(prefix="codex-backup-test-"))
        cls.env = os.environ.copy()
        cls.env.update({"PGPASSWORD": "synthetic-db-password", "GASTOS_BACKUP_PASSWORD": "synthetic-backup-password", "POSTGRES_USER": "synthetic", "POSTGRES_PASSWORD": "synthetic-db-password", "POSTGRES_DB": "gastos_test"})
        cls.addClassCleanup(cls.cleanup)
        subprocess.run(["docker", "run", "-d", "--name", cls.container, "-e", "POSTGRES_USER", "-e", "POSTGRES_PASSWORD", "-e", "POSTGRES_DB", "postgres:17-alpine"], env=cls.env, check=True, stdout=subprocess.DEVNULL)
        import time
        for _ in range(30):
            try:
                cls.sql("gastos_test", "CREATE TABLE evidence (id integer PRIMARY KEY, message text); INSERT INTO evidence VALUES (1, 'only-synthetic-fixture');")
                break
            except subprocess.CalledProcessError:
                time.sleep(1)
        else:
            raise RuntimeError("synthetic database did not become ready")
        migrations = ROOT / "backend" / "src" / "main" / "resources" / "db" / "migration"
        for migration in sorted(migrations.glob("V*.sql"), key=lambda path: int(path.name.split("__", 1)[0][1:])):
            cls.sql("gastos_test", migration.read_text(encoding="utf-8-sig"))
        cls.probe_classes = tempfile.TemporaryDirectory(prefix="gastos-credential-probe-")
        cls.addClassCleanup(cls.probe_classes.cleanup)
        cipher_source = ROOT / "backend" / "src" / "main" / "java" / "br" / "com" / "acompanhamento" / "integration" / "credentials" / "CredentialCipher.java"
        probe_source = ROOT / "scripts" / "backup" / "CredentialBackupProbe.java"
        subprocess.run(["javac", "-d", cls.probe_classes.name, str(cipher_source), str(probe_source)], check=True, capture_output=True, text=True, timeout=30)
        fixture = subprocess.run(["java", "-cp", cls.probe_classes.name, "CredentialBackupProbe", "encrypt"], check=True, capture_output=True, text=True, timeout=15).stdout
        cls.sql("gastos_test", """
            INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind)
            VALUES ('00000000-0000-0000-0000-000000000001', 'owner-a', '2026-12-01', 'synthetic', 123, 'EXPENSE');
            INSERT INTO manual_accounts (id, owner_id, name, kind) VALUES ('80000000-0000-0000-0000-000000000001', 'owner-a', 'synthetic-account', 'ACCOUNT');
            UPDATE manual_accounts SET balance_minor = -1250, balance_date = '2026-12-01', balance_revision = 1 WHERE id = '80000000-0000-0000-0000-000000000001';
            UPDATE manual_accounts SET metadata_revision = 3 WHERE id = '80000000-0000-0000-0000-000000000001';
            INSERT INTO account_commitment_keys (owner_id, key_id, secret) VALUES ('owner-a', '84000000-0000-0000-0000-000000000001', decode(repeat('ab', 32), 'hex'));
            UPDATE manual_transactions SET account_id = '80000000-0000-0000-0000-000000000001' WHERE id = '00000000-0000-0000-0000-000000000001';
            INSERT INTO manual_categories (id, owner_id, name) VALUES ('70000000-0000-0000-0000-000000000001', 'owner-a', 'synthetic-category');
            INSERT INTO monthly_category_budgets (owner_id, category_id, budget_month, amount_minor) VALUES ('owner-a', '70000000-0000-0000-0000-000000000001', '2026-12-01', 0);
            INSERT INTO installment_owner_tokens (owner_id, token) VALUES ('owner-a', '50000000-0000-0000-0000-000000000003');
            INSERT INTO installment_plans (id, owner_id, request_id, original_payload, name, total_minor, part_count, first_date)
            VALUES ('50000000-0000-0000-0000-000000000001', 'owner-a', '50000000-0000-0000-0000-000000000002', jsonb_build_object('name', 'synthetic-plan', 'total', 100, 'count', 3, 'first', '2026-12-31'), 'synthetic-plan', 100, 3, '2026-12-31');
            INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind) VALUES ('50000000-0000-0000-0000-000000000004', 'owner-a', '2026-12-31', 'synthetic-card-purchase', 34, 'CARD_PURCHASE');
            INSERT INTO installment_links (id, owner_id, plan_id, part_number, manual_transaction_id, transaction_revision) VALUES ('50000000-0000-0000-0000-000000000005', 'owner-a', '50000000-0000-0000-0000-000000000001', 1, '50000000-0000-0000-0000-000000000004', 0);
            INSERT INTO installment_link_cancellations (id, owner_id) VALUES ('50000000-0000-0000-0000-000000000006', 'owner-a');
            INSERT INTO manual_cards (id, owner_id, name) VALUES ('40000000-0000-0000-0000-000000000001', 'owner-a', 'synthetic-card');
            INSERT INTO manual_invoices (id, owner_id, card_id, period_start, period_end, due_date, total_minor) VALUES ('40000000-0000-0000-0000-000000000002', 'owner-a', '40000000-0000-0000-0000-000000000001', '2026-12-01', '2026-12-31', '2027-01-10', 0);
            INSERT INTO manual_invoice_items (id, owner_id, invoice_id, transaction_id, transaction_revision) VALUES ('40000000-0000-0000-0000-000000000003', 'owner-a', '40000000-0000-0000-0000-000000000002', '50000000-0000-0000-0000-000000000004', 0);
            INSERT INTO manual_finance_cancellations (id, owner_id) VALUES ('40000000-0000-0000-0000-000000000004', 'owner-a');
            INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind) VALUES ('40000000-0000-0000-0000-000000000005', 'owner-a', '2027-01-10', 'synthetic-invoice-payment', 10, 'INVOICE_PAYMENT');
            INSERT INTO manual_invoice_payments (id, owner_id, invoice_id, transaction_id, transaction_revision) VALUES ('40000000-0000-0000-0000-000000000006', 'owner-a', '40000000-0000-0000-0000-000000000002', '40000000-0000-0000-0000-000000000005', 0);
            INSERT INTO ledger_operations (owner_id, id, status, action, payload, transaction_id) VALUES ('owner-a', '90000000-0000-0000-0000-000000000001', 'APPLIED', 'CREATE', '{"synthetic":true}'::jsonb, '00000000-0000-0000-0000-000000000001');
            INSERT INTO ledger_operations (owner_id, id, status) VALUES ('owner-a', '90000000-0000-0000-0000-000000000002', 'CANCELED');
            INSERT INTO ledger_operations (owner_id, id, status, action, payload, transaction_id) VALUES ('owner-a', '90000000-0000-0000-0000-000000000003', 'APPLIED', 'CATEGORY', '{"value":null}'::jsonb, '00000000-0000-0000-0000-000000000001');
            INSERT INTO ledger_operations (owner_id, id, status, action, payload, transaction_id) VALUES ('owner-a', '90000000-0000-0000-0000-000000000004', 'APPLIED', 'ACCOUNT_DELETE', '{"synthetic":true}'::jsonb, NULL);
            INSERT INTO manual_refunds (owner_id, id, original_id, occurred_on, amount_minor, original_date, original_description, original_amount_minor, original_kind, voided_at) VALUES ('owner-a', '85000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-000000000001', '2027-01-01', 50, '2026-12-01', 'synthetic', 123, 'EXPENSE', NULL), ('owner-a', '85000000-0000-0000-0000-000000000002', '00000000-0000-0000-0000-000000000001', '2027-01-02', 20, '2026-12-01', 'synthetic', 123, 'EXPENSE', CURRENT_TIMESTAMP);
            INSERT INTO manual_goals (owner_id,id,name,target_minor,deadline,progress_minor,progress_date,archived,revision) VALUES ('owner-a','86000000-0000-0000-0000-000000000001','synthetic-goal',9007199254740993,'2028-02-29',0,'2026-12-05',true,1), ('owner-a','86000000-0000-0000-0000-000000000002','synthetic-unknown',1,NULL,NULL,NULL,false,0);
            INSERT INTO manual_goal_history (owner_id,goal_id,revision,name,target_minor,deadline,progress_minor,progress_date,archived) VALUES ('owner-a','86000000-0000-0000-0000-000000000001',0,'synthetic-goal',100,NULL,NULL,NULL,false), ('owner-a','86000000-0000-0000-0000-000000000001',1,'synthetic-goal',9007199254740993,'2028-02-29',0,'2026-12-05',true);
            INSERT INTO ledger_operations (owner_id,id,status,action,payload,transaction_id) VALUES ('owner-a','86000000-0000-0000-0000-000000000003','APPLIED','GOAL_UPDATE','{"synthetic":true}'::jsonb,NULL);
            INSERT INTO budget_operation_reservations(owner_id,operation_id,budget_month,category_id,amount_minor,revision) VALUES ('owner-a','87000000-0000-0000-0000-000000000001','2026-12-01','00000000-0000-0000-0000-000000000002',0,7);
            INSERT INTO category_operation_reservations(owner_id,operation_id,action,category_id,revision,name,parent_id) VALUES ('owner-a','88000000-0000-0000-0000-000000000001','CATEGORY_CREATE',NULL,NULL,'synthetic-pending',NULL);
            INSERT INTO category_identity_tombstones(id,owner_id) VALUES ('88000000-0000-0000-0000-000000000002','owner-a');
            INSERT INTO manual_csv_rows (owner_id, external_id, transaction_id) VALUES ('owner-a', 'synthetic-row', '00000000-0000-0000-0000-000000000001');
            INSERT INTO manual_accounts (id, owner_id, name, kind) VALUES ('81000000-0000-0000-0000-000000000001', 'owner-a', 'synthetic-a', 'ACCOUNT'), ('81000000-0000-0000-0000-000000000002', 'owner-a', 'synthetic-b', 'ACCOUNT');
            INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind, account_id) VALUES ('82000000-0000-0000-0000-000000000001', 'owner-a', '2026-01-01', 'synthetic transfer a', 123, 'OWN_TRANSFER', '81000000-0000-0000-0000-000000000001'), ('82000000-0000-0000-0000-000000000002', 'owner-a', '2026-01-01', 'synthetic transfer b', 123, 'OWN_TRANSFER', '81000000-0000-0000-0000-000000000002');
            INSERT INTO transfer_links (owner_id, id, first_id, second_id) VALUES ('owner-a', '83000000-0000-0000-0000-000000000001', '82000000-0000-0000-0000-000000000001', '82000000-0000-0000-0000-000000000002');
            INSERT INTO transfer_members (owner_id, link_id, transaction_id) VALUES ('owner-a', '83000000-0000-0000-0000-000000000001', '82000000-0000-0000-0000-000000000001'), ('owner-a', '83000000-0000-0000-0000-000000000001', '82000000-0000-0000-0000-000000000002');
            INSERT INTO monthly_recurrences (id, owner_id, request_id, original_payload, name, kind, amount_minor, day_of_month, start_month)
            VALUES ('60000000-0000-0000-0000-000000000001', 'owner-a', '60000000-0000-0000-0000-000000000002', jsonb_build_object('name', 'synthetic-rule', 'kind', 'EXPENSE', 'amount', 123, 'day', 31, 'start', '2026-12', 'end', NULL), 'synthetic-rule', 'EXPENSE', 123, 31, '2026-12-01');
            INSERT INTO manual_categories (id, owner_id, name, parent_id) VALUES ('70000000-0000-0000-0000-000000000002', 'owner-a', 'synthetic-child', '70000000-0000-0000-0000-000000000001');
            UPDATE manual_transactions SET category_id = '70000000-0000-0000-0000-000000000001' WHERE id = '00000000-0000-0000-0000-000000000001';
            INSERT INTO reconciliation_sources (id, owner_id) VALUES ('10000000-0000-0000-0000-000000000001', 'owner-a');
            INSERT INTO synthetic_source_bindings (owner_id, source_id, item_id) VALUES ('owner-a', '10000000-0000-0000-0000-000000000001', '60000000-0000-0000-0000-000000000001');
            INSERT INTO reconciliation_captures (id, owner_id, source_id) VALUES ('20000000-0000-0000-0000-000000000001', 'owner-a', '10000000-0000-0000-0000-000000000001');
            INSERT INTO reconciliation_links (id, owner_id, capture_id, manual_transaction_id) VALUES ('30000000-0000-0000-0000-000000000001', 'owner-a', '20000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-000000000001');
            INSERT INTO reconciliation_captures (id, owner_id, source_id, external_account_key, external_record_key, amount_minor, currency, capture_state) VALUES ('20000000-0000-0000-0000-000000000002', 'owner-a', '10000000-0000-0000-0000-000000000001', 'synthetic-account', 'synthetic-record', -123, 'BRL', 'PENDING');
            INSERT INTO synthetic_capture_provenance (owner_id, capture_id, item_id) VALUES ('owner-a', '20000000-0000-0000-0000-000000000002', '60000000-0000-0000-0000-000000000001');
            INSERT INTO reconciliation_captures (id, owner_id, source_id)
            VALUES ('20000000-0000-0000-0000-000000000008', 'owner-a', '10000000-0000-0000-0000-000000000001');
            INSERT INTO synthetic_capture_provenance (owner_id, capture_id, source_id, item_id, item_generation, reader)
            SELECT owner_id, '20000000-0000-0000-0000-000000000008', source_id, item_id, item_generation, 'PERSONAL'
            FROM synthetic_source_bindings WHERE owner_id = 'owner-a';
            INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind, revision)
            VALUES ('00000000-0000-0000-0000-000000000008', 'owner-a', '2026-12-02', 'synthetic', 200, 'EXPENSE', 9007199254740993);
            INSERT INTO reconciliation_links (id, owner_id, capture_id, manual_transaction_id)
            VALUES ('30000000-0000-0000-0000-000000000008', 'owner-a', '20000000-0000-0000-0000-000000000008', '00000000-0000-0000-0000-000000000008');
            INSERT INTO synthetic_decision_receipts
                (owner_id, operation_id, outcome, action, source_id, item_generation, capture_id, event_revision, manual_transaction_id, manual_revision)
            VALUES ('owner-a', '90000000-0000-0000-0000-000000000001', 'APPLIED', 'LINK', '10000000-0000-0000-0000-000000000001',
                    1, '20000000-0000-0000-0000-000000000008', 1, '00000000-0000-0000-0000-000000000008', 9007199254740993);
            INSERT INTO synthetic_decision_receipts (owner_id, operation_id, outcome)
            VALUES ('owner-a', '90000000-0000-0000-0000-000000000002', 'DECLINED');
            INSERT INTO synthetic_personal_evidence (owner_id, source_id, item_id, item_generation, layer, active, revision, expires_at)
            SELECT owner_id, source_id, item_id, item_generation, 'BANK', TRUE, 1, clock_timestamp() + interval '2 hours'
            FROM synthetic_source_bindings WHERE owner_id = 'owner-a';
            UPDATE synthetic_source_bindings SET item_id = '60000000-0000-0000-0000-000000000099' WHERE owner_id = 'owner-a';
            UPDATE synthetic_source_bindings SET item_id = '60000000-0000-0000-0000-000000000001' WHERE owner_id = 'owner-a';
            INSERT INTO synthetic_binding_reviews (owner_id, source_id, item_id, item_generation)
            SELECT owner_id, source_id, item_id, item_generation FROM synthetic_source_bindings WHERE owner_id = 'owner-a';
            INSERT INTO synthetic_capture_rejections (owner_id, capture_id) VALUES ('owner-a', '20000000-0000-0000-0000-000000000002');
            UPDATE synthetic_capture_provenance SET decision_revision=1 WHERE owner_id='owner-a' AND capture_id='20000000-0000-0000-0000-000000000002';
            INSERT INTO synthetic_decision_events (owner_id, capture_id, revision, action) VALUES ('owner-a', '20000000-0000-0000-0000-000000000002', 1, 'REJECT');
            INSERT INTO reconciliation_conflicts (id, owner_id, capture_id, incoming_amount_minor, incoming_currency, incoming_state, review_state, revision) VALUES ('40000000-0000-0000-0000-000000000001', 'owner-a', '20000000-0000-0000-0000-000000000002', -124, 'BRL', 'PENDING', 'ACKNOWLEDGED', 1);
            INSERT INTO reconciliation_conflict_reviews (id, owner_id, conflict_id, revision, action) VALUES ('50000000-0000-0000-0000-000000000001', 'owner-a', '40000000-0000-0000-0000-000000000001', 1, 'ACKNOWLEDGE');
        """)
        cls.sql("gastos_test", "INSERT INTO credential_nonce_registry (owner_id, source_id, key_version, nonce) VALUES ('owner-a', '10000000-0000-0000-0000-000000000001', 42, substring(decode('" + fixture + "','hex') from 2 for 12)); "
                + "INSERT INTO credential_envelopes (owner_id, source_id, key_version, revision, envelope) VALUES ('owner-a', '10000000-0000-0000-0000-000000000001', 42, 1, decode('" + fixture + "','hex'))")

    @classmethod
    def cleanup(cls):
        subprocess.run(["docker", "rm", "-f", "-v", cls.container], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        for p in cls.directory.iterdir():
            if p.is_file():
                p.unlink()
        cls.directory.rmdir()

    @classmethod
    def sql(cls, database, statement):
        return subprocess.run(["docker", "exec", "-e", "PGPASSWORD", cls.container, "psql", "-U", "synthetic", "-d", database, "-tAc", statement], env=cls.env, check=True, text=True, stdout=subprocess.PIPE, stderr=subprocess.PIPE).stdout.strip()

    def call(self, *arguments, env=None, cwd=ROOT):
        return subprocess.run(["java", str(TOOL), *arguments], cwd=cwd, env=env or self.env, capture_output=True, text=True, timeout=35)

    def test_encrypted_roundtrip_wrong_password_tamper_and_existing_destination(self):
        archive = self.directory / "sample.gastosbackup"
        common = ["--container", self.container, "--db-user", "synthetic"]
        result = self.call("backup", *common, "--source-db", "gastos_test", "--output", str(archive))
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertNotIn(b"only-synthetic-fixture", archive.read_bytes())
        result = self.call("backup", *common, "--source-db", "gastos_test", "--output", str(archive))
        self.assertNotEqual(result.returncode, 0, "must not overwrite existing backup")
        wrong = self.env.copy(); wrong["GASTOS_BACKUP_PASSWORD"] = "wrong-password-for-test"
        result = self.call("restore", *common, "--target-db", "wrong_password_db", "--input", str(archive), env=wrong)
        self.assertNotEqual(result.returncode, 0)
        self.assertEqual(self.sql("gastos_test", "SELECT count(*) FROM pg_database WHERE datname='wrong_password_db'"), "0")
        damaged = self.directory / "tampered.gastosbackup"
        content = bytearray(archive.read_bytes()); content[-1] ^= 1; damaged.write_bytes(content)
        result = self.call("restore", *common, "--target-db", "tampered_db", "--input", str(damaged))
        self.assertNotEqual(result.returncode, 0)
        self.assertEqual(self.sql("gastos_test", "SELECT count(*) FROM pg_database WHERE datname='tampered_db'"), "0")
        result = self.call("restore", *common, "--target-db", "restored_db", "--input", str(archive))
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(self.sql("restored_db", "SELECT message FROM evidence WHERE id=1"), "only-synthetic-fixture")
        self.assertEqual(self.sql("restored_db", "SELECT count(*) FROM synthetic_capture_provenance p JOIN synthetic_capture_rejections r ON r.owner_id=p.owner_id AND r.capture_id=p.capture_id WHERE p.owner_id='owner-a' AND p.item_id='60000000-0000-0000-0000-000000000001'"), "1")
        self.assertEqual(self.sql("restored_db", "SELECT p.decision_revision::text || ':' || e.action FROM synthetic_capture_provenance p JOIN synthetic_decision_events e ON e.owner_id=p.owner_id AND e.capture_id=p.capture_id AND e.revision=p.decision_revision WHERE p.owner_id='owner-a' AND p.capture_id='20000000-0000-0000-0000-000000000002'"), "1:REJECT")
        self.assertEqual(self.sql("restored_db", """
            SELECT outcome FROM synthetic_decision_receipts
            WHERE owner_id='owner-a' AND operation_id='90000000-0000-0000-0000-000000000002'
              AND action IS NULL AND capture_id IS NULL AND manual_transaction_id IS NULL
        """), "DECLINED")
        # Undo the generation-1 link after restoring generation 3. Both receipts must remain readable.
        self.sql("restored_db", """
            UPDATE reconciliation_links SET unlinked_at = GREATEST(linked_at, clock_timestamp())
            WHERE owner_id='owner-a' AND id='30000000-0000-0000-0000-000000000008';
            INSERT INTO synthetic_decision_receipts
                (owner_id, operation_id, outcome, action, source_id, item_generation, capture_id, event_revision)
            SELECT owner_id, '90000000-0000-0000-0000-000000000003', 'APPLIED', 'UNLINK', source_id, item_generation,
                   '20000000-0000-0000-0000-000000000008', 2 FROM synthetic_reviewed_bindings WHERE owner_id='owner-a';
        """)
        self.assertEqual(self.sql("restored_db", """
            SELECT string_agg(concat_ws(':', right(operation_id::text, 2), item_generation, e.revision, e.action, manual_revision),
                              ',' ORDER BY e.revision)
            FROM synthetic_decision_receipts r JOIN synthetic_decision_events e
              ON (e.owner_id, e.capture_id, e.revision, e.action) = (r.owner_id, r.capture_id, r.event_revision, r.action)
            WHERE r.owner_id='owner-a' AND r.capture_id='20000000-0000-0000-0000-000000000008' AND outcome='APPLIED'
        """), "01:1:1:LINK:9007199254740993,03:3:2:UNLINK")
        self.sql("restored_db", """
            INSERT INTO reconciliation_captures (id, owner_id, source_id)
            VALUES ('20000000-0000-0000-0000-000000000009', 'owner-a', '10000000-0000-0000-0000-000000000001');
            INSERT INTO synthetic_capture_provenance (owner_id, capture_id, source_id, item_id, item_generation, reader)
            SELECT owner_id, '20000000-0000-0000-0000-000000000009', source_id, item_id, item_generation, 'PERSONAL'
            FROM synthetic_reviewed_bindings WHERE owner_id = 'owner-a';
            INSERT INTO reconciliation_links (id, owner_id, capture_id, manual_transaction_id)
            VALUES ('30000000-0000-0000-0000-000000000009', 'owner-a', '20000000-0000-0000-0000-000000000009', '00000000-0000-0000-0000-000000000001');
            UPDATE reconciliation_links SET unlinked_at = GREATEST(linked_at, clock_timestamp())
            WHERE owner_id = 'owner-a' AND id = '30000000-0000-0000-0000-000000000009';
        """)
        self.assertEqual(self.sql("restored_db", """
            SELECT string_agg(revision::text || ':' || action, ',' ORDER BY revision)
            FROM synthetic_decision_events WHERE owner_id = 'owner-a' AND capture_id = '20000000-0000-0000-0000-000000000009'
        """), "1:LINK,2:UNLINK")
        self.assertEqual(self.sql("restored_db", "SELECT amount_minor::text FROM monthly_category_budgets WHERE owner_id='owner-a'"), "0")
        self.assertEqual(self.sql("restored_db", "SELECT name || ':' || total_minor::text || ':' || part_count::text || ':' || (original_payload->>'total') FROM installment_plans WHERE owner_id='owner-a'"), "synthetic-plan:100:3:100")
        self.assertEqual(self.sql("restored_db", "SELECT token::text FROM installment_owner_tokens WHERE owner_id='owner-a'"), "50000000-0000-0000-0000-000000000003")
        self.assertEqual(self.sql("restored_db", "SELECT part_number::text || ':' || manual_transaction_id::text FROM installment_links WHERE owner_id='owner-a' AND unlinked_at IS NULL"), "1:50000000-0000-0000-0000-000000000004")
        self.assertEqual(self.sql("restored_db", "SELECT count(*) FROM installment_link_cancellations WHERE owner_id='owner-a' AND id='50000000-0000-0000-0000-000000000006'"), "1")
        self.assertEqual(self.sql("restored_db", "SELECT total_minor::text || ':' || due_date::text FROM manual_invoices WHERE owner_id='owner-a'"), "0:2027-01-10")
        self.assertEqual(self.sql("restored_db", "SELECT count(*) FROM manual_invoice_items WHERE owner_id='owner-a' AND unlinked_at IS NULL"), "1")
        self.assertEqual(self.sql("restored_db", "SELECT count(*) FROM manual_finance_cancellations WHERE owner_id='owner-a'"), "1")
        self.assertEqual(self.sql("restored_db", "SELECT transaction_id::text FROM manual_invoice_payments WHERE owner_id='owner-a' AND unlinked_at IS NULL"), "40000000-0000-0000-0000-000000000005")
        self.assertEqual(self.sql("restored_db", "SELECT count(*) FROM ledger_operations WHERE owner_id='owner-a' AND status IN ('APPLIED', 'CANCELED')"), "5")
        self.assertEqual(self.sql("restored_db", "SELECT metadata_revision::text FROM manual_accounts WHERE name='synthetic-account'"), "3")
        self.assertEqual(self.sql("restored_db", "SELECT count(*)::text || ':' || sum(amount_minor)::text FROM manual_refunds WHERE owner_id='owner-a' AND voided_at IS NULL"), "1:50")
        self.assertEqual(self.sql("restored_db", "SELECT count(*) FROM manual_refunds WHERE owner_id='owner-a' AND voided_at IS NOT NULL"), "1")
        self.assertEqual(self.sql("restored_db", "SELECT original_description || ':' || original_date::text || ':' || original_amount_minor::text || ':' || original_kind FROM manual_refunds WHERE owner_id='owner-a' AND voided_at IS NOT NULL"), "synthetic:2026-12-01:123:EXPENSE")
        self.assertEqual(self.sql("restored_db", "SELECT target_minor::text || ':' || progress_minor::text || ':' || progress_date::text || ':' || archived::text FROM manual_goals WHERE owner_id='owner-a' AND name='synthetic-goal'"), "9007199254740993:0:2026-12-05:true")
        self.assertEqual(self.sql("restored_db", "SELECT count(*) FROM manual_goals WHERE owner_id='owner-a' AND progress_minor IS NULL AND progress_date IS NULL"), "1")
        self.assertEqual(self.sql("restored_db", "SELECT count(*) FROM manual_goal_history WHERE owner_id='owner-a'"), "2")
        self.assertEqual(self.sql("restored_db", "SELECT count(*) FROM ledger_operations WHERE owner_id='owner-a' AND action='GOAL_UPDATE'"), "1")
        self.assertEqual(self.sql("restored_db", "SELECT budget_month::text || ':' || amount_minor::text || ':' || revision::text FROM budget_operation_reservations WHERE owner_id='owner-a'"), "2026-12-01:0:7")
        self.assertEqual(self.sql("restored_db", "SELECT name FROM category_operation_reservations WHERE owner_id='owner-a'"), "synthetic-pending")
        self.assertEqual(self.sql("restored_db", "SELECT count(*) FROM category_identity_tombstones WHERE id='88000000-0000-0000-0000-000000000002'"), "1")
        self.assertEqual(self.sql("restored_db", "SELECT key_id::text || ':' || encode(secret, 'hex') FROM account_commitment_keys WHERE owner_id='owner-a'"), "84000000-0000-0000-0000-000000000001:" + "ab" * 32)
        self.assertEqual(self.sql("restored_db", "SELECT payload::text FROM ledger_operations WHERE owner_id='owner-a' AND action='CATEGORY'"), '{"value": null}')
        self.assertEqual(self.sql("restored_db", "SELECT transaction_id::text FROM manual_csv_rows WHERE owner_id='owner-a' AND external_id='synthetic-row'"), "00000000-0000-0000-0000-000000000001")
        self.assertEqual(self.sql("restored_db", "SELECT count(*) FROM transfer_members WHERE owner_id='owner-a' AND unlinked_at IS NULL"), "2")
        self.assertEqual(self.sql("restored_db", "SELECT name || ':' || amount_minor::text || ':' || day_of_month::text || ':' || (original_payload->>'amount') FROM monthly_recurrences WHERE owner_id='owner-a'"), "synthetic-rule:123:31:123")
        self.assertEqual(self.sql("restored_db", "SELECT a.name FROM manual_transactions t JOIN manual_accounts a ON a.id=t.account_id AND a.owner_id=t.owner_id WHERE a.name='synthetic-account'"), "synthetic-account")
        self.assertEqual(self.sql("restored_db", "SELECT balance_minor::text || ':' || balance_date::text || ':' || balance_revision::text FROM manual_accounts WHERE name='synthetic-account'"), "-1250:2026-12-01:1")
        self.assertEqual(self.sql("restored_db", "SELECT c.name FROM manual_transactions t JOIN manual_categories c ON c.id=t.category_id AND c.owner_id=t.owner_id"), "synthetic-category")
        self.assertEqual(self.sql("restored_db", "SELECT p.name FROM manual_categories c JOIN manual_categories p ON c.parent_id=p.id AND c.owner_id=p.owner_id WHERE c.name='synthetic-child'"), "synthetic-category")
        self.assertEqual(self.sql("restored_db", "SELECT count(*) FROM reconciliation_links WHERE unlinked_at IS NULL"), "1")
        self.assertEqual(self.sql("restored_db", "SELECT count(*) FROM synthetic_source_bindings WHERE owner_id='owner-a'"), "1")
        self.assertEqual(self.sql("restored_db", """
            SELECT string_agg(item_generation::text || ':' || right(item_id::text, 2) || ':' ||
                              coalesce(right(previous_item_id::text, 2), '-'), ',' ORDER BY item_generation)
            FROM synthetic_binding_history WHERE owner_id = 'owner-a'
        """), "1:01:-,2:99:01,3:01:99")
        self.assertEqual(self.sql("restored_db", """
            SELECT string_agg(coalesce(item_generation::text, '?'), ',' ORDER BY capture_id)
            FROM synthetic_capture_provenance WHERE owner_id = 'owner-a'
        """), "?,1,3")
        self.assertEqual(self.sql("restored_db", "SELECT item_generation FROM synthetic_reviewed_bindings WHERE owner_id='owner-a'"), "3")
        self.assertEqual(self.sql("restored_db", "SELECT item_generation FROM synthetic_personal_evidence WHERE owner_id='owner-a'"), "1")
        self.sql("restored_db", "UPDATE synthetic_source_bindings SET item_id = '60000000-0000-0000-0000-000000000099' WHERE owner_id = 'owner-a'")
        self.assertEqual(self.sql("restored_db", "SELECT max(item_generation) FROM synthetic_binding_history WHERE owner_id='owner-a'"), "4")
        self.assertEqual(self.sql("restored_db", "SELECT count(*) FROM synthetic_reviewed_bindings WHERE owner_id='owner-a'"), "0")
        restored_envelope = self.sql("restored_db", "SELECT encode(envelope, 'hex') FROM credential_envelopes WHERE owner_id='owner-a'")
        verified = subprocess.run(["java", "-cp", self.probe_classes.name, "CredentialBackupProbe", "verify"], input=restored_envelope, capture_output=True, text=True, timeout=15)
        self.assertEqual(verified.returncode, 0, "synthetic envelope recovery failed")
        self.assertEqual(verified.stdout, "ok")
        self.assertEqual(self.sql("restored_db", "SELECT count(*) FROM credential_nonce_registry WHERE key_version=42"), "1")
        self.assertEqual(self.sql("restored_db", "SELECT count(*) FROM reconciliation_conflict_reviews WHERE action='ACKNOWLEDGE'"), "1")
        self.assertEqual(self.sql("restored_db", "SELECT review_state || ':' || revision::text FROM reconciliation_conflicts WHERE owner_id='owner-a'"), "ACKNOWLEDGED:1")
        self.assertEqual(self.sql("restored_db", "SELECT amount_minor::text || ':' || currency || ':' || capture_state FROM reconciliation_captures WHERE external_record_key='synthetic-record'"), "-123:BRL:PENDING")
        with self.assertRaises(subprocess.CalledProcessError):
            self.sql("restored_db", "INSERT INTO reconciliation_captures (id, owner_id, source_id, external_account_key, external_record_key, capture_state) VALUES ('20000000-0000-0000-0000-000000000003', 'owner-a', '10000000-0000-0000-0000-000000000001', 'synthetic-account', 'synthetic-record', 'PENDING')")
        self.assertEqual(self.sql("restored_db", "SELECT local_consent_active::text || ':' || local_consent_revision::text FROM reconciliation_sources WHERE owner_id='owner-a'"), "false:0")
        with self.assertRaises(subprocess.CalledProcessError):
            self.sql("restored_db", "INSERT INTO reconciliation_links (id, owner_id, capture_id, manual_transaction_id) VALUES ('30000000-0000-0000-0000-000000000002', 'owner-a', '20000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-000000000001')")
        result = self.call("restore", *common, "--target-db", "gastos_test", "--input", str(archive))
        self.assertNotEqual(result.returncode, 0, "must not modify existing database")
        self.assertEqual(self.sql("gastos_test", "SELECT message FROM evidence WHERE id=1"), "only-synthetic-fixture")
        result = self.call("backup", *common, "--source-db", "gastos_test", "--output", str(ROOT / "should-not-exist.gastosbackup"))
        self.assertNotEqual(result.returncode, 0, "must reject output under repository")
        self.assertFalse((ROOT / "should-not-exist.gastosbackup").exists())

    def test_other_git_working_directory_cannot_target_actual_project(self):
        other = self.directory / "other-repository"
        other.mkdir()
        subprocess.run(["git", "init", "-q", str(other)], check=True)
        accidental = ROOT / ("synthetic-forbidden-" + uuid.uuid4().hex + ".gastosbackup")
        try:
            result = self.call("backup", "--container", self.container, "--db-user", "synthetic", "--source-db", "gastos_test", "--output", str(accidental), cwd=other)
            self.assertNotEqual(result.returncode, 0)
            self.assertFalse(accidental.exists())
        finally:
            if accidental.exists(): accidental.unlink()
            if not other.resolve().is_relative_to(self.directory.resolve()): raise RuntimeError("Invalid test cleanup path")
            shutil.rmtree(other)

    def test_watchdog_stops_really_blocking_process(self):
        classes = self.directory / "probe-classes"
        classes.mkdir()
        try:
            probe = pathlib.Path(__file__).parent / "TimeoutProbe.java"
            subprocess.run(["javac", "-d", str(classes), str(TOOL), str(probe)], cwd=ROOT, check=True, capture_output=True, text=True, timeout=30)
            environment = self.env.copy(); environment["GASTOS_BACKUP_TIMEOUT_SECONDS"] = "2"
            result = subprocess.run(["java", "-cp", str(classes), "TimeoutProbe"], cwd=ROOT, env=environment, capture_output=True, text=True, timeout=15)
            self.assertEqual(result.returncode, 0, result.stderr)
            self.assertIn("watchdog stopped a blocking process", result.stdout)
        finally:
            if not classes.resolve().is_relative_to(self.directory.resolve()): raise RuntimeError("Invalid test cleanup path")
            for file in classes.iterdir(): file.unlink()
            classes.rmdir()


if __name__ == "__main__":
    unittest.main()
