package br.com.acompanhamento.ledger;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.sql.DriverManager;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;

class MigrationTest {
    @Test
    void upgradesThirtyThreeWithoutInventingOperationIdsForExistingEvents() throws Exception {
        String url = System.getenv("TEST_DB_URL"), user = System.getenv("TEST_DB_USERNAME"), password = System.getenv("TEST_DB_PASSWORD");
        if (url == null || !url.endsWith("/gastos_test")) throw new IllegalStateException("Expected dedicated test database");
        String schema = "decision_receipts_" + UUID.randomUUID().toString().replace("-", "");
        try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) {
            try {
                Flyway.configure().dataSource(url, user, password).schemas(schema).target("33").load().migrate();
                sql.execute("SET search_path TO " + schema);
                sql.executeUpdate("INSERT INTO reconciliation_sources (id, owner_id) VALUES (gen_random_uuid(), 'owner-a')");
                sql.executeUpdate("INSERT INTO reconciliation_captures (id, owner_id, source_id) SELECT gen_random_uuid(), owner_id, id FROM reconciliation_sources");
                sql.executeUpdate("INSERT INTO synthetic_capture_provenance (owner_id, capture_id, item_id, decision_revision) "
                        + "SELECT owner_id, id, gen_random_uuid(), 1 FROM reconciliation_captures");
                sql.executeUpdate("INSERT INTO synthetic_capture_rejections (owner_id, capture_id) SELECT owner_id, id FROM reconciliation_captures");
                sql.executeUpdate("INSERT INTO synthetic_decision_events (owner_id, capture_id, revision, action) "
                        + "SELECT owner_id, id, 1, 'REJECT' FROM reconciliation_captures");
                var upgrade = Flyway.configure().dataSource(url, user, password).schemas(schema).target("34").load();
                assertEquals(1, upgrade.migrate().migrationsExecuted);
                assertEquals(0, upgrade.migrate().migrationsExecuted);
                try (var rows = sql.executeQuery("""
                        SELECT count(*), (SELECT count(*) FROM synthetic_decision_receipts)
                        FROM synthetic_decision_events JOIN synthetic_capture_rejections USING (owner_id, capture_id)
                        WHERE revision = 1 AND action = 'REJECT'
                        """)) {
                    org.junit.jupiter.api.Assertions.assertTrue(rows.next());
                    assertEquals(1, rows.getInt(1));
                    assertEquals(0, rows.getInt(2));
                }
            } finally {
                sql.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
            }
        }
    }

    @Test
    void upgradesThirtyTwoWithoutReassigningPriorCapturesAndEvidence() throws Exception {
        String url = System.getenv("TEST_DB_URL"), user = System.getenv("TEST_DB_USERNAME"), password = System.getenv("TEST_DB_PASSWORD");
        if (url == null || !url.endsWith("/gastos_test")) throw new IllegalStateException("Expected dedicated test database");
        String schema = "synthetic_generations_" + UUID.randomUUID().toString().replace("-", "");
        try {
            Flyway.configure().dataSource(url, user, password).schemas(schema).target("32").load().migrate();
            try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) {
                sql.execute("SET search_path TO " + schema);
                sql.executeUpdate("INSERT INTO reconciliation_sources (id, owner_id) VALUES ('00000000-0000-0000-0000-000000000001', 'owner-a')");
                sql.executeUpdate("INSERT INTO synthetic_source_bindings (owner_id, source_id, item_id) VALUES ('owner-a','00000000-0000-0000-0000-000000000001','00000000-0000-0000-0000-000000000003')");
                sql.executeUpdate("INSERT INTO synthetic_personal_evidence (owner_id, source_id, item_id, layer, active, revision, expires_at) "
                        + "SELECT owner_id, source_id, item_id, 'BANK', TRUE, 4, clock_timestamp() + interval '1 hour' FROM synthetic_source_bindings");
                sql.executeUpdate("INSERT INTO reconciliation_captures (id, owner_id, source_id) VALUES ('00000000-0000-0000-0000-000000000002', 'owner-a', '00000000-0000-0000-0000-000000000001')");
                sql.executeUpdate("INSERT INTO synthetic_capture_provenance (owner_id, capture_id, item_id, decision_revision) VALUES ('owner-a','00000000-0000-0000-0000-000000000002','00000000-0000-0000-0000-000000000003', 1)");
                sql.executeUpdate("INSERT INTO synthetic_capture_rejections (owner_id, capture_id) VALUES ('owner-a','00000000-0000-0000-0000-000000000002')");
                sql.executeUpdate("INSERT INTO synthetic_decision_events (owner_id, capture_id, revision, action) VALUES ('owner-a','00000000-0000-0000-0000-000000000002', 1, 'REJECT')");
                var migration = Flyway.configure().dataSource(url, user, password).schemas(schema).target("33").load();
                assertEquals(1, migration.migrate().migrationsExecuted);
                assertEquals(0, migration.migrate().migrationsExecuted);
                try (var rows = sql.executeQuery("""
                        SELECT (SELECT count(*) FROM synthetic_binding_history h
                                   JOIN synthetic_source_bindings b USING (owner_id, source_id, item_id, item_generation)
                                   WHERE h.item_generation = 1 AND h.prior_history_unknown AND h.previous_item_id IS NULL),
                               (SELECT count(*) FROM synthetic_reviewed_bindings),
                               (SELECT count(*) FROM synthetic_personal_evidence WHERE item_generation IS NULL AND active AND revision = 4),
                               (SELECT count(*) FROM synthetic_capture_provenance p
                                   JOIN synthetic_capture_rejections r USING (owner_id, capture_id)
                                   JOIN synthetic_decision_events e USING (owner_id, capture_id)
                                   WHERE p.item_generation IS NULL AND p.source_id IS NULL AND p.reader IS NULL
                                     AND p.decision_revision = e.revision AND e.action = 'REJECT')
                        """)) {
                    org.junit.jupiter.api.Assertions.assertTrue(rows.next());
                    assertEquals(1, rows.getInt(1));
                    assertEquals(0, rows.getInt(2));
                    assertEquals(1, rows.getInt(3));
                    assertEquals(1, rows.getInt(4));
                }
                sql.executeUpdate("UPDATE synthetic_source_bindings SET item_id = '00000000-0000-0000-0000-000000000004'");
                try (var rows = sql.executeQuery("SELECT count(*) FROM synthetic_binding_history WHERE item_generation = 2 "
                        + "AND previous_item_id = '00000000-0000-0000-0000-000000000003' AND NOT prior_history_unknown")) {
                    org.junit.jupiter.api.Assertions.assertTrue(rows.next());
                    assertEquals(1, rows.getInt(1));
                }
                // Saturation is unreachable by iterating the normal API. Seed it only in this disposable schema.
                sql.execute("ALTER TABLE synthetic_source_bindings DISABLE TRIGGER synthetic_binding_transition");
                sql.executeUpdate("UPDATE synthetic_source_bindings SET item_generation = 9223372036854775807");
                sql.execute("ALTER TABLE synthetic_source_bindings ENABLE TRIGGER synthetic_binding_transition");
                org.junit.jupiter.api.Assertions.assertThrows(java.sql.SQLException.class, () ->
                        sql.executeUpdate("UPDATE synthetic_source_bindings SET item_id = '00000000-0000-0000-0000-000000000003'"));
                try (var rows = sql.executeQuery("SELECT item_generation, (SELECT count(*) FROM synthetic_binding_history) "
                        + "FROM synthetic_source_bindings WHERE item_id = '00000000-0000-0000-0000-000000000004'")) {
                    org.junit.jupiter.api.Assertions.assertTrue(rows.next());
                    assertEquals(Long.MAX_VALUE, rows.getLong(1));
                    assertEquals(2, rows.getInt(2));
                }
            }
        } finally {
            try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) {
                sql.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
            }
        }
    }

    @Test
    void upgradesThirtyOneWithoutInventingRejectionHistory() throws Exception {
        String url = System.getenv("TEST_DB_URL"), user = System.getenv("TEST_DB_USERNAME"), password = System.getenv("TEST_DB_PASSWORD");
        if (url == null || !url.endsWith("/gastos_test")) throw new IllegalStateException("Expected dedicated test database");
        String schema = "synthetic_rejections_" + UUID.randomUUID().toString().replace("-", "");
        try {
            Flyway.configure().dataSource(url, user, password).schemas(schema).target("31").load().migrate();
            try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) {
                sql.execute("SET search_path TO " + schema);
                sql.executeUpdate("INSERT INTO reconciliation_sources (id, owner_id) VALUES ('00000000-0000-0000-0000-000000000001', 'owner-a')");
                sql.executeUpdate("INSERT INTO reconciliation_captures (id, owner_id, source_id) VALUES ('00000000-0000-0000-0000-000000000002', 'owner-a', '00000000-0000-0000-0000-000000000001')");
                sql.executeUpdate("INSERT INTO synthetic_capture_provenance (owner_id, capture_id, item_id) VALUES ('owner-a','00000000-0000-0000-0000-000000000002','00000000-0000-0000-0000-000000000003')");
                sql.executeUpdate("INSERT INTO synthetic_capture_rejections (owner_id, capture_id) VALUES ('owner-a','00000000-0000-0000-0000-000000000002')");
                sql.executeUpdate("INSERT INTO reconciliation_captures (id, owner_id, source_id) VALUES ('00000000-0000-0000-0000-000000000004', 'owner-a', '00000000-0000-0000-0000-000000000001')");
                sql.executeUpdate("INSERT INTO synthetic_capture_provenance (owner_id, capture_id, item_id) VALUES ('owner-a','00000000-0000-0000-0000-000000000004','00000000-0000-0000-0000-000000000003')");
                sql.executeUpdate("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind) VALUES ('00000000-0000-0000-0000-000000000005', 'owner-a', '2026-12-01', 'synthetic', 100, 'EXPENSE')");
                sql.executeUpdate("INSERT INTO reconciliation_links (id, owner_id, capture_id, manual_transaction_id) VALUES ('00000000-0000-0000-0000-000000000006', 'owner-a', '00000000-0000-0000-0000-000000000004', '00000000-0000-0000-0000-000000000005')");
                assertEquals(1, Flyway.configure().dataSource(url, user, password).schemas(schema).target("32").load().migrate().migrationsExecuted);
                assertEquals(0, Flyway.configure().dataSource(url, user, password).schemas(schema).target("32").load().migrate().migrationsExecuted);
                try (var rows = sql.executeQuery("SELECT decision_revision, prior_decision_history_unknown, (SELECT count(*) FROM synthetic_capture_rejections), (SELECT count(*) FROM synthetic_decision_events), (SELECT count(*) FROM reconciliation_links) FROM synthetic_capture_provenance ORDER BY capture_id")) {
                    org.junit.jupiter.api.Assertions.assertTrue(rows.next());
                    assertEquals(0L, rows.getLong(1)); assertEquals(true, rows.getBoolean(2)); assertEquals(1, rows.getInt(3)); assertEquals(0, rows.getInt(4));
                    org.junit.jupiter.api.Assertions.assertTrue(rows.next());
                    assertEquals(0L, rows.getLong(1)); assertEquals(true, rows.getBoolean(2)); assertEquals(1, rows.getInt(5));
                }
            }
        } finally { try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) { sql.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE"); } }
    }
    @Test
    void upgradesThirtyWithoutAttributingExistingCaptures() throws Exception {
        String url = System.getenv("TEST_DB_URL"), user = System.getenv("TEST_DB_USERNAME"), password = System.getenv("TEST_DB_PASSWORD");
        if (url == null || !url.endsWith("/gastos_test")) throw new IllegalStateException("Expected dedicated test database");
        String schema = "synthetic_decisions_" + UUID.randomUUID().toString().replace("-", "");
        try {
            Flyway.configure().dataSource(url, user, password).schemas(schema).target("30").load().migrate();
            try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) {
                sql.execute("SET search_path TO " + schema);
                sql.executeUpdate("INSERT INTO reconciliation_sources (id, owner_id) VALUES ('00000000-0000-0000-0000-000000000001', 'owner-a')");
                sql.executeUpdate("INSERT INTO reconciliation_captures (id, owner_id, source_id) VALUES ('00000000-0000-0000-0000-000000000002', 'owner-a', '00000000-0000-0000-0000-000000000001')");
                assertEquals(1, Flyway.configure().dataSource(url, user, password).schemas(schema).target("31").load().migrate().migrationsExecuted);
                assertEquals(0, Flyway.configure().dataSource(url, user, password).schemas(schema).target("31").load().migrate().migrationsExecuted);
                try (var rows = sql.executeQuery("SELECT (SELECT count(*) FROM reconciliation_captures), (SELECT count(*) FROM synthetic_capture_provenance), (SELECT count(*) FROM synthetic_capture_rejections)")) {
                    org.junit.jupiter.api.Assertions.assertTrue(rows.next());
                    assertEquals(1, rows.getInt(1)); assertEquals(0, rows.getInt(2)); assertEquals(0, rows.getInt(3));
                }
            }
        } finally { try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) { sql.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE"); } }
    }
    @Test
    void upgradesVersionTwentyNineWithoutInventingPersonalEvidence() throws Exception {
        String url = System.getenv("TEST_DB_URL"), user = System.getenv("TEST_DB_USERNAME"), password = System.getenv("TEST_DB_PASSWORD");
        if (url == null || !url.endsWith("/gastos_test")) throw new IllegalStateException("Expected dedicated test database");
        String schema = "personal_evidence_" + UUID.randomUUID().toString().replace("-", "");
        try {
            Flyway.configure().dataSource(url, user, password).schemas(schema).target("29").load().migrate();
            try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) {
                sql.execute("SET search_path TO " + schema);
                sql.executeUpdate("INSERT INTO reconciliation_sources (id, owner_id) VALUES ('00000000-0000-0000-0000-000000000001', 'owner-a')");
                sql.executeUpdate("INSERT INTO synthetic_source_bindings (owner_id, source_id, item_id) VALUES ('owner-a','00000000-0000-0000-0000-000000000001','00000000-0000-0000-0000-000000000002')");
                assertEquals(1, Flyway.configure().dataSource(url, user, password).schemas(schema).target("30").load().migrate().migrationsExecuted);
                assertEquals(0, Flyway.configure().dataSource(url, user, password).schemas(schema).target("30").load().migrate().migrationsExecuted);
                try (var rows = sql.executeQuery("SELECT (SELECT count(*) FROM synthetic_personal_evidence), (SELECT count(*) FROM synthetic_source_bindings)")) {
                    org.junit.jupiter.api.Assertions.assertTrue(rows.next());
                    assertEquals(0L, rows.getLong(1));
                    assertEquals(1L, rows.getLong(2));
                }
            }
        } finally { try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) { sql.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE"); } }
    }
    @Test
    void upgradesVersionTwentyEightCategoriesAndKeepsIdentities() throws Exception {
        String url=System.getenv("TEST_DB_URL"),user=System.getenv("TEST_DB_USERNAME"),password=System.getenv("TEST_DB_PASSWORD");
        if(url==null || !url.endsWith("/gastos_test"))throw new IllegalStateException("Expected dedicated test database");
        String schema="category_ops_"+UUID.randomUUID().toString().replace("-","");
        try {
            Flyway.configure().dataSource(url,user,password).schemas(schema).target("28").load().migrate();
            try(var connection=DriverManager.getConnection(url,user,password);var sql=connection.createStatement()){
                sql.execute("SET search_path TO "+schema);
                sql.executeUpdate("INSERT INTO manual_categories(owner_id,id,name) VALUES ('owner-a','00000000-0000-0000-0000-000000000001','synthetic')");
                assertEquals(1,Flyway.configure().dataSource(url,user,password).schemas(schema).target("29").load().migrate().migrationsExecuted);
                assertEquals(0,Flyway.configure().dataSource(url,user,password).schemas(schema).target("29").load().migrate().migrationsExecuted);
                sql.executeUpdate("UPDATE manual_categories SET name='synthetic edit' WHERE id='00000000-0000-0000-0000-000000000001'");
                try(var rows=sql.executeQuery("SELECT revision,(SELECT count(*) FROM category_identity_tombstones) FROM manual_categories")){org.junit.jupiter.api.Assertions.assertTrue(rows.next());assertEquals(1L,rows.getLong(1));assertEquals(1L,rows.getLong(2));}
            }
        } finally {try(var connection=DriverManager.getConnection(url,user,password);var sql=connection.createStatement()){sql.execute("DROP SCHEMA IF EXISTS "+schema+" CASCADE");}}
    }
    @Test
    void upgradesVersionTwentySevenToDurableBudgets() throws Exception {
        String url=System.getenv("TEST_DB_URL"), user=System.getenv("TEST_DB_USERNAME"), password=System.getenv("TEST_DB_PASSWORD");
        if(url==null || !url.endsWith("/gastos_test")) throw new IllegalStateException("Expected dedicated test database");
        String schema="budget_ops_"+UUID.randomUUID().toString().replace("-","");
        try {
            Flyway.configure().dataSource(url,user,password).schemas(schema).target("27").load().migrate();
            try(var connection=DriverManager.getConnection(url,user,password);var sql=connection.createStatement()) {
                sql.execute("SET search_path TO "+schema);
                sql.executeUpdate("INSERT INTO manual_categories(owner_id,id,name) VALUES ('owner-a','00000000-0000-0000-0000-000000000001','synthetic')");
                sql.executeUpdate("INSERT INTO monthly_category_budgets(owner_id,category_id,budget_month,amount_minor,revision) VALUES ('owner-a','00000000-0000-0000-0000-000000000001','2026-12-01',NULL,7)");
                sql.executeUpdate("INSERT INTO ledger_operations(owner_id,id,status) VALUES ('owner-a','00000000-0000-0000-0000-000000000002','CANCELED')");
                assertEquals(1,Flyway.configure().dataSource(url,user,password).schemas(schema).target("28").load().migrate().migrationsExecuted);
                assertEquals(0,Flyway.configure().dataSource(url,user,password).schemas(schema).target("28").load().migrate().migrationsExecuted);
                try(var rows=sql.executeQuery("SELECT revision,amount_minor FROM monthly_category_budgets")){org.junit.jupiter.api.Assertions.assertTrue(rows.next());assertEquals(7L,rows.getLong(1));org.junit.jupiter.api.Assertions.assertNull(rows.getObject(2));}
                try(var rows=sql.executeQuery("SELECT status FROM ledger_operations")){org.junit.jupiter.api.Assertions.assertTrue(rows.next());assertEquals("CANCELED",rows.getString(1));}
            }
        } finally {try(var connection=DriverManager.getConnection(url,user,password);var sql=connection.createStatement()){sql.execute("DROP SCHEMA IF EXISTS "+schema+" CASCADE");}}
    }
    @Test
    void upgradesVersionTwentySixToGoalsPreservingLedger() throws Exception {
        String url = System.getenv("TEST_DB_URL"), user = System.getenv("TEST_DB_USERNAME"), password = System.getenv("TEST_DB_PASSWORD");
        if (url == null || !url.endsWith("/gastos_test")) throw new IllegalStateException("Expected dedicated test database");
        String schema = "goals_" + UUID.randomUUID().toString().replace("-", "");
        try {
            Flyway.configure().dataSource(url, user, password).schemas(schema).target("26").load().migrate();
            try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) {
                sql.execute("SET search_path TO " + schema);
                sql.executeUpdate("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind) VALUES ('00000000-0000-0000-0000-000000000001', 'owner-a', '2026-01-01', 'synthetic', 123, 'EXPENSE')");
                assertEquals(1, Flyway.configure().dataSource(url, user, password).schemas(schema).target("27").load().migrate().migrationsExecuted);
                assertEquals(0, Flyway.configure().dataSource(url, user, password).schemas(schema).target("27").load().migrate().migrationsExecuted);
                try (var rows = sql.executeQuery("SELECT (SELECT amount_minor FROM manual_transactions WHERE owner_id = 'owner-a'), (SELECT count(*) FROM manual_goals)")) { org.junit.jupiter.api.Assertions.assertTrue(rows.next()); assertEquals(123L, rows.getLong(1)); assertEquals(0L, rows.getLong(2)); }
            }
        } finally { try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) { sql.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE"); } }
    }
    @Test
    void upgradesVersionTwentyFiveWithoutInventingRefunds() throws Exception {
        String url = System.getenv("TEST_DB_URL"), user = System.getenv("TEST_DB_USERNAME"), password = System.getenv("TEST_DB_PASSWORD");
        if (url == null || !url.endsWith("/gastos_test")) throw new IllegalStateException("Expected dedicated test database");
        String schema = "refund_" + UUID.randomUUID().toString().replace("-", "");
        try {
            Flyway.configure().dataSource(url, user, password).schemas(schema).target("25").load().migrate();
            try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) {
                sql.execute("SET search_path TO " + schema);
                sql.executeUpdate("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind) VALUES ('00000000-0000-0000-0000-000000000001', 'owner-a', '2026-01-01', 'synthetic', 123, 'EXPENSE')");
                assertEquals(1, Flyway.configure().dataSource(url, user, password).schemas(schema).target("26").load().migrate().migrationsExecuted);
                assertEquals(0, Flyway.configure().dataSource(url, user, password).schemas(schema).target("26").load().migrate().migrationsExecuted);
                try (var rows = sql.executeQuery("SELECT (SELECT amount_minor FROM manual_transactions WHERE owner_id = 'owner-a'), (SELECT count(*) FROM manual_refunds)")) { org.junit.jupiter.api.Assertions.assertTrue(rows.next()); assertEquals(123L, rows.getLong(1)); assertEquals(0L, rows.getLong(2)); }
            }
        } finally { try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) { sql.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE"); } }
    }
    @Test
    void upgradesVersionTwentyFourAccountsToDurableOperations() throws Exception {
        String url = System.getenv("TEST_DB_URL"), user = System.getenv("TEST_DB_USERNAME"), password = System.getenv("TEST_DB_PASSWORD");
        if (url == null || !url.endsWith("/gastos_test")) throw new IllegalStateException("Expected dedicated test database");
        String schema = "account_ops_" + UUID.randomUUID().toString().replace("-", "");
        try {
            Flyway.configure().dataSource(url, user, password).schemas(schema).target("24").load().migrate();
            try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) {
                sql.execute("SET search_path TO " + schema);
                sql.executeUpdate("INSERT INTO manual_accounts (id, owner_id, name, kind, balance_minor, balance_date, balance_revision) VALUES ('00000000-0000-0000-0000-000000000001', 'owner-a', 'synthetic', 'ACCOUNT', -123, '2026-01-01', 7)");
                sql.executeUpdate("INSERT INTO ledger_operations (owner_id, id, status) VALUES ('owner-a', '00000000-0000-0000-0000-000000000002', 'CANCELED')");
                assertEquals(1, Flyway.configure().dataSource(url, user, password).schemas(schema).target("25").load().migrate().migrationsExecuted);
                assertEquals(0, Flyway.configure().dataSource(url, user, password).schemas(schema).target("25").load().migrate().migrationsExecuted);
                try (var rows = sql.executeQuery("SELECT balance_minor, balance_revision, metadata_revision FROM manual_accounts WHERE owner_id = 'owner-a'")) { org.junit.jupiter.api.Assertions.assertTrue(rows.next()); assertEquals(-123L, rows.getLong(1)); assertEquals(7L, rows.getLong(2)); assertEquals(0L, rows.getLong(3)); }
                try (var rows = sql.executeQuery("SELECT status FROM ledger_operations WHERE owner_id = 'owner-a'")) { org.junit.jupiter.api.Assertions.assertTrue(rows.next()); assertEquals("CANCELED", rows.getString(1)); }
            }
        } finally { try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) { sql.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE"); } }
    }
    @Test
    void upgradesVersionTwentyThreeToTransferLinksWithoutChangingExistingData() throws Exception {
        String url = System.getenv("TEST_DB_URL"), user = System.getenv("TEST_DB_USERNAME"), password = System.getenv("TEST_DB_PASSWORD");
        if (url == null || !url.endsWith("/gastos_test")) throw new IllegalStateException("Expected dedicated test database");
        String schema = "transfer_" + UUID.randomUUID().toString().replace("-", "");
        try {
            Flyway.configure().dataSource(url, user, password).schemas(schema).target("23").load().migrate();
            try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) {
                sql.execute("SET search_path TO " + schema);
                sql.executeUpdate("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind) VALUES ('00000000-0000-0000-0000-000000000001', 'owner-a', '2024-01-01', 'synthetic', 123, 'OWN_TRANSFER')");
                assertEquals(1, Flyway.configure().dataSource(url, user, password).schemas(schema).target("24").load().migrate().migrationsExecuted);
                assertEquals(0, Flyway.configure().dataSource(url, user, password).schemas(schema).target("24").load().migrate().migrationsExecuted);
                try (var rows = sql.executeQuery("SELECT amount_minor, description FROM manual_transactions WHERE owner_id = 'owner-a'")) { org.junit.jupiter.api.Assertions.assertTrue(rows.next()); assertEquals(123L, rows.getLong(1)); assertEquals("synthetic", rows.getString(2)); }
                try (var rows = sql.executeQuery("SELECT count(*) FROM transfer_links")) { org.junit.jupiter.api.Assertions.assertTrue(rows.next()); assertEquals(0L, rows.getLong(1)); }
            }
        } finally { try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) { sql.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE"); } }
    }
    @Test
    void upgradesVersionTwentyTwoToCsvWithoutChangingExistingData() throws Exception {
        String url = System.getenv("TEST_DB_URL"), user = System.getenv("TEST_DB_USERNAME"), password = System.getenv("TEST_DB_PASSWORD");
        if (url == null || !url.endsWith("/gastos_test")) throw new IllegalStateException("Expected dedicated test database");
        String schema = "csv_" + UUID.randomUUID().toString().replace("-", "");
        try {
            Flyway.configure().dataSource(url, user, password).schemas(schema).target("22").load().migrate();
            try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) {
                sql.execute("SET search_path TO " + schema);
                sql.executeUpdate("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind) VALUES ('00000000-0000-0000-0000-000000000001', 'owner-a', '2024-01-01', 'synthetic', 123, 'EXPENSE')");
                assertEquals(1, Flyway.configure().dataSource(url, user, password).schemas(schema).target("23").load().migrate().migrationsExecuted);
                assertEquals(0, Flyway.configure().dataSource(url, user, password).schemas(schema).target("23").load().migrate().migrationsExecuted);
                try (var rows = sql.executeQuery("SELECT amount_minor, description FROM manual_transactions WHERE owner_id = 'owner-a'")) { org.junit.jupiter.api.Assertions.assertTrue(rows.next()); assertEquals(123L, rows.getLong(1)); assertEquals("synthetic", rows.getString(2)); }
                try (var rows = sql.executeQuery("SELECT count(*) FROM manual_csv_rows")) { org.junit.jupiter.api.Assertions.assertTrue(rows.next()); assertEquals(0L, rows.getLong(1)); }
            }
        } finally {
            try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) { sql.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE"); }
        }
    }
    @Test
    void upgradesRichVersionNineInstallationThroughVersionTwentyNine() throws Exception {
        String url = System.getenv("TEST_DB_URL"), user = System.getenv("TEST_DB_USERNAME"), password = System.getenv("TEST_DB_PASSWORD");
        if (url == null || !url.endsWith("/gastos_test")) throw new IllegalStateException("Expected dedicated test database");
        String schema = "integrated_" + UUID.randomUUID().toString().replace("-", "");
        try {
            Flyway.configure().dataSource(url, user, password).schemas(schema).target("9").load().migrate();
            try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) {
            sql.execute("SET search_path TO " + schema);
            sql.executeUpdate("INSERT INTO manual_transactions (id, request_id, owner_id, occurred_on, description, amount_minor, kind, deleted_at) VALUES "
                    + "('00000000-0000-0000-0000-000000000001', '10000000-0000-0000-0000-000000000001', 'owner-a', '2024-01-01', 'synthetic active', 123, 'CARD_PURCHASE', NULL), "
                    + "('00000000-0000-0000-0000-000000000002', '10000000-0000-0000-0000-000000000002', 'owner-a', '2024-01-02', 'synthetic removed', 456, 'EXPENSE', '2024-02-01'), "
                    + "('00000000-0000-0000-0000-000000000003', NULL, 'owner-b', '2024-01-03', 'synthetic other owner', 789, 'INCOME', NULL)");
            sql.executeUpdate("INSERT INTO reconciliation_sources (id, owner_id) VALUES ('20000000-0000-0000-0000-000000000001', 'owner-a')");
            sql.executeUpdate("INSERT INTO synthetic_source_bindings (owner_id, source_id, item_id) VALUES ('owner-a', '20000000-0000-0000-0000-000000000001', '20000000-0000-0000-0000-000000000002')");
            sql.executeUpdate("INSERT INTO reconciliation_captures (id, owner_id, source_id, external_account_key, external_record_key, amount_minor, currency, capture_state) VALUES ('30000000-0000-0000-0000-000000000001', 'owner-a', '20000000-0000-0000-0000-000000000001', 'synthetic-account', 'synthetic-record', -123, 'BRL', 'PENDING')");
            sql.executeUpdate("INSERT INTO reconciliation_links (id, owner_id, capture_id, manual_transaction_id) VALUES ('30000000-0000-0000-0000-000000000002', 'owner-a', '30000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-000000000001')");
            sql.executeUpdate("INSERT INTO reconciliation_conflicts (id, owner_id, capture_id, incoming_amount_minor, incoming_currency, incoming_state, review_state, revision) VALUES ('40000000-0000-0000-0000-000000000001', 'owner-a', '30000000-0000-0000-0000-000000000001', -124, 'BRL', 'PENDING', 'ACKNOWLEDGED', 1)");
            sql.executeUpdate("INSERT INTO reconciliation_conflict_reviews (id, owner_id, conflict_id, revision, action) VALUES ('40000000-0000-0000-0000-000000000002', 'owner-a', '40000000-0000-0000-0000-000000000001', 1, 'ACKNOWLEDGE')");
            sql.executeUpdate("INSERT INTO credential_nonce_registry (key_version, nonce, owner_id, source_id) VALUES (1, decode(repeat('01',12),'hex'), 'owner-a', '20000000-0000-0000-0000-000000000001')");
            sql.executeUpdate("INSERT INTO credential_envelopes (owner_id, source_id, key_version, revision, envelope) VALUES ('owner-a', '20000000-0000-0000-0000-000000000001', 1, 1, decode(repeat('01',30),'hex'))");
            Flyway latest = Flyway.configure().dataSource(url, user, password).schemas(schema).target("22").load();
            assertEquals(13, latest.migrate().migrationsExecuted);
            assertEquals(0, latest.migrate().migrationsExecuted);
            try (var rows = sql.executeQuery("SELECT count(*), sum(amount_minor) FROM manual_transactions")) { org.junit.jupiter.api.Assertions.assertTrue(rows.next()); assertEquals(3L, rows.getLong(1)); assertEquals(1368L, rows.getLong(2)); }
            // Current repository code requires all current migrations; keep V22 verification above.
            Flyway current = Flyway.configure().dataSource(url, user, password).schemas(schema).target("29").load();
            assertEquals(7, current.migrate().migrationsExecuted);
            assertEquals(0, current.migrate().migrationsExecuted);
            var repository = new LedgerRepository(new org.springframework.jdbc.core.JdbcTemplate(new org.springframework.jdbc.datasource.SingleConnectionDataSource(connection, true)));
            UUID original = UUID.fromString("00000000-0000-0000-0000-000000000001"), request = UUID.fromString("10000000-0000-0000-0000-000000000001");
            assertEquals(original, repository.insert(UUID.randomUUID(), request, "owner-a", java.time.LocalDate.of(2024, 1, 1), "synthetic active", 123, br.com.acompanhamento.domain.Transaction.Kind.CARD_PURCHASE));
            org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class,
                    () -> repository.insert(UUID.randomUUID(), request, "owner-a", java.time.LocalDate.of(2024, 1, 1), "synthetic active", 124, br.com.acompanhamento.domain.Transaction.Kind.CARD_PURCHASE));
            try (var rows = sql.executeQuery("SELECT owner_id, description, amount_minor, deleted_at IS NOT NULL, original_description, original_amount_minor, revision, category_id, account_id FROM manual_transactions ORDER BY id")) {
                org.junit.jupiter.api.Assertions.assertTrue(rows.next()); assertEquals("owner-a", rows.getString(1)); assertEquals("synthetic active", rows.getString(2)); assertEquals(123, rows.getLong(3)); org.junit.jupiter.api.Assertions.assertFalse(rows.getBoolean(4)); assertEquals("synthetic active", rows.getString(5)); assertEquals(123, rows.getLong(6)); assertEquals(0, rows.getLong(7)); org.junit.jupiter.api.Assertions.assertNull(rows.getObject(8)); org.junit.jupiter.api.Assertions.assertNull(rows.getObject(9));
                org.junit.jupiter.api.Assertions.assertTrue(rows.next()); assertEquals("owner-a", rows.getString(1)); assertEquals(456, rows.getLong(3)); org.junit.jupiter.api.Assertions.assertTrue(rows.getBoolean(4)); assertEquals("synthetic removed", rows.getString(5));
                org.junit.jupiter.api.Assertions.assertTrue(rows.next()); assertEquals("owner-b", rows.getString(1)); assertEquals(789, rows.getLong(3)); org.junit.jupiter.api.Assertions.assertNull(rows.getObject(5)); org.junit.jupiter.api.Assertions.assertFalse(rows.next());
            }
            try (var rows = sql.executeQuery("SELECT (SELECT count(*) FROM reconciliation_links WHERE unlinked_at IS NULL), (SELECT count(*) FROM synthetic_source_bindings), (SELECT count(*) FROM reconciliation_conflict_reviews), (SELECT count(*) FROM credential_nonce_registry), (SELECT count(*) FROM credential_envelopes), (SELECT local_consent_active FROM reconciliation_sources), (SELECT count(*) FROM manual_accounts), (SELECT count(*) FROM manual_categories), (SELECT count(*) FROM monthly_recurrences), (SELECT count(*) FROM installment_plans), (SELECT count(*) FROM manual_invoices), (SELECT count(*) FROM manual_invoice_payments)")) {
                org.junit.jupiter.api.Assertions.assertTrue(rows.next()); for (int column = 1; column <= 5; column++) assertEquals(1, rows.getLong(column)); org.junit.jupiter.api.Assertions.assertFalse(rows.getBoolean(6)); for (int column = 7; column <= 12; column++) assertEquals(0, rows.getLong(column));
            }
            try (var rows = sql.executeQuery("SELECT amount_minor, currency, capture_state, external_account_key, external_record_key FROM reconciliation_captures WHERE id = '30000000-0000-0000-0000-000000000001'")) {
                org.junit.jupiter.api.Assertions.assertTrue(rows.next()); assertEquals(-123, rows.getLong(1)); assertEquals("BRL", rows.getString(2)); assertEquals("PENDING", rows.getString(3)); assertEquals("synthetic-account", rows.getString(4)); assertEquals("synthetic-record", rows.getString(5));
            }
            try (var rows = sql.executeQuery("SELECT encode(envelope, 'hex'), encode(envelope_nonce, 'hex'), revision FROM credential_envelopes WHERE owner_id = 'owner-a'")) {
                org.junit.jupiter.api.Assertions.assertTrue(rows.next()); assertEquals("01".repeat(30), rows.getString(1)); assertEquals("01".repeat(12), rows.getString(2)); assertEquals(1, rows.getLong(3));
            }
            assertEquals(0L, new org.springframework.jdbc.core.JdbcTemplate(new org.springframework.jdbc.datasource.SingleConnectionDataSource(connection, true)).queryForObject("SELECT count(*) FROM ledger_operations", Long.class));
            sql.executeUpdate("INSERT INTO ledger_operations (owner_id, id, status, action, payload, transaction_id) VALUES ('owner-a', '50000000-0000-0000-0000-000000000001', 'APPLIED', 'CATEGORY', '{\"value\":null}'::jsonb, '00000000-0000-0000-0000-000000000001')");
            org.junit.jupiter.api.Assertions.assertThrows(java.sql.SQLException.class, () -> sql.executeUpdate("INSERT INTO reconciliation_links (id, owner_id, capture_id, manual_transaction_id) VALUES ('30000000-0000-0000-0000-000000000003', 'owner-a', '30000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-000000000003')"));
            }
        } finally { try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) { sql.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE"); } }
    }
    @Test
    void upgradesLedgerReceiptsFromVersionTwentyOne() throws Exception {
        String url = System.getenv("TEST_DB_URL"), user = System.getenv("TEST_DB_USERNAME"), password = System.getenv("TEST_DB_PASSWORD");
        if (url == null || !url.endsWith("/gastos_test")) throw new IllegalStateException("Expected dedicated test database");
        String schema = "assignment_" + UUID.randomUUID().toString().replace("-", "");
        Flyway.configure().dataSource(url, user, password).schemas(schema).target("21").load().migrate();
        try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) {
            sql.execute("SET search_path TO " + schema);
            sql.executeUpdate("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind) VALUES ('00000000-0000-0000-0000-000000000001', 'owner-a', '2024-01-01', 'synthetic', 100, 'EXPENSE')");
            sql.executeUpdate("INSERT INTO ledger_operations (owner_id, id, status, action, payload, transaction_id) VALUES ('owner-a', '00000000-0000-0000-0000-000000000002', 'APPLIED', 'EDIT', '{}'::jsonb, '00000000-0000-0000-0000-000000000001')");
            Flyway.configure().dataSource(url, user, password).schemas(schema).load().migrate();
            try (var result = sql.executeQuery("SELECT action, status FROM ledger_operations")) { org.junit.jupiter.api.Assertions.assertTrue(result.next()); assertEquals("EDIT", result.getString(1)); assertEquals("APPLIED", result.getString(2)); }
            sql.executeUpdate("INSERT INTO ledger_operations (owner_id, id, status, action, payload, transaction_id) VALUES ('owner-a', '00000000-0000-0000-0000-000000000003', 'APPLIED', 'CATEGORY', '{\"value\":null}'::jsonb, '00000000-0000-0000-0000-000000000001')");
        } finally { try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) { sql.execute("DROP SCHEMA " + schema + " CASCADE"); } }
    }
    @Test
    void upgradesVersionTwentyWithoutInventingLedgerReceipts() throws Exception {
        String url = System.getenv("TEST_DB_URL"), user = System.getenv("TEST_DB_USERNAME"), password = System.getenv("TEST_DB_PASSWORD");
        if (url == null || !url.endsWith("/gastos_test")) throw new IllegalStateException("Expected dedicated test database");
        String schema = "ledger_ops_" + UUID.randomUUID().toString().replace("-", "");
        Flyway.configure().dataSource(url, user, password).schemas(schema).target("20").load().migrate();
        try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) {
            sql.execute("SET search_path TO " + schema);
            sql.executeUpdate("INSERT INTO manual_transactions (id, request_id, owner_id, occurred_on, description, amount_minor, kind, original_occurred_on, original_description, original_amount_minor, original_kind) VALUES ('00000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-000000000002', 'owner-a', '2026-12-01', 'synthetic', 123, 'EXPENSE', '2026-12-01', 'synthetic', 123, 'EXPENSE')");
            Flyway.configure().dataSource(url, user, password).schemas(schema).load().migrate();
            try (var result = sql.executeQuery("SELECT (SELECT amount_minor FROM manual_transactions), (SELECT count(*) FROM ledger_operations)")) {
                org.junit.jupiter.api.Assertions.assertTrue(result.next()); assertEquals(123, result.getLong(1)); assertEquals(0, result.getLong(2));
            }
        } finally { try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) { sql.execute("DROP SCHEMA " + schema + " CASCADE"); } }
    }
    @Test
    void upgradesVersionNineteenWithoutInventingPayments() throws Exception {
        String url = System.getenv("TEST_DB_URL"), user = System.getenv("TEST_DB_USERNAME"), password = System.getenv("TEST_DB_PASSWORD");
        if (url == null || !url.endsWith("/gastos_test")) throw new IllegalStateException("Expected dedicated test database");
        String schema = "payments_" + UUID.randomUUID().toString().replace("-", "");
        Flyway.configure().dataSource(url, user, password).schemas(schema).target("19").load().migrate();
        try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) {
            sql.execute("SET search_path TO " + schema);
            sql.executeUpdate("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind) VALUES ('00000000-0000-0000-0000-000000000001', 'owner-a', '2026-12-01', 'synthetic', 123, 'INVOICE_PAYMENT')");
            Flyway.configure().dataSource(url, user, password).schemas(schema).load().migrate();
            try (var result = sql.executeQuery("SELECT (SELECT amount_minor FROM manual_transactions), (SELECT count(*) FROM manual_invoice_payments)")) {
                org.junit.jupiter.api.Assertions.assertTrue(result.next()); assertEquals(123, result.getLong(1)); assertEquals(0, result.getLong(2));
            }
        } finally { try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) { sql.execute("DROP SCHEMA " + schema + " CASCADE"); } }
    }
    @Test
    void upgradesVersionEighteenWithoutInventingInvoices() throws Exception {
        String url = System.getenv("TEST_DB_URL"), user = System.getenv("TEST_DB_USERNAME"), password = System.getenv("TEST_DB_PASSWORD");
        if (url == null || !url.endsWith("/gastos_test")) throw new IllegalStateException("Expected dedicated test database");
        String schema = "invoices_" + UUID.randomUUID().toString().replace("-", "");
        Flyway.configure().dataSource(url, user, password).schemas(schema).target("18").load().migrate();
        try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) {
            sql.execute("SET search_path TO " + schema);
            sql.executeUpdate("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind) VALUES ('00000000-0000-0000-0000-000000000001', 'owner-a', '2026-12-01', 'synthetic', 123, 'CARD_PURCHASE')");
            Flyway.configure().dataSource(url, user, password).schemas(schema).load().migrate();
            try (var result = sql.executeQuery("SELECT (SELECT amount_minor FROM manual_transactions), (SELECT count(*) FROM manual_invoices), (SELECT count(*) FROM manual_invoice_items)")) {
                org.junit.jupiter.api.Assertions.assertTrue(result.next()); assertEquals(123, result.getLong(1)); assertEquals(0, result.getLong(2)); assertEquals(0, result.getLong(3));
            }
        } finally { try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) { sql.execute("DROP SCHEMA " + schema + " CASCADE"); } }
    }
    @Test
    void upgradesVersionSeventeenWithoutInventingLinks() throws Exception {
        String url = System.getenv("TEST_DB_URL"), user = System.getenv("TEST_DB_USERNAME"), password = System.getenv("TEST_DB_PASSWORD");
        if (url == null || !url.endsWith("/gastos_test")) throw new IllegalStateException("Expected dedicated test database");
        String schema = "links_" + UUID.randomUUID().toString().replace("-", "");
        Flyway.configure().dataSource(url, user, password).schemas(schema).target("17").load().migrate();
        try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) {
            sql.execute("SET search_path TO " + schema);
            sql.executeUpdate("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind) VALUES ('00000000-0000-0000-0000-000000000001', 'owner-a', '2026-12-01', 'synthetic', 123, 'CARD_PURCHASE')");
            Flyway.configure().dataSource(url, user, password).schemas(schema).load().migrate();
            try (var result = sql.executeQuery("SELECT (SELECT amount_minor FROM manual_transactions), (SELECT count(*) FROM installment_links)")) {
                org.junit.jupiter.api.Assertions.assertTrue(result.next()); assertEquals(123, result.getLong(1)); assertEquals(0, result.getLong(2));
            }
        } finally { try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) { sql.execute("DROP SCHEMA " + schema + " CASCADE"); } }
    }
    @Test
    void upgradesVersionSixteenWithoutInventingInstallments() throws Exception {
        String url = System.getenv("TEST_DB_URL"), user = System.getenv("TEST_DB_USERNAME"), password = System.getenv("TEST_DB_PASSWORD");
        if (url == null || !url.endsWith("/gastos_test")) throw new IllegalStateException("Expected dedicated test database");
        String schema = "installment_" + UUID.randomUUID().toString().replace("-", "");
        Flyway.configure().dataSource(url, user, password).schemas(schema).target("16").load().migrate();
        try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) {
            sql.execute("SET search_path TO " + schema);
            sql.executeUpdate("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind) VALUES ('00000000-0000-0000-0000-000000000001', 'owner-a', '2026-12-01', 'synthetic', 123, 'EXPENSE')");
            Flyway.configure().dataSource(url, user, password).schemas(schema).load().migrate();
            try (var result = sql.executeQuery("SELECT (SELECT amount_minor FROM manual_transactions), (SELECT count(*) FROM installment_plans)")) {
                org.junit.jupiter.api.Assertions.assertTrue(result.next());
                assertEquals(123, result.getLong(1)); assertEquals(0, result.getLong(2));
            }
        } finally {
            try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) { sql.execute("DROP SCHEMA " + schema + " CASCADE"); }
        }
    }
    @Test
    void upgradesVersionFifteenWithoutInventingRecurrences() throws Exception {
        String url = System.getenv("TEST_DB_URL");
        String user = System.getenv("TEST_DB_USERNAME");
        String password = System.getenv("TEST_DB_PASSWORD");
        if (url == null || !url.endsWith("/gastos_test")) throw new IllegalStateException("Expected dedicated test database");
        String schema = "recurrence_" + UUID.randomUUID().toString().replace("-", "");
        Flyway.configure().dataSource(url, user, password).schemas(schema).target("15").load().migrate();
        try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) {
            sql.execute("SET search_path TO " + schema);
            sql.executeUpdate("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind) VALUES ('00000000-0000-0000-0000-000000000001', 'owner-a', '2026-12-01', 'synthetic', 123, 'EXPENSE')");
            Flyway.configure().dataSource(url, user, password).schemas(schema).load().migrate();
            try (var result = sql.executeQuery("SELECT (SELECT amount_minor FROM manual_transactions), (SELECT count(*) FROM monthly_recurrences)")) {
                org.junit.jupiter.api.Assertions.assertTrue(result.next());
                assertEquals(123, result.getLong(1));
                assertEquals(0, result.getLong(2));
            }
        } finally {
            try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) {
                sql.execute("DROP SCHEMA " + schema + " CASCADE");
            }
        }
    }
    @Test
    void upgradesVersionFourteenWithoutInventingBudgets() throws Exception {
        String url = System.getenv("TEST_DB_URL");
        String user = System.getenv("TEST_DB_USERNAME");
        String password = System.getenv("TEST_DB_PASSWORD");
        if (url == null || !url.endsWith("/gastos_test")) throw new IllegalStateException("Expected dedicated test database");
        String schema = "budget_" + UUID.randomUUID().toString().replace("-", "");
        Flyway.configure().dataSource(url, user, password).schemas(schema).target("14").load().migrate();
        try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) {
            sql.execute("SET search_path TO " + schema);
            sql.executeUpdate("INSERT INTO manual_categories (id, owner_id, name) VALUES ('10000000-0000-0000-0000-000000000001', 'owner-a', 'synthetic')");
            Flyway.configure().dataSource(url, user, password).schemas(schema).load().migrate();
            try (var result = sql.executeQuery("SELECT (SELECT count(*) FROM manual_categories), (SELECT count(*) FROM monthly_category_budgets)")) {
                org.junit.jupiter.api.Assertions.assertTrue(result.next());
                assertEquals(1, result.getInt(1));
                assertEquals(0, result.getInt(2));
            }
            org.junit.jupiter.api.Assertions.assertThrows(java.sql.SQLException.class, () -> sql.executeUpdate(
                    "INSERT INTO monthly_category_budgets (owner_id, category_id, budget_month, amount_minor) VALUES ('owner-b', '10000000-0000-0000-0000-000000000001', '2026-12-01', 0)"));
            org.junit.jupiter.api.Assertions.assertThrows(java.sql.SQLException.class, () -> sql.executeUpdate(
                    "INSERT INTO monthly_category_budgets (owner_id, category_id, budget_month, amount_minor) VALUES ('owner-a', '10000000-0000-0000-0000-000000000001', '2026-12-02', 0)"));
            org.junit.jupiter.api.Assertions.assertThrows(java.sql.SQLException.class, () -> sql.executeUpdate(
                    "INSERT INTO monthly_category_budgets (owner_id, category_id, budget_month, amount_minor) VALUES ('owner-a', '10000000-0000-0000-0000-000000000001', '2026-12-01', -1)"));
        } finally {
            try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) {
                sql.execute("DROP SCHEMA " + schema + " CASCADE");
            }
        }
    }
    @Test
    void upgradesVersionThirteenWithoutInventingABalance() throws Exception {
        String url = System.getenv("TEST_DB_URL");
        String user = System.getenv("TEST_DB_USERNAME");
        String password = System.getenv("TEST_DB_PASSWORD");
        if (url == null || !url.endsWith("/gastos_test")) throw new IllegalStateException("Expected dedicated test database");
        String schema = "balance_" + UUID.randomUUID().toString().replace("-", "");
        Flyway.configure().dataSource(url, user, password).schemas(schema).target("13").load().migrate();
        try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) {
            sql.execute("SET search_path TO " + schema);
            sql.executeUpdate("INSERT INTO manual_accounts (id, owner_id, name, kind) VALUES ('10000000-0000-0000-0000-000000000001', 'owner-a', 'synthetic', 'ACCOUNT')");
            Flyway.configure().dataSource(url, user, password).schemas(schema).load().migrate();
            try (var result = sql.executeQuery("SELECT balance_minor, balance_date, balance_revision FROM manual_accounts")) {
                org.junit.jupiter.api.Assertions.assertTrue(result.next());
                org.junit.jupiter.api.Assertions.assertNull(result.getObject(1));
                org.junit.jupiter.api.Assertions.assertNull(result.getObject(2));
                assertEquals(0, result.getLong(3));
            }
            org.junit.jupiter.api.Assertions.assertThrows(java.sql.SQLException.class, () -> sql.executeUpdate("UPDATE manual_accounts SET balance_minor = 0"));
        } finally {
            try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) {
                sql.execute("DROP SCHEMA " + schema + " CASCADE");
            }
        }
    }
    @Test
    void upgradesVersionTwelveWithoutInventingAnAccount() throws Exception {
        String url = System.getenv("TEST_DB_URL");
        String user = System.getenv("TEST_DB_USERNAME");
        String password = System.getenv("TEST_DB_PASSWORD");
        if (url == null || !url.endsWith("/gastos_test")) throw new IllegalStateException("Expected dedicated test database");
        String schema = "account_" + UUID.randomUUID().toString().replace("-", "");
        Flyway.configure().dataSource(url, user, password).schemas(schema).target("12").load().migrate();
        try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) {
            sql.execute("SET search_path TO " + schema);
            sql.executeUpdate("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind) VALUES "
                    + "('00000000-0000-0000-0000-000000000001', 'owner-a', '2026-12-01', 'synthetic', 123, 'EXPENSE')");
            Flyway.configure().dataSource(url, user, password).schemas(schema).load().migrate();
            try (var result = sql.executeQuery("SELECT account_id, amount_minor FROM manual_transactions")) {
                org.junit.jupiter.api.Assertions.assertTrue(result.next());
                org.junit.jupiter.api.Assertions.assertNull(result.getObject(1));
                assertEquals(123, result.getLong(2));
            }
            sql.executeUpdate("INSERT INTO manual_accounts (id, owner_id, name, kind) VALUES ('10000000-0000-0000-0000-000000000001', 'owner-b', 'synthetic', 'ACCOUNT')");
            org.junit.jupiter.api.Assertions.assertThrows(java.sql.SQLException.class, () -> sql.executeUpdate(
                    "UPDATE manual_transactions SET account_id = '10000000-0000-0000-0000-000000000001'"));
        } finally {
            try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) {
                sql.execute("DROP SCHEMA " + schema + " CASCADE");
            }
        }
    }
    @Test
    void upgradesVersionElevenAndKeepsCategoriesAsRoots() throws Exception {
        String url = System.getenv("TEST_DB_URL");
        String user = System.getenv("TEST_DB_USERNAME");
        String password = System.getenv("TEST_DB_PASSWORD");
        if (url == null || !url.endsWith("/gastos_test")) throw new IllegalStateException("Expected dedicated test database");
        String schema = "hierarchy_" + UUID.randomUUID().toString().replace("-", "");
        Flyway.configure().dataSource(url, user, password).schemas(schema).target("11").load().migrate();
        try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) {
            sql.execute("SET search_path TO " + schema);
            sql.executeUpdate("INSERT INTO manual_categories (id, owner_id, name) VALUES ('10000000-0000-0000-0000-000000000001', 'owner-a', 'synthetic')");
            Flyway.configure().dataSource(url, user, password).schemas(schema).load().migrate();
            try (var result = sql.executeQuery("SELECT parent_id, name FROM manual_categories")) {
                org.junit.jupiter.api.Assertions.assertTrue(result.next());
                org.junit.jupiter.api.Assertions.assertNull(result.getObject(1));
                assertEquals("synthetic", result.getString(2));
            }
            org.junit.jupiter.api.Assertions.assertThrows(java.sql.SQLException.class, () -> sql.executeUpdate(
                    "UPDATE manual_categories SET parent_id = id"));
        } finally {
            try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) {
                sql.execute("DROP SCHEMA " + schema + " CASCADE");
            }
        }
    }
    @Test
    void upgradesVersionTenWithoutAssigningExistingTransactions() throws Exception {
        String url = System.getenv("TEST_DB_URL");
        String user = System.getenv("TEST_DB_USERNAME");
        String password = System.getenv("TEST_DB_PASSWORD");
        if (url == null || !url.endsWith("/gastos_test")) throw new IllegalStateException("Expected dedicated test database");
        String schema = "category_" + UUID.randomUUID().toString().replace("-", "");
        Flyway.configure().dataSource(url, user, password).schemas(schema).target("10").load().migrate();
        try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) {
            sql.execute("SET search_path TO " + schema);
            sql.executeUpdate("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind) VALUES "
                    + "('00000000-0000-0000-0000-000000000001', 'owner-a', '2026-12-01', 'synthetic', 123, 'EXPENSE')");
            Flyway.configure().dataSource(url, user, password).schemas(schema).load().migrate();
            try (var result = sql.executeQuery("SELECT category_id, amount_minor FROM manual_transactions")) {
                org.junit.jupiter.api.Assertions.assertTrue(result.next());
                org.junit.jupiter.api.Assertions.assertNull(result.getObject(1));
                assertEquals(123, result.getLong(2));
            }
            sql.executeUpdate("INSERT INTO manual_categories (id, owner_id, name) VALUES ('10000000-0000-0000-0000-000000000001', 'owner-b', 'synthetic')");
            org.junit.jupiter.api.Assertions.assertThrows(java.sql.SQLException.class, () -> sql.executeUpdate(
                    "UPDATE manual_transactions SET category_id = '10000000-0000-0000-0000-000000000001'"));
        } finally {
            try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) {
                sql.execute("DROP SCHEMA " + schema + " CASCADE");
            }
        }
    }
    @Test
    void upgradesVersionNineAndPreservesOriginalRequestForRetry() throws Exception {
        String url = System.getenv("TEST_DB_URL");
        String user = System.getenv("TEST_DB_USERNAME");
        String password = System.getenv("TEST_DB_PASSWORD");
        if (url == null || !url.endsWith("/gastos_test")) throw new IllegalStateException("Expected dedicated test database");
        String schema = "edit_" + UUID.randomUUID().toString().replace("-", "");
        Flyway.configure().dataSource(url, user, password).schemas(schema).target("9").load().migrate();
        try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) {
            sql.execute("SET search_path TO " + schema);
            sql.executeUpdate("INSERT INTO manual_transactions (id, request_id, owner_id, occurred_on, description, amount_minor, kind) VALUES "
                    + "('00000000-0000-0000-0000-000000000001', '10000000-0000-0000-0000-000000000001', 'synthetic', '2026-12-01', 'original', 123, 'EXPENSE')");
            Flyway.configure().dataSource(url, user, password).schemas(schema).load().migrate();
            sql.executeUpdate("UPDATE manual_transactions SET description = 'changed', amount_minor = 456");
            try (var result = sql.executeQuery("SELECT original_description, original_amount_minor, revision FROM manual_transactions")) {
                org.junit.jupiter.api.Assertions.assertTrue(result.next());
                assertEquals("original", result.getString(1));
                assertEquals(123, result.getLong(2));
                assertEquals(0, result.getLong(3));
            }
        } finally {
            try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) {
                sql.execute("DROP SCHEMA " + schema + " CASCADE");
            }
        }
    }
    @Test
    void upgradesVersionOneWithoutLosingExistingData() throws Exception {
        String url = System.getenv("TEST_DB_URL");
        String user = System.getenv("TEST_DB_USERNAME");
        String password = System.getenv("TEST_DB_PASSWORD");
        if (url == null || !url.endsWith("/gastos_test")) throw new IllegalStateException("Expected dedicated gastos_test database");
        String schema = "upgrade_" + UUID.randomUUID().toString().replace("-", "");
        Flyway first = Flyway.configure().dataSource(url, user, password).schemas(schema).target("1").load();
        first.migrate();
        try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) {
            sql.executeUpdate("INSERT INTO " + schema + ".manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind) "
                    + "VALUES ('00000000-0000-0000-0000-000000000001', 'synthetic', '2026-12-01', 'fixture', 123, 'EXPENSE')");
            Flyway latest = Flyway.configure().dataSource(url, user, password).schemas(schema).load();
            latest.migrate();
            latest.migrate();
            try (var result = sql.executeQuery("SELECT amount_minor, deleted_at FROM " + schema + ".manual_transactions")) {
                org.junit.jupiter.api.Assertions.assertTrue(result.next());
                assertEquals(123, result.getLong(1));
                org.junit.jupiter.api.Assertions.assertNull(result.getTimestamp(2));
                org.junit.jupiter.api.Assertions.assertFalse(result.next());
            } finally {
                sql.execute("DROP SCHEMA " + schema + " CASCADE");
            }
        }
    }
    @Test
    void reconciliationConstraintsPreserveOwnershipAndAllowReversal() throws Exception {
        String url = System.getenv("TEST_DB_URL");
        String user = System.getenv("TEST_DB_USERNAME");
        String password = System.getenv("TEST_DB_PASSWORD");
        if (url == null || !url.endsWith("/gastos_test")) throw new IllegalStateException("Expected dedicated gastos_test database");
        String schema = "reconcile_" + UUID.randomUUID().toString().replace("-", "");
        Flyway.configure().dataSource(url, user, password).schemas(schema).target("3").load().migrate();
        try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) {
            sql.execute("SET search_path TO " + schema);
            sql.executeUpdate("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind) VALUES "
                    + "('00000000-0000-0000-0000-000000000001', 'owner-a', '2026-12-01', 'synthetic', 123, 'EXPENSE'), "
                    + "('00000000-0000-0000-0000-000000000002', 'owner-b', '2026-12-01', 'synthetic', 456, 'EXPENSE')");
            Flyway.configure().dataSource(url, user, password).schemas(schema).load().migrate();
            try (var result = sql.executeQuery("SELECT count(*) FROM manual_transactions")) {
                org.junit.jupiter.api.Assertions.assertTrue(result.next());
                assertEquals(2, result.getInt(1));
            }
            sql.executeUpdate("INSERT INTO reconciliation_sources (id, owner_id) VALUES ('10000000-0000-0000-0000-000000000001', 'owner-a')");
            org.junit.jupiter.api.Assertions.assertThrows(java.sql.SQLException.class, () -> sql.executeUpdate(
                    "INSERT INTO reconciliation_captures (id, owner_id, source_id) VALUES ('20000000-0000-0000-0000-000000000001', 'owner-b', '10000000-0000-0000-0000-000000000001')"));
            sql.executeUpdate("INSERT INTO reconciliation_captures (id, owner_id, source_id) VALUES ('20000000-0000-0000-0000-000000000001', 'owner-a', '10000000-0000-0000-0000-000000000001')");
            org.junit.jupiter.api.Assertions.assertThrows(java.sql.SQLException.class, () -> sql.executeUpdate(
                    "INSERT INTO reconciliation_links (id, owner_id, capture_id, manual_transaction_id) VALUES ('30000000-0000-0000-0000-000000000001', 'owner-a', '20000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-000000000002')"));
            sql.executeUpdate("INSERT INTO reconciliation_links (id, owner_id, capture_id, manual_transaction_id) VALUES ('30000000-0000-0000-0000-000000000001', 'owner-a', '20000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-000000000001')");
            org.junit.jupiter.api.Assertions.assertThrows(java.sql.SQLException.class, () -> sql.executeUpdate(
                    "INSERT INTO reconciliation_links (id, owner_id, capture_id, manual_transaction_id) VALUES ('30000000-0000-0000-0000-000000000002', 'owner-a', '20000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-000000000001')"));
            sql.executeUpdate("UPDATE reconciliation_links SET unlinked_at = CURRENT_TIMESTAMP WHERE id = '30000000-0000-0000-0000-000000000001'");
            sql.executeUpdate("INSERT INTO reconciliation_links (id, owner_id, capture_id, manual_transaction_id) VALUES ('30000000-0000-0000-0000-000000000002', 'owner-a', '20000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-000000000001')");
        } finally {
            try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) {
                sql.execute("DROP SCHEMA " + schema + " CASCADE");
            }
        }
    }
    @Test
    void upgradesExistingSourceWithConsentDeniedByDefault() throws Exception {
        String url = System.getenv("TEST_DB_URL");
        String user = System.getenv("TEST_DB_USERNAME");
        String password = System.getenv("TEST_DB_PASSWORD");
        if (url == null || !url.endsWith("/gastos_test")) throw new IllegalStateException("Expected dedicated gastos_test database");
        String schema = "consent_" + UUID.randomUUID().toString().replace("-", "");
        Flyway.configure().dataSource(url, user, password).schemas(schema).target("4").load().migrate();
        try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) {
            sql.executeUpdate("INSERT INTO " + schema + ".reconciliation_sources (id, owner_id) VALUES ('10000000-0000-0000-0000-000000000001', 'synthetic')");
            Flyway.configure().dataSource(url, user, password).schemas(schema).load().migrate();
            try (var result = sql.executeQuery("SELECT local_consent_active, local_consent_revision, local_consent_expires_at FROM " + schema + ".reconciliation_sources")) {
                org.junit.jupiter.api.Assertions.assertTrue(result.next());
                org.junit.jupiter.api.Assertions.assertFalse(result.getBoolean(1));
                assertEquals(0, result.getLong(2));
                org.junit.jupiter.api.Assertions.assertNull(result.getTimestamp(3));
            }
        } finally {
            try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) {
                sql.execute("DROP SCHEMA " + schema + " CASCADE");
            }
        }
    }
    @Test
    void upgradesExistingCapturesWithoutInventingFinancialDetails() throws Exception {
        String url = System.getenv("TEST_DB_URL");
        String user = System.getenv("TEST_DB_USERNAME");
        String password = System.getenv("TEST_DB_PASSWORD");
        if (url == null || !url.endsWith("/gastos_test")) throw new IllegalStateException("Expected dedicated gastos_test database");
        String schema = "capture_" + UUID.randomUUID().toString().replace("-", "");
        Flyway.configure().dataSource(url, user, password).schemas(schema).target("5").load().migrate();
        try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) {
            sql.execute("SET search_path TO " + schema);
            sql.executeUpdate("INSERT INTO reconciliation_sources (id, owner_id) VALUES ('10000000-0000-0000-0000-000000000001', 'synthetic')");
            sql.executeUpdate("INSERT INTO reconciliation_captures (id, owner_id, source_id) VALUES ('20000000-0000-0000-0000-000000000001', 'synthetic', '10000000-0000-0000-0000-000000000001')");
            Flyway.configure().dataSource(url, user, password).schemas(schema).load().migrate();
            try (var result = sql.executeQuery("SELECT amount_minor, currency, capture_state, external_record_key FROM reconciliation_captures")) {
                org.junit.jupiter.api.Assertions.assertTrue(result.next());
                for (int i = 1; i <= 4; i++) org.junit.jupiter.api.Assertions.assertNull(result.getObject(i));
                org.junit.jupiter.api.Assertions.assertFalse(result.next());
            }
            org.junit.jupiter.api.Assertions.assertThrows(java.sql.SQLException.class, () -> sql.executeUpdate(
                    "INSERT INTO reconciliation_captures (id, owner_id, source_id, amount_minor) VALUES ('20000000-0000-0000-0000-000000000002', 'synthetic', '10000000-0000-0000-0000-000000000001', 10)"));
            org.junit.jupiter.api.Assertions.assertThrows(java.sql.SQLException.class, () -> sql.executeUpdate(
                    "INSERT INTO reconciliation_captures (id, owner_id, source_id, external_account_key, external_record_key) VALUES ('20000000-0000-0000-0000-000000000002', 'synthetic', '10000000-0000-0000-0000-000000000001', 'synthetic-account', 'synthetic-record')"));
        } finally {
            try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) {
                sql.execute("DROP SCHEMA " + schema + " CASCADE");
            }
        }
    }
    @Test
    void upgradesExistingCaptureAndRestrictsConflictOwnership() throws Exception {
        String url = System.getenv("TEST_DB_URL");
        String user = System.getenv("TEST_DB_USERNAME");
        String password = System.getenv("TEST_DB_PASSWORD");
        if (url == null || !url.endsWith("/gastos_test")) throw new IllegalStateException("Expected dedicated gastos_test database");
        String schema = "review_" + UUID.randomUUID().toString().replace("-", "");
        Flyway.configure().dataSource(url, user, password).schemas(schema).target("6").load().migrate();
        try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) {
            sql.execute("SET search_path TO " + schema);
            sql.executeUpdate("INSERT INTO reconciliation_sources (id, owner_id) VALUES ('10000000-0000-0000-0000-000000000001', 'owner-a')");
            sql.executeUpdate("INSERT INTO reconciliation_captures (id, owner_id, source_id, amount_minor, currency) VALUES ('20000000-0000-0000-0000-000000000001', 'owner-a', '10000000-0000-0000-0000-000000000001', 123, 'BRL')");
            Flyway.configure().dataSource(url, user, password).schemas(schema).load().migrate();
            try (var result = sql.executeQuery("SELECT amount_minor FROM reconciliation_captures")) {
                org.junit.jupiter.api.Assertions.assertTrue(result.next());
                assertEquals(123, result.getLong(1));
            }
            org.junit.jupiter.api.Assertions.assertThrows(java.sql.SQLException.class, () -> sql.executeUpdate(
                    "INSERT INTO reconciliation_conflicts (id, owner_id, capture_id, incoming_state) VALUES ('30000000-0000-0000-0000-000000000001', 'owner-b', '20000000-0000-0000-0000-000000000001', 'UNKNOWN')"));
            sql.executeUpdate("INSERT INTO reconciliation_conflicts (id, owner_id, capture_id, incoming_state) VALUES ('30000000-0000-0000-0000-000000000001', 'owner-a', '20000000-0000-0000-0000-000000000001', 'UNKNOWN')");
            org.junit.jupiter.api.Assertions.assertThrows(java.sql.SQLException.class, () -> sql.executeUpdate(
                    "INSERT INTO reconciliation_conflict_reviews (id, owner_id, conflict_id, revision, action) VALUES ('40000000-0000-0000-0000-000000000001', 'owner-b', '30000000-0000-0000-0000-000000000001', 1, 'ACKNOWLEDGE')"));
        } finally {
            try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) {
                sql.execute("DROP SCHEMA " + schema + " CASCADE");
            }
        }
    }
    @Test
    void upgradesExistingSourcesAndProtectsCredentialOwnershipAndNonceHistory() throws Exception {
        String url = System.getenv("TEST_DB_URL");
        String user = System.getenv("TEST_DB_USERNAME");
        String password = System.getenv("TEST_DB_PASSWORD");
        if (url == null || !url.endsWith("/gastos_test")) throw new IllegalStateException("Expected dedicated gastos_test database");
        String schema = "vault_" + UUID.randomUUID().toString().replace("-", "");
        Flyway.configure().dataSource(url, user, password).schemas(schema).target("7").load().migrate();
        try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) {
            sql.execute("SET search_path TO " + schema);
            sql.executeUpdate("INSERT INTO reconciliation_sources (id, owner_id) VALUES ('10000000-0000-0000-0000-000000000001', 'owner-a')");
            Flyway.configure().dataSource(url, user, password).schemas(schema).load().migrate();
            try (var result = sql.executeQuery("SELECT count(*) FROM reconciliation_sources")) {
                org.junit.jupiter.api.Assertions.assertTrue(result.next());
                assertEquals(1, result.getInt(1));
            }
            org.junit.jupiter.api.Assertions.assertThrows(java.sql.SQLException.class, () -> sql.executeUpdate(
                    "INSERT INTO credential_envelopes (owner_id, source_id, key_version, revision, envelope) VALUES ('owner-b', '10000000-0000-0000-0000-000000000001', 1, 1, decode(repeat('01',30),'hex'))"));
            org.junit.jupiter.api.Assertions.assertThrows(java.sql.SQLException.class, () -> sql.executeUpdate(
                    "INSERT INTO credential_envelopes (owner_id, source_id, key_version, revision, envelope) VALUES ('owner-a', '10000000-0000-0000-0000-000000000001', 1, 1, decode(repeat('01',30),'hex'))"));
            sql.executeUpdate("INSERT INTO credential_nonce_registry (owner_id, source_id, key_version, nonce) VALUES ('owner-a', '10000000-0000-0000-0000-000000000001', 1, decode(repeat('01',12),'hex'))");
            sql.executeUpdate("INSERT INTO credential_envelopes (owner_id, source_id, key_version, revision, envelope) VALUES ('owner-a', '10000000-0000-0000-0000-000000000001', 1, 1, decode(repeat('01',30),'hex'))");
            org.junit.jupiter.api.Assertions.assertThrows(java.sql.SQLException.class, () -> sql.executeUpdate(
                    "INSERT INTO credential_nonce_registry (owner_id, source_id, key_version, nonce) VALUES ('owner-a', '10000000-0000-0000-0000-000000000001', 1, decode(repeat('01',12),'hex'))"));
        } finally {
            try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) {
                sql.execute("DROP SCHEMA " + schema + " CASCADE");
            }
        }
    }
    @Test
    void upgradesVersionEightWithoutBindingExistingSources() throws Exception {
        String url = System.getenv("TEST_DB_URL");
        String user = System.getenv("TEST_DB_USERNAME");
        String password = System.getenv("TEST_DB_PASSWORD");
        if (url == null || !url.endsWith("/gastos_test")) throw new IllegalStateException("Expected dedicated test database");
        String schema = "binding_" + UUID.randomUUID().toString().replace("-", "");
        Flyway.configure().dataSource(url, user, password).schemas(schema).target("8").load().migrate();
        try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) {
            sql.execute("SET search_path TO " + schema);
            sql.executeUpdate("INSERT INTO reconciliation_sources (id, owner_id) VALUES ('10000000-0000-0000-0000-000000000001', 'owner-a')");
            Flyway.configure().dataSource(url, user, password).schemas(schema).load().migrate();
            try (var result = sql.executeQuery("SELECT (SELECT count(*) FROM reconciliation_sources), (SELECT count(*) FROM synthetic_source_bindings)")) {
                org.junit.jupiter.api.Assertions.assertTrue(result.next());
                assertEquals(1, result.getInt(1));
                assertEquals(0, result.getInt(2));
            }
            org.junit.jupiter.api.Assertions.assertThrows(java.sql.SQLException.class, () -> sql.executeUpdate(
                    "INSERT INTO synthetic_source_bindings VALUES ('owner-b', '10000000-0000-0000-0000-000000000001', '20000000-0000-0000-0000-000000000001')"));
            sql.executeUpdate("INSERT INTO synthetic_source_bindings VALUES ('owner-a', '10000000-0000-0000-0000-000000000001', '20000000-0000-0000-0000-000000000001')");
            org.junit.jupiter.api.Assertions.assertThrows(java.sql.SQLException.class, () -> sql.executeUpdate(
                    "INSERT INTO synthetic_source_bindings VALUES ('owner-a', '10000000-0000-0000-0000-000000000001', '20000000-0000-0000-0000-000000000002')"));
        } finally {
            try (var connection = DriverManager.getConnection(url, user, password); var sql = connection.createStatement()) {
                sql.execute("DROP SCHEMA " + schema + " CASCADE");
            }
        }
    }
}
