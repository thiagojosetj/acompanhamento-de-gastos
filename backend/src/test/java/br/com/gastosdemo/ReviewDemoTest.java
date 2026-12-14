package br.com.gastosdemo;

import static java.util.UUID.randomUUID;
import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.web.MockHttpServletRequest;

class ReviewDemoTest {
    static final String DEMO_PASSWORD = "synthetic-review-only";

    private static Map<String, String> inputs() {
        String url = System.getenv("TEST_DB_URL");
        if (url == null || !url.matches("jdbc:postgresql://127[.]0[.]0[.]1:[0-9]{1,5}/gastos_test")
                || !"synthetic".equals(System.getenv("TEST_DB_USERNAME"))) {
            throw new IllegalStateException("Dedicated local database required");
        }
        return Map.of("REVIEW_PORT", url.split(":")[3].split("/")[0],
                "REVIEW_GATE", randomUUID().toString().replace("-", ""),
                "REVIEW_DB_SECRET", System.getenv("TEST_DB_PASSWORD"),
                "REVIEW_PASSWORD", DEMO_PASSWORD, "REVIEW_SMOKE", "true");
    }

    private static JdbcTemplate catalog() {
        var env = inputs();
        return new JdbcTemplate(new DriverManagerDataSource(System.getenv("TEST_DB_URL"),
                "synthetic", env.get("REVIEW_DB_SECRET")));
    }

    private static int schemaCount(JdbcTemplate jdbc) {
        return jdbc.queryForObject("SELECT count(*) FROM pg_catalog.pg_namespace", Integer.class);
    }

    static org.springframework.boot.web.servlet.context.AnnotationConfigServletWebServerApplicationContext disposableServer() {
        var env = inputs();
        catalog().execute("CREATE SCHEMA review_gate_" + env.get("REVIEW_GATE"));
        return ReviewDemo.launch(new String[0], env, ReviewDemo::open);
    }

    @Test
    void badSettingsFailBeforeAnyConnection() {
        AtomicInteger calls = new AtomicInteger();
        for (String option : List.of("SPRING_PROFILES_ACTIVE", "spring.datasource.url", "SERVER_ADDRESS",
                "DB_URL", "APP_USERNAME", "JAVA_TOOL_OPTIONS", "REVIEW_URL", "SERVER_PORT",
                "JDK_JAVA_OPTIONS", "_JAVA_OPTIONS", "REVIEW_HOST", "PGHOST", "SPRING_APPLICATION_JSON")) {
            var env = new HashMap<>(inputs());
            env.put(option, "remote");
            assertThrows(IllegalArgumentException.class, () -> ReviewDemo.launch(new String[0], env,
                    settings -> calls.incrementAndGet()));
        }
        for (String key : inputs().keySet()) {
            var env = new HashMap<>(inputs());
            env.remove(key);
            assertThrows(IllegalArgumentException.class, () -> ReviewDemo.launch(new String[0], env,
                    settings -> calls.incrementAndGet()));
        }
        for (String port : List.of("0", "65536", "-1", "01", "5432/db", "5432?x", "localhost:5432", " 5432")) {
            var env = new HashMap<>(inputs());
            env.put("REVIEW_PORT", port);
            assertThrows(IllegalArgumentException.class, () -> ReviewDemo.launch(new String[0], env,
                    settings -> calls.incrementAndGet()));
        }
        for (var invalid : Map.of("REVIEW_GATE", "bad'", "REVIEW_PASSWORD", "á".repeat(37),
                "REVIEW_DB_SECRET", " ", "REVIEW_SMOKE", "yes").entrySet()) {
            var env = new HashMap<>(inputs());
            env.put(invalid.getKey(), invalid.getValue());
            assertThrows(IllegalArgumentException.class, () -> ReviewDemo.launch(new String[0], env,
                    settings -> calls.incrementAndGet()));
        }
        for (String password : List.of("synthetic-${secret}", "synthetic-#{value}", "a".repeat(11), " ".repeat(20))) {
            var env = new HashMap<>(inputs());
            env.put("REVIEW_PASSWORD", password);
            assertThrows(IllegalArgumentException.class, () -> ReviewDemo.launch(new String[0], env,
                    settings -> calls.incrementAndGet()));
        }
        assertThrows(IllegalArgumentException.class, () -> ReviewDemo.launch(
                new String[]{"--spring.profiles.active=remote"}, inputs(), settings -> calls.incrementAndGet()));
        assertEquals(0, calls.get());
    }

    @Test
    void missingProofDoesNotCreateOrMigrateAnything() {
        var jdbc = catalog();
        int before = schemaCount(jdbc);
        var env = inputs();
        var refusal = assertThrows(CannotGetJdbcConnectionException.class,
                () -> ReviewDemo.launch(new String[0], env, ReviewDemo::open));
        assertEquals("Missing proof of disposable database", refusal.getMostSpecificCause().getMessage());
        assertEquals(before, schemaCount(jdbc));
    }

    @Test
    void ordinaryAndRemoteProfilesHaveNoReviewWeb() {
        for (String profiles : List.of("default", "synthetic-integration", "synthetic-review",
                "synthetic-integration,synthetic-review,remote")) {
            new ApplicationContextRunner().withPropertyValues("spring.profiles.active=" + profiles)
                    .withUserConfiguration(ReviewWeb.class).run(context -> {
                        assertNull(context.getStartupFailure());
                        assertTrue(context.getBeansOfType(ReviewWeb.class).isEmpty());
                    });
        }
    }

    @Test
    void localSocketHostOriginAndNoProxyAreAllRequired() {
        var request = new MockHttpServletRequest();
        request.setLocalPort(8251);
        request.setLocalAddr("127.0.0.1");
        request.setRemoteAddr("127.0.0.1");
        request.addHeader("Host", "127.0.0.1:8251");
        assertTrue(ReviewWeb.local(request));
        request.setRemoteAddr("192.0.2.1");
        assertFalse(ReviewWeb.local(request));
        request.setRemoteAddr("127.0.0.1");
        request.setLocalAddr("0.0.0.0");
        assertFalse(ReviewWeb.local(request));
        request.setLocalAddr("127.0.0.1");
        request.addHeader("Host", "127.0.0.1:8251");
        assertFalse(ReviewWeb.local(request));
        request.removeHeader("Host");
        request.addHeader("Host", "127.0.0.1:8252");
        assertFalse(ReviewWeb.local(request));
        request.removeHeader("Host");
        request.addHeader("Host", "127.0.0.1:8251");
        request.addHeader("Origin", "http://127.0.0.1:8251");
        assertTrue(ReviewWeb.local(request));
        request.addHeader("Origin", "http://127.0.0.1:8251");
        assertFalse(ReviewWeb.local(request));
    }

    @Test
    void localServerUsesFreshSchemaSeparateCookiesAuthCsrfAndNoCommonPanel() throws Exception {
        var jdbc = catalog();
        var env = inputs();
        String gate = "review_gate_" + env.get("REVIEW_GATE");
        jdbc.execute("CREATE SCHEMA " + gate);
        int before = schemaCount(jdbc);
        try (var server = ReviewDemo.launch(new String[0], env, ReviewDemo::open);
             var http = HttpClient.newBuilder().cookieHandler(new CookieManager()).build()) {
            assertEquals(before + 1, schemaCount(jdbc));
            var isolated = server.getBean(JdbcTemplate.class);
            String schema = isolated.queryForObject("SELECT current_schema()", String.class);
            assertTrue(schema.matches("review_[0-9a-f]{32}"));
            assertNotEquals(gate, schema);
            assertEquals(8, isolated.queryForObject("SELECT count(*) FROM reconciliation_captures", Integer.class));
            assertEquals(Set.of("synthetic-review", "synthetic-integration"),
                    Set.of(server.getEnvironment().getActiveProfiles()));
            assertNull(server.getEnvironment().getProperty("DB_URL"));
            var base = ReviewDemo.address(server);
            assertEquals("127.0.0.1", base.getHost());
            assertTrue(base.getPort() > 0);
            var tomcat = (org.springframework.boot.web.embedded.tomcat.TomcatWebServer) server.getWebServer();
            var protocol = (org.apache.coyote.http11.Http11NioProtocol) tomcat.getTomcat().getConnector().getProtocolHandler();
            assertEquals("127.0.0.1", protocol.getAddress().getHostAddress());
            for (String header : List.of("Forwarded", "x-FoRwArDeD-Test", "Via", "X-Real-IP",
                    "Origin", "Sec-Fetch-Site")) {
                assertEquals(403, send(http, base, "api/csrf", null, null, header, "cross-site").statusCode());
            }
            var csrf = send(http, base, "api/csrf", null, null);
            assertEquals(200, csrf.statusCode());
            String cookie = csrf.headers().firstValue("set-cookie").orElseThrow();
            assertTrue(cookie.startsWith("GASTOSDEMO"));
            assertTrue(cookie.contains("HttpOnly") && cookie.contains("SameSite=Strict"));
            assertTrue(cookie.contains("Path=" + base.getPath().replaceFirst("/$", "")));
            assertTrue(csrf.headers().firstValue("Content-Security-Policy").isPresent());
            assertEquals(401, send(http, base, "api/revisao/status", null, null).statusCode());
            String form = "username=demo&password=" + DEMO_PASSWORD;
            // An unauthenticated error dispatch is also protected by the security chain.
            assertEquals(401, send(http, base, "login", form, null).statusCode());
            assertEquals(401, send(http, base, "api/revisao/status", null, null).statusCode());
            assertEquals(204, send(http, base, "login", form, token(csrf)).statusCode());
            var status = send(http, base, "api/revisao/status", null, null);
            assertEquals(200, status.statusCode());
            assertEquals("{\"synthetic\":true}", status.body());
            assertEquals(404, send(http, base, "", null, null, "Accept", "text/html").statusCode());
            for (String path : List.of("api/transactions?month=2026-12", "api/accounts", "api/categories",
                    "api/ledger-operations/context", "app.js", "index.html")) {
                assertEquals(404, send(http, base, path, null, null).statusCode());
            }
            var fresh = send(http, base, "api/csrf", null, null);
            assertEquals(403, send(http, base, "logout", "", null).statusCode());
            assertEquals(204, send(http, base, "logout", "", token(fresh)).statusCode());
            assertEquals(401, send(http, base, "api/revisao/status", null, null).statusCode());
            var data = server.getBean(javax.sql.DataSource.class);
            jdbc.execute("ALTER SCHEMA " + gate + " RENAME TO retired_" + env.get("REVIEW_GATE"));
            var refusal = assertThrows(CannotGetJdbcConnectionException.class,
                    () -> isolated.queryForObject("SELECT 1", Integer.class));
            assertEquals("Missing proof of disposable database", refusal.getMostSpecificCause().getMessage());
            assertThrows(java.sql.SQLFeatureNotSupportedException.class, () -> data.getConnection("another", "invalid"));
        }
    }

    static String token(HttpResponse<String> response) throws Exception {
        return new ObjectMapper().readTree(response.body()).required("token").asText();
    }

    static HttpResponse<String> send(HttpClient client, URI base, String path, String form, String csrf,
                                     String... headers) throws Exception {
        var builder = HttpRequest.newBuilder(base.resolve(path)).timeout(Duration.ofSeconds(10));
        if (headers.length > 0) builder.headers(headers);
        if (csrf != null) builder.header("X-CSRF-TOKEN", csrf);
        if (form != null) builder.header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form, StandardCharsets.UTF_8));
        var response = client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        assertTrue(response.headers().firstValue("Cache-Control").orElse("").contains("no-store"));
        return response;
    }
}
