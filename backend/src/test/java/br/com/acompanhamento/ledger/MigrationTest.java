package br.com.acompanhamento.ledger;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.sql.DriverManager;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;

class MigrationTest {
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
