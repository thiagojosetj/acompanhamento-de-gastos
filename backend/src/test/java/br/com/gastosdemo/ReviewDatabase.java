package br.com.gastosdemo;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.AbstractDataSource;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/** Every connection, including migrations, must prove it reached the disposable database. */
final class ReviewDatabase extends AbstractDataSource {
    private final DataSource source;
    private final String marker;
    private final String schema;

    private ReviewDatabase(ReviewDemo.Settings settings, String schema) {
        String url = "jdbc:postgresql://127.0.0.1:" + settings.port() + "/gastos_test?currentSchema=" + schema;
        this.source = new DriverManagerDataSource(url, "synthetic", settings.dbSecret());
        this.marker = "review_gate_" + settings.gate();
        this.schema = schema;
    }

    static DataSource migrate(ReviewDemo.Settings settings) {
        String schema = "review_" + java.util.UUID.randomUUID().toString().replace("-", "");
        new JdbcTemplate(new ReviewDatabase(settings, "pg_catalog")).execute("CREATE SCHEMA " + schema);
        var data = new ReviewDatabase(settings, schema);
        Flyway.configure().dataSource(data).schemas(schema).defaultSchema(schema).createSchemas(false)
                .locations("classpath:db/migration").load().migrate();
        return data;
    }

    @Override
    public Connection getConnection() throws SQLException {
        var connection = source.getConnection();
        try {
            try (var statement = connection.prepareStatement("""
                    SELECT current_database() = 'gastos_test' AND current_user = 'synthetic'
                      AND pg_catalog.current_schema() = ?
                      AND EXISTS (SELECT 1 FROM pg_catalog.pg_namespace n
                          JOIN pg_catalog.pg_roles r ON r.oid = n.nspowner
                          WHERE n.nspname = ? AND r.rolname = current_user)
                    """)) {
                statement.setString(1, schema);
                statement.setString(2, marker);
                try (var row = statement.executeQuery()) {
                    if (!row.next() || !row.getBoolean(1)) {
                        throw new SQLException("Missing proof of disposable database");
                    }
                }
            }
            return connection;
        } catch (SQLException | RuntimeException | Error e) {
            try { connection.close(); } catch (SQLException close) { e.addSuppressed(close); }
            throw e;
        }
    }

    @Override
    public Connection getConnection(String username, String password) throws SQLException {
        throw new SQLFeatureNotSupportedException("Demo credentials cannot be overridden");
    }
}
