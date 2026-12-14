package br.com.gastosdemo;

import static br.com.gastosdemo.ReviewDemoTest.*;
import static java.util.UUID.randomUUID;
import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.web.servlet.context.AnnotationConfigServletWebServerApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;

class ReviewQueriesApiTest {
    static final String ROOT = "api/revisao/";
    static final String CONTEXT = "X-Review-Context";
    static final ObjectMapper JSON = new ObjectMapper();
    private static AnnotationConfigServletWebServerApplicationContext server;
    private static URI base;
    private static JdbcTemplate jdbc;

    @BeforeAll
    static void init() {
        server = disposableServer();
        base = ReviewDemo.address(server);
        jdbc = server.getBean(JdbcTemplate.class);
        extraOwner(server);
    }

    static void extraOwner(AnnotationConfigServletWebServerApplicationContext app) {
        var users = (InMemoryUserDetailsManager) app.getBean(UserDetailsService.class);
        users.createUser(User.withUsername("secondary")
                .password(app.getBean(PasswordEncoder.class).encode(DEMO_PASSWORD)).roles("USER").build());
    }

    @AfterAll
    static void close() {
        if (server != null) server.close();
    }

    static HttpClient browser() {
        return HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
    }

    static String login(HttpClient client, URI url, String user) throws Exception {
        var csrf = send(client, url, "api/csrf", null, null);
        assertEquals(204, send(client, url, "login", "username=" + user + "&password=" + DEMO_PASSWORD,
                token(csrf)).statusCode());
        var response = send(client, url, ROOT + "contexto", null, null);
        assertEquals(200, response.statusCode());
        var body = JSON.readTree(response.body());
        assertEquals(2, body.size());
        String scope = body.required("receiptScope").textValue();
        assertEquals(scope, UUID.fromString(scope).toString());
        String context = body.required("context").textValue();
        assertEquals(context, UUID.fromString(context).toString());
        assertNotEquals(scope, context);
        return context;
    }

    private static HttpResponse<String> get(HttpClient client, String path, String context) throws Exception {
        return send(client, base, ROOT + path, null, null, CONTEXT, context);
    }

    private static JsonNode page(HttpClient client, String path, String context) throws Exception {
        var response = get(client, path, context);
        assertEquals(200, response.statusCode());
        var body = JSON.readTree(response.body());
        assertEquals(2, body.size());
        assertTrue(body.required("entries").isArray());
        assertTrue(body.has("next"));
        return body;
    }

    private static List<String> column(JsonNode rows, String key) {
        return StreamSupport.stream(rows.spliterator(), false).map(v -> v.required(key).textValue()).toList();
    }

    @Test
    void pagesKeepUnknownsAndNoAutomaticLinksOrCombinedTotals() throws Exception {
        try (var client = browser()) {
            String context = login(client, base, "demo");
            var a = page(client, "capturas?size=3", context);
            var first = a.required("entries");
            assertEquals(3, first.size());
            assertEquals(List.of("4275", "125000", "-3650"), column(first, "amountMinor"));
            assertEquals(List.of("2026-12-01", "2026-12-02", "2026-12-03"), column(first, "date"));
            assertEquals(List.of("CONFIRMED", "CONFIRMED", "PENDING"), column(first, "state"));
            assertEquals("BRL", first.get(2).required("currency").textValue());
            assertEquals("1", first.get(0).at("/origin/currentGeneration").textValue());
            assertEquals("2", first.get(1).at("/origin/currentGeneration").textValue());
            assertNotEquals(first.get(0).at("/origin/source"), first.get(1).at("/origin/source"));
            assertEquals("0", first.get(0).at("/decision/revision").textValue());
            assertEquals(Set.of("LINK", "REJECT"), Set.copyOf(JSON.readerForListOf(String.class)
                    .<List<String>>readValue(first.get(0).at("/decision/actions"))));
            assertEquals(first.get(2).required("id"), a.required("next"));
            var b = page(client, "capturas?after=" + a.get("next").asText() + "&size=50", context);
            assertTrue(b.get("next").isNull());
            var rest = b.get("entries");
            assertEquals(5, rest.size());
            assertTrue(rest.get(0).at("/decision/openConflict").booleanValue());
            assertEquals("[\"REJECT\"]", rest.get(0).at("/decision/actions").toString());
            assertTrue(rest.get(1).required("amountMinor").isNull());
            assertEquals("1", rest.get(2).at("/origin/captureGeneration").textValue());
            assertEquals("2", rest.get(2).at("/origin/currentGeneration").textValue());
            assertEquals("SANDBOX", rest.get(3).at("/origin/reader").textValue());
            assertEquals("UNKNOWN", rest.get(4).at("/origin/reader").textValue());
            assertEquals("UNKNOWN", rest.get(4).required("state").textValue());
            assertTrue(rest.get(4).required("currency").isNull());
            assertTrue(rest.get(4).required("date").isNull());
            assertTrue(rest.get(4).at("/decision/revision").isNull());
            assertTrue(rest.get(4).at("/decision/priorHistoryUnknown").booleanValue());
            for (int row : List.of(2, 3, 4)) assertEquals("[]", rest.get(row).at("/decision/actions").toString());
            var last = page(client, "capturas?after=" + rest.get(4).get("id").asText(), context);
            assertTrue(last.get("entries").isEmpty());
            assertTrue(last.get("next").isNull());
            var manuals = page(client, "manuais?size=2", context);
            assertEquals(List.of("EXPENSE", "INCOME"), column(manuals.get("entries"), "kind"));
            var more = page(client, "manuais?size=3&after=" + manuals.get("next").asText(), context);
            assertTrue(more.get("next").isNull());
            assertEquals(List.of("OWN_TRANSFER", "CARD_PURCHASE", "INVOICE_PAYMENT"), column(more.get("entries"), "kind"));
            assertEquals(List.of("25000", "7980", "18750"), column(more.get("entries"), "amountMinor"));
            assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM reconciliation_links WHERE owner_id = 'demo'", Integer.class));
            assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM synthetic_capture_rejections", Integer.class));
            assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM synthetic_decision_events", Integer.class));
            assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM synthetic_decision_receipts", Integer.class));
            assertEquals(5, jdbc.queryForObject("SELECT count(*) FROM manual_transactions WHERE owner_id = 'demo'", Integer.class));
        }
    }

    @Test
    void anonymousForeignExpiredAndDuplicateContextsCannotRead() throws Exception {
        try (var client = browser(); var second = browser()) {
            assertEquals(401, send(client, base, ROOT + "contexto", null, null).statusCode());
            assertEquals(401, get(client, "capturas", randomUUID().toString()).statusCode());
            var first = login(client, base, "demo");
            var newer = login(second, base, "demo");
            assertNotEquals(first, newer);
            var again = send(client, base, ROOT + "contexto", null, null);
            assertEquals(first, JSON.readTree(again.body()).get("context").asText());
            String scope = receiptScope(client);
            assertEquals(scope, receiptScope(second));
            assertEquals(412, get(client, "capturas", scope).statusCode());
            for (String path : List.of("manuais", "capturas")) {
                assertEquals(412, send(client, base, ROOT + path, null, null).statusCode());
                assertEquals(412, get(client, path, newer).statusCode());
                assertEquals(412, send(client, base, ROOT + path, null, null, CONTEXT, first, CONTEXT, first).statusCode());
                assertEquals(200, get(client, path, first).statusCode());
            }
            var change = login(client, base, "secondary");
            assertNotEquals(first, change);
            assertNotEquals(scope, receiptScope(client));
            assertEquals(412, get(client, "capturas", first).statusCode());
            var token = token(send(client, base, "api/csrf", null, null));
            assertEquals(204, send(client, base, "logout", "", token).statusCode());
            assertEquals(401, get(client, "manuais", change).statusCode());
            assertEquals(401, get(client, "capturas", first).statusCode());
            var renewed = login(client, base, "demo");
            assertNotEquals(first, renewed);
            assertEquals(scope, receiptScope(client));
            assertEquals(412, get(client, "manuais", first).statusCode());
        }
    }

    private static String receiptScope(HttpClient client) throws Exception {
        var response = send(client, base, ROOT + "contexto", null, null);
        assertEquals(200, response.statusCode());
        return JSON.readTree(response.body()).required("receiptScope").asText();
    }

    @Test
    void expiryAtTheServerInvalidatesTheOldViewEvenWithTheCookiePresent() throws Exception {
        try (var client = browser()) {
            var context = login(client, base, "demo");
            var cookies = (CookieManager) client.cookieHandler().orElseThrow();
            String id = cookies.getCookieStore().getCookies().stream().filter(c -> c.getName().startsWith("GASTOSDEMO"))
                    .findFirst().orElseThrow().getValue();
            var tomcat = (org.springframework.boot.web.embedded.tomcat.TomcatWebServer) server.getWebServer();
            var web = (org.apache.catalina.Context) tomcat.getTomcat().getHost()
                    .findChild(server.getServletContext().getContextPath());
            var session = web.getManager().findSession(id);
            assertNotNull(session);
            session.expire();
            assertEquals(401, get(client, "capturas", context).statusCode());
            var renew = login(client, base, "demo");
            assertNotEquals(context, renew);
            assertEquals(412, get(client, "capturas", context).statusCode());
        }
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({"capturas,reconciliation_captures,true", "manuais,manual_transactions,false"})
    void stalePagesCannotEscapeWhileAnotherTabChangesTheSession(String path, String table, boolean switchUser) throws Exception {
        try (var client = browser();
             var pool = java.util.concurrent.Executors.newSingleThreadExecutor();
             var connection = server.getBean(javax.sql.DataSource.class).getConnection();
             var lock = connection.createStatement()) {
            var context = login(client, base, "demo");
            var csrf = token(send(client, base, "api/csrf", null, null));
            connection.setAutoCommit(false);
            java.util.concurrent.Future<HttpResponse<String>> waiting;
            try {
                lock.execute("LOCK TABLE " + table + " IN ACCESS EXCLUSIVE MODE");
                int pid;
                try (var result = lock.executeQuery("SELECT pg_backend_pid()")) {
                    assertTrue(result.next());
                    pid = result.getInt(1);
                }
                waiting = pool.submit(() -> get(client, path, context));
                awaitBlocker(jdbc, pid);
                if (switchUser) login(client, base, "secondary");
                else assertEquals(204, send(client, base, "logout", "", csrf).statusCode());
            } finally {
                connection.rollback();
            }
            var stale = waiting.get(10, java.util.concurrent.TimeUnit.SECONDS);
            assertTrue(Set.of(401, 412).contains(stale.statusCode()), () -> "HTTP " + stale.statusCode());
            assertFalse(stale.body().contains("entries"));
        }
    }

    static void awaitBlocker(JdbcTemplate db, int pid) throws Exception {
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            if (Boolean.TRUE.equals(db.queryForObject("""
                    SELECT EXISTS (SELECT 1 FROM pg_stat_activity
                    WHERE datname = current_database() AND ? = ANY(pg_blocking_pids(pid)))
                    """, Boolean.class, pid))) return;
            Thread.sleep(25);
        }
        fail("The HTTP request never waited on the database lock");
    }

    @Test
    void ignoresNoUnknownOrAmbiguousPaginationInput() throws Exception {
        try (var client = browser()) {
            var context = login(client, base, "demo");
            for (String param : List.of("owner=demo", "owner_id=secondary", "size=0", "size=51", "size=-1",
                    "size=05", "size=1&size=1", "size=2147483648", "size=1.5", "after=", "after=1-1-1-1-1",
                    "after=" + randomUUID() + "&after=" + randomUUID(), "unknown=1", "size=1&owner=demo")) {
                for (String path : List.of("manuais", "capturas")) {
                    var refusal = get(client, path + "?" + param, context);
                    assertEquals(400, refusal.statusCode());
                    assertFalse(refusal.body().contains("secondary"));
                }
            }
            assertEquals(400, get(client, "contexto?owner=secondary", context).statusCode());
            assertEquals(5, page(client, "capturas", context).get("entries").size());
            assertEquals(1, page(client, "manuais?size=1", context).get("entries").size());
        }
    }

    @Test
    void serializesExactLongsWithoutLeakingFreeTextOrExternalIdentifiersBetweenOwners() throws Exception {
        UUID source = randomUUID(), item = randomUUID(), capture = randomUUID(), manual = randomUUID();
        jdbc.update("INSERT INTO reconciliation_sources (id, owner_id) VALUES (?, 'secondary')", source);
        jdbc.update("INSERT INTO synthetic_source_bindings (owner_id, source_id, item_id) VALUES ('secondary', ?, ?)", source, item);
        jdbc.update("""
                INSERT INTO reconciliation_captures (owner_id, source_id, id, amount_minor, currency, capture_state,
                    external_account_key, external_record_key)
                VALUES ('secondary', ?, ?, ?, 'BRL', 'CONFIRMED', 'test-account-key', 'test-record-key')
                """, source, capture, Long.MIN_VALUE);
        jdbc.update("""
                INSERT INTO manual_transactions (owner_id, id, amount_minor, kind, occurred_on, description, revision)
                VALUES ('secondary', ?, 1, 'INCOME', DATE '2026-12-01', 'test-private-description', ?)
                """, manual, 9_007_199_254_740_993L);
        try (var client = browser()) {
            var context = login(client, base, "secondary");
            var captures = page(client, "capturas", context).get("entries");
            var manuals = page(client, "manuais", context).get("entries");
            assertEquals(List.of(capture.toString()), column(captures, "id"));
            assertEquals(List.of(manual.toString()), column(manuals, "id"));
            assertEquals(List.of("-9223372036854775808"), column(captures, "amountMinor"));
            assertEquals(List.of("9007199254740993"), column(manuals, "revision"));
            String result = captures.toString() + manuals;
            for (String denied : List.of("test-private-description", "test-account-key", "test-record-key",
                    "external", "description", "secondary", "owner", "itemId", item.toString(), DEMO_PASSWORD)) {
                assertFalse(result.contains(denied));
            }
            var other = login(client, base, "demo");
            assertFalse(page(client, "capturas?size=50", other).toString().contains(capture.toString()));
            assertFalse(page(client, "manuais?size=50", other).toString().contains(manual.toString()));
        }
    }
}
