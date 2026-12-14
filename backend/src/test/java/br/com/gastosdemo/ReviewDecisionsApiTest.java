package br.com.gastosdemo;

import static br.com.gastosdemo.ReviewDemoTest.*;
import static br.com.gastosdemo.ReviewQueriesApiTest.*;
import static java.util.UUID.randomUUID;
import static org.junit.jupiter.api.Assertions.*;

import br.com.acompanhamento.domain.MonthlyTotals;
import br.com.acompanhamento.domain.Transaction;
import br.com.acompanhamento.ledger.LedgerRepository;
import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.YearMonth;
import java.util.Currency;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.web.servlet.context.AnnotationConfigServletWebServerApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;

/** Real loopback requests, independent sessions and the same disposable schema as the demo. */
class ReviewDecisionsApiTest {
    private static final String OPERATIONS = ROOT + "decisoes/";
    private static final long WIDE = 9_007_199_254_740_993L;
    private static AnnotationConfigServletWebServerApplicationContext server;
    private static URI base;
    private static JdbcTemplate jdbc;

    @BeforeAll
    static void start() {
        server = disposableServer();
        base = ReviewDemo.address(server);
        jdbc = server.getBean(JdbcTemplate.class);
        extraOwner(server);
    }

    @AfterAll
    static void close() {
        if (server != null) server.close();
    }

    private final UUID source = randomUUID(), capture = randomUUID(), manual = randomUUID();
    private final String operation = randomUUID().toString();

    private void seed(long revision) {
        jdbc.update("INSERT INTO reconciliation_sources (id, owner_id) VALUES (?, 'demo')", source);
        UUID item = randomUUID();
        jdbc.update("INSERT INTO synthetic_source_bindings (source_id, owner_id, item_id) VALUES (?, 'demo', ?)", source, item);
        jdbc.update("INSERT INTO reconciliation_captures (owner_id, source_id, id) VALUES ('demo', ?, ?)", source, capture);
        jdbc.update("""
                INSERT INTO synthetic_capture_provenance (owner_id, source_id, capture_id, item_id, item_generation,
                    reader, decision_revision, prior_decision_history_unknown)
                VALUES ('demo', ?, ?, ?, 1, 'PERSONAL', ?, true)
                """, source, capture, item, revision);
        jdbc.update("""
                INSERT INTO manual_transactions (owner_id, id, amount_minor, kind, occurred_on, description, revision)
                VALUES ('demo', ?, 107, 'EXPENSE', DATE '2026-12-01', 'synthetic', ?)
                """, manual, WIDE);
    }

    private String command(String action, long revision) {
        var body = JSON.createObjectNode().put("action", action).put("source", source.toString())
                .put("generation", "1").put("capture", capture.toString()).put("revision", Long.toString(revision));
        if ("LINK".equals(action)) body.put("manual", manual.toString()).put("manualRevision", Long.toString(WIDE));
        return body.toString();
    }

    private static String csrf(HttpClient client) throws Exception {
        return token(send(client, base, "api/csrf", null, null));
    }

    private static HttpResponse<String> put(HttpClient client, String key, String context, String csrf, String body)
            throws Exception {
        var request = HttpRequest.newBuilder(base.resolve(OPERATIONS + key)).timeout(Duration.ofSeconds(15))
                .header("Content-Type", "application/json").PUT(HttpRequest.BodyPublishers.ofString(body));
        if (context != null) request.header(CONTEXT, context);
        if (csrf != null) request.header("X-CSRF-TOKEN", csrf);
        var response = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        assertTrue(response.headers().firstValue("Cache-Control").orElse("").contains("no-store"));
        return response;
    }

    private static HttpResponse<String> receipt(HttpClient client, String key, String context) throws Exception {
        return send(client, base, OPERATIONS + key, null, null, CONTEXT, context);
    }

    private static JsonNode result(HttpResponse<String> response) throws Exception {
        assertEquals(200, response.statusCode());
        var body = JSON.readTree(response.body());
        assertEquals(5, body.size());
        return body;
    }

    private void applied(JsonNode result, String key, String action, long revision) {
        assertEquals(key, result.required("operation").textValue());
        assertEquals("APPLIED", result.required("outcome").textValue());
        assertEquals(action, result.required("action").textValue());
        assertEquals(capture.toString(), result.required("capture").textValue());
        assertEquals(Long.toString(revision), result.required("revision").textValue());
    }

    private List<String> events() {
        return jdbc.queryForList("SELECT action FROM synthetic_decision_events WHERE owner_id='demo' AND capture_id=? ORDER BY revision",
                String.class, capture);
    }

    private record Ledger(List<LedgerRepository.Entry> entries, List<LedgerRepository.Refund> refunds,
                          MonthlyTotals totals) {
        @Override public String toString() { return "Ledger[redacted]"; }
    }

    private Ledger ledger() {
        var repository = new LedgerRepository(jdbc);
        var month = YearMonth.of(2026, 12);
        var brl = Currency.getInstance("BRL");
        var rows = repository.findMonth("demo", month);
        var refunds = repository.findRefunds("demo", month);
        var transactions = rows.stream().map(row ->
                new Transaction(row.date(), row.amountMinor(), brl, row.kind(), row.status())).toList();
        var active = refunds.stream().filter(r -> !r.voided()).map(LedgerRepository.Refund::amountMinor).toList();
        return new Ledger(rows, refunds, MonthlyTotals.calculateWithRefunds(month, brl, transactions, active));
    }

    @Test
    void recoversHistoricalLinkWithoutRepeatingItAfterAllFourDecisions() throws Exception {
        seed(WIDE);
        var before = ledger();
        try (var client = browser()) {
            String view = login(client, base, "demo"), csrf = csrf(client);
            assertEquals(404, receipt(client, operation, view).statusCode());
            String link = command("LINK", WIDE);
            // Ignore the original answer as a client would after a lost response.
            put(client, operation, view, csrf, link);
            assertEquals(before, ledger());
            long revision = WIDE + 1;
            for (String action : List.of("UNLINK", "REJECT", "REOPEN")) {
                String key = randomUUID().toString();
                var current = result(put(client, key, view, csrf, command(action, revision)));
                applied(current, key, action, ++revision);
                assertEquals(current, result(receipt(client, key, view)));
                assertEquals(before, ledger());
            }
            var historical = result(receipt(client, operation, view));
            applied(historical, operation, "LINK", WIDE + 1);
            assertEquals(historical, result(put(client, operation, view, csrf, link)));
            assertEquals(409, put(client, operation, view, csrf, command("LINK", revision)).statusCode());
            assertEquals(List.of("LINK", "UNLINK", "REJECT", "REOPEN"), events());
            assertEquals(before, ledger());
            assertEquals(WIDE, jdbc.queryForObject("SELECT revision FROM manual_transactions WHERE id=?", Long.class, manual));
        }
    }

    @Test
    void declinesStaleChoicesWithoutReapplyingOrDisclosingAnOwnersReferences() throws Exception {
        seed(0);
        try (var client = browser(); var other = browser()) {
            String view = login(client, base, "demo"), csrf = csrf(client);
            String second = login(other, base, "secondary"), secondaryCsrf = csrf(other);
            String link = command("LINK", 0);
            var declined = result(put(other, operation, second, secondaryCsrf, link));
            assertEquals("DECLINED", declined.required("outcome").textValue());
            for (String key : List.of("action", "capture", "revision")) assertTrue(declined.required(key).isNull());
            assertEquals(declined, result(receipt(other, operation, second)));
            assertEquals(404, receipt(client, operation, view).statusCode());
            for (String body : List.of(link.replace(Long.toString(WIDE), "0"), command("REJECT", 1),
                    link.replace("\"generation\":\"1\"", "\"generation\":\"2\""))) {
                String key = randomUUID().toString();
                var refusal = result(put(client, key, view, csrf, body));
                assertEquals("DECLINED", refusal.required("outcome").textValue());
                assertEquals(refusal, result(receipt(client, key, view)));
                assertEquals(refusal, result(put(client, key, view, csrf, link)));
            }
            assertTrue(events().isEmpty());
            applied(result(put(client, operation, view, csrf, link)), operation, "LINK", 1);
            assertEquals(declined, result(receipt(other, operation, second)));
            assertEquals(List.of("LINK"), events());
        }
    }

    @Test
    void checksSessionContextAndCsrfBeforeAcceptingTheDecision() throws Exception {
        seed(0);
        try (var client = browser()) {
            String reject = command("REJECT", 0);
            assertEquals(401, receipt(client, operation, randomUUID().toString()).statusCode());
            String old = login(client, base, "demo");
            assertEquals(403, put(client, operation, old, null, reject).statusCode());
            assertEquals(412, put(client, operation, null, csrf(client), reject).statusCode());
            String next = login(client, base, "secondary");
            assertEquals(412, put(client, operation, old, csrf(client), reject).statusCode());
            assertEquals(412, receipt(client, operation, old).statusCode());
            assertEquals(404, receipt(client, operation, next).statusCode());
            String current = login(client, base, "demo");
            assertEquals(404, receipt(client, operation, current).statusCode());
            assertTrue(events().isEmpty());
            applied(result(put(client, operation, current, csrf(client), reject)), operation, "REJECT", 1);
        }
    }

    @Test
    void malformedInputsNeverConsumeTheKey() throws Exception {
        seed(0);
        try (var client = browser()) {
            String view = login(client, base, "demo"), csrf = csrf(client);
            String link = command("LINK", 0), reject = command("REJECT", 0);
            var repeatedType = HttpRequest.newBuilder(base.resolve(OPERATIONS + operation)).timeout(Duration.ofSeconds(15))
                    .header(CONTEXT, view).header("X-CSRF-TOKEN", csrf)
                    .header("Content-Type", "application/json").header("Content-Type", "application/json")
                    .PUT(HttpRequest.BodyPublishers.ofString(reject)).build();
            assertEquals(400, client.send(repeatedType, HttpResponse.BodyHandlers.discarding()).statusCode());
            for (String prefix : List.of("\"owner\":\"demo\"", "\"item\":\"id\"", "\"action\":\"REJECT\"",
                    "\"manual\":null", "\"manualRevision\":\"0\"", "\"unknown\":false")) {
                assertEquals(400, put(client, operation, view, csrf, "{" + prefix + "," + reject.substring(1)).statusCode());
            }
            for (String invalid : List.of("{}", "[]", "null", reject + "{}", reject + " ".repeat(2048),
                    link.replace("LINK", "UNLINK"), link.replace("manualRevision", "number"), reject.replace("REJECT", "LINK"),
                    reject.replace("REJECT", "reject"), reject.replace(source.toString(), "1-1-1-1-1"),
                    reject.replace(capture.toString(), "x"), reject.replace("\"1\"", "\"0\""),
                    reject.replace("\"0\"", "\"9223372036854775807\""), link.replace(Long.toString(WIDE), "9223372036854775808"))) {
                assertEquals(400, put(client, operation, view, csrf, invalid).statusCode());
            }
            for (String number : List.of("0", "0.0", "null", "true", "\"+0\"", "\"01\"", "\" 1\"", "\"-1\"", "\"1e1\"")) {
                assertEquals(400, put(client, operation, view, csrf, reject.replace("\"0\"", number)).statusCode());
            }
            for (String id : List.of("1-1-1-1-1", "xyz", operation + "?owner=demo")) {
                assertEquals(400, put(client, id, view, csrf, link).statusCode());
                assertEquals(400, receipt(client, id, view).statusCode());
            }
            assertEquals(404, receipt(client, operation, view).statusCode());
            assertTrue(events().isEmpty());
        }
    }

    @Test
    void changingSessionDuringTheWriteRollsBackTheDecisionAndTheReceipt() throws Exception {
        seed(0);
        try (var client = browser(); var pool = Executors.newSingleThreadExecutor();
             var db = server.getBean(DataSource.class).getConnection(); var lock = db.createStatement()) {
            String view = login(client, base, "demo"), csrf = csrf(client), reject = command("REJECT", 0);
            db.setAutoCommit(false);
            try {
                lock.execute("LOCK TABLE synthetic_decision_receipts IN ACCESS EXCLUSIVE MODE");
                var waiting = pool.submit(() -> put(client, operation, view, csrf, reject));
                try (var rs = lock.executeQuery("SELECT pg_backend_pid()")) {
                    assertTrue(rs.next());
                    awaitBlocker(jdbc, rs.getInt(1));
                }
                String next = login(client, base, "secondary");
                db.rollback();
                var stale = waiting.get(15, TimeUnit.SECONDS);
                assertEquals(412, stale.statusCode());
                assertFalse(stale.body().contains(capture.toString()));
                assertEquals(404, receipt(client, operation, next).statusCode());
                String renewed = login(client, base, "demo");
                assertEquals(404, receipt(client, operation, renewed).statusCode());
                assertTrue(events().isEmpty());
                applied(result(put(client, operation, renewed, csrf(client), reject)), operation, "REJECT", 1);
            } finally {
                db.rollback();
            }
        }
    }

    @Test
    void changingSessionDuringAReceiptReadCannotRevealTheOriginalResult() throws Exception {
        seed(0);
        try (var client = browser(); var pool = Executors.newSingleThreadExecutor();
             var db = server.getBean(DataSource.class).getConnection(); var lock = db.createStatement()) {
            String view = login(client, base, "demo");
            var original = result(put(client, operation, view, csrf(client), command("REJECT", 0)));
            db.setAutoCommit(false);
            try {
                lock.execute("LOCK TABLE synthetic_decision_receipts IN ACCESS EXCLUSIVE MODE");
                var waiting = pool.submit(() -> receipt(client, operation, view));
                try (var rs = lock.executeQuery("SELECT pg_backend_pid()")) {
                    assertTrue(rs.next());
                    awaitBlocker(jdbc, rs.getInt(1));
                }
                String next = login(client, base, "secondary");
                db.rollback();
                var stale = waiting.get(15, TimeUnit.SECONDS);
                assertEquals(412, stale.statusCode());
                assertFalse(stale.body().contains(capture.toString()));
                assertEquals(404, receipt(client, operation, next).statusCode());
                assertEquals(original, result(receipt(client, operation, login(client, base, "demo"))));
                assertEquals(List.of("REJECT"), events());
            } finally {
                db.rollback();
            }
        }
    }

    @Test
    void concurrentHttpRetriesOnlyApplyOnce() throws Exception {
        seed(0);
        try (var client = browser(); var pool = Executors.newFixedThreadPool(2);
             var db = server.getBean(DataSource.class).getConnection(); var lock = db.createStatement()) {
            String view = login(client, base, "demo"), csrf = csrf(client), reject = command("REJECT", 0);
            db.setAutoCommit(false);
            try {
                lock.execute("LOCK TABLE synthetic_decision_receipts IN ACCESS EXCLUSIVE MODE");
                var first = pool.submit(() -> put(client, operation, view, csrf, reject));
                int blocker;
                try (var rs = lock.executeQuery("SELECT pg_backend_pid()")) {
                    assertTrue(rs.next());
                    blocker = rs.getInt(1);
                    awaitBlocker(jdbc, blocker);
                }
                var second = pool.submit(() -> put(client, operation, view, csrf, reject));
                var limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (!Boolean.TRUE.equals(jdbc.queryForObject("""
                        SELECT EXISTS (SELECT 1 FROM pg_locks retry JOIN pg_locks original
                           ON original.pid = ANY(pg_blocking_pids(retry.pid))
                        WHERE NOT retry.granted AND retry.locktype = 'advisory' AND NOT original.granted
                          AND ? = ANY(pg_blocking_pids(original.pid)))
                        """, Boolean.class, blocker))) {
                    if (System.nanoTime() >= limit) fail("Second HTTP request never waited on the operation key");
                    Thread.sleep(25);
                }
                db.rollback();
                var original = result(first.get(15, TimeUnit.SECONDS));
                applied(original, operation, "REJECT", 1);
                assertEquals(original, result(second.get(15, TimeUnit.SECONDS)));
                assertEquals(List.of("REJECT"), events());
            } finally {
                db.rollback();
            }
        }
    }
}
