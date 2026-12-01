package br.com.acompanhamento.ledger;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.sql.DriverManager;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;

class MigrationTest {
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
}
