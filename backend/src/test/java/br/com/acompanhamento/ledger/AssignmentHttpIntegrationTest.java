package br.com.acompanhamento.ledger;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.zaxxer.hikari.HikariDataSource;
import java.io.ByteArrayInputStream;
import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {"APP_USERNAME=test-owner", "APP_PASSWORD=test-only-password"})
@org.springframework.test.context.ActiveProfiles("synthetic-integration")
class AssignmentHttpIntegrationTest {
    private static final String SCHEMA = "http_" + UUID.randomUUID().toString().replace("-", "");
    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired HikariDataSource datasource;
    private final ObjectMapper mapper = new ObjectMapper();

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        String url = System.getenv("TEST_DB_URL");
        if (url == null || !url.endsWith("/gastos_test")) throw new IllegalStateException("Expected dedicated test database");
        registry.add("spring.datasource.url", () -> url + "?currentSchema=" + SCHEMA);
        registry.add("spring.flyway.schemas", () -> SCHEMA);
        registry.add("spring.flyway.default-schema", () -> SCHEMA);
        registry.add("spring.datasource.username", () -> System.getenv("TEST_DB_USERNAME"));
        registry.add("spring.datasource.password", () -> System.getenv("TEST_DB_PASSWORD"));
    }

    @org.junit.jupiter.api.AfterAll
    static void removeSyntheticSchema() throws Exception {
        try (var connection = java.sql.DriverManager.getConnection(System.getenv("TEST_DB_URL"), System.getenv("TEST_DB_USERNAME"), System.getenv("TEST_DB_PASSWORD"));
             var statement = connection.createStatement()) {
            statement.execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE");
        }
    }

    @Test
    void chunkedRequestIsBoundedAndSlowBodyDoesNotHoldDatabaseConnection() throws Exception {
        var cookies = new CookieManager();
        var client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).cookieHandler(cookies).connectTimeout(Duration.ofSeconds(5)).build();
        URI base = URI.create("http://127.0.0.1:" + port);
        var csrf = csrf(client, base);
        var login = HttpRequest.newBuilder(base.resolve("/login")).header("Content-Type", "application/x-www-form-urlencoded")
                .header(csrf.header(), csrf.token()).POST(HttpRequest.BodyPublishers.ofString("username=test-owner&password=test-only-password")).build();
        assertEquals(204, client.send(login, HttpResponse.BodyHandlers.discarding()).statusCode());
        csrf = csrf(client, base);
        UUID transaction = UUID.randomUUID();
        jdbc.update("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind) VALUES (?, 'test-owner', '2024-01-01', 'synthetic', 100, 'EXPENSE')", transaction);
        String body = "{\"action\":\"CATEGORY\",\"targetId\":\"" + transaction + "\",\"revision\":0,\"value\":null}";
        URI target = base.resolve("/api/ledger-operations/" + UUID.randomUUID() + "/assignment");
        var noCsrf = HttpRequest.newBuilder(target).header("Content-Type", "application/json")
                .PUT(HttpRequest.BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8)))).build();
        assertEquals(403, client.send(noCsrf, HttpResponse.BodyHandlers.discarding()).statusCode());
        var large = HttpRequest.newBuilder(target).header("Content-Type", "application/json").header(csrf.header(), csrf.token())
                .PUT(HttpRequest.BodyPublishers.ofInputStream(() -> new ByteArrayInputStream("x".repeat(4097).getBytes(StandardCharsets.UTF_8)))).build();
        assertEquals(413, client.send(large, HttpResponse.BodyHandlers.discarding()).statusCode());

        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        String cookie = cookies.getCookieStore().getCookies().stream().filter(item -> "JSESSIONID".equals(item.getName())).findFirst().orElseThrow().getValue();
        try (var socket = new java.net.Socket("127.0.0.1", port)) {
            socket.setSoTimeout(10000);
            var out = socket.getOutputStream();
            String headers = "PUT " + target.getPath() + " HTTP/1.1\r\nHost: 127.0.0.1:" + port + "\r\nCookie: JSESSIONID=" + cookie
                    + "\r\n" + csrf.header() + ": " + csrf.token() + "\r\nContent-Type: application/json\r\nTransfer-Encoding: chunked\r\nConnection: close\r\n\r\n";
            out.write(headers.getBytes(StandardCharsets.US_ASCII));
            out.write("a\r\n".getBytes(StandardCharsets.US_ASCII)); out.write(bytes, 0, 10); out.write("\r\n".getBytes(StandardCharsets.US_ASCII)); out.flush();
            boolean inHandler = false;
            for (int attempt = 0; attempt < 100 && !inHandler; attempt++) {
                inHandler = Thread.getAllStackTraces().values().stream().flatMap(java.util.Arrays::stream)
                        .anyMatch(frame -> frame.getClassName().equals(LedgerOperationController.class.getName()) && frame.getMethodName().equals("assign"));
                if (!inHandler) Thread.sleep(20);
            }
            assertTrue(inHandler, "server did not begin reading the chunked request");
            assertEquals(0, datasource.getHikariPoolMXBean().getActiveConnections(), "request body must not occupy a database connection");
            out.write((Integer.toHexString(bytes.length - 10) + "\r\n").getBytes(StandardCharsets.US_ASCII));
            out.write(bytes, 10, bytes.length - 10); out.write("\r\n0\r\n\r\n".getBytes(StandardCharsets.US_ASCII)); out.flush();
            var reader = new java.io.BufferedReader(new java.io.InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
            assertTrue(reader.readLine().startsWith("HTTP/1.1 204"));
        }
        assertEquals(1L, jdbc.queryForObject("SELECT revision FROM manual_transactions WHERE id = ? AND owner_id = 'test-owner'", Long.class, transaction));
        UUID other = UUID.randomUUID();
        jdbc.update("INSERT INTO manual_transactions (id, owner_id, occurred_on, description, amount_minor, kind) VALUES (?, 'synthetic-other', '2024-01-01', 'synthetic', 100, 'EXPENSE')", other);
        String foreign = body.replace(transaction.toString(), other.toString());
        var foreignRequest = HttpRequest.newBuilder(base.resolve("/api/ledger-operations/" + UUID.randomUUID() + "/assignment"))
                .header("Content-Type", "application/json").header(csrf.header(), csrf.token())
                .PUT(HttpRequest.BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(foreign.getBytes(StandardCharsets.UTF_8)))).build();
        assertEquals(404, client.send(foreignRequest, HttpResponse.BodyHandlers.discarding()).statusCode());
        var wrongType = HttpRequest.newBuilder(target).header("Content-Type", "text/plain").header(csrf.header(), csrf.token())
                .PUT(HttpRequest.BodyPublishers.ofString(body)).build();
        assertEquals(415, client.send(wrongType, HttpResponse.BodyHandlers.discarding()).statusCode());
    }

    private Csrf csrf(HttpClient client, URI base) throws Exception {
        var response = client.send(HttpRequest.newBuilder(base.resolve("/api/csrf")).GET().build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, response.statusCode());
        var json = mapper.readTree(response.body());
        return new Csrf(json.get("headerName").asText(), json.get("token").asText());
    }
    record Csrf(String header, String token) { }

}
