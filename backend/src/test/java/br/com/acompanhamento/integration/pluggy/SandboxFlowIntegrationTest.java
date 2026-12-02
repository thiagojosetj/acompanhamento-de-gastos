package br.com.acompanhamento.integration.pluggy;

import static org.junit.jupiter.api.Assertions.*;
import br.com.acompanhamento.ledger.ConflictReviewRepository;
import br.com.acompanhamento.ledger.CredentialVaultRepository;
import br.com.acompanhamento.ledger.IdempotentCaptureRepository;
import br.com.acompanhamento.ledger.LocalConsentRepository;
import br.com.acompanhamento.ledger.SyntheticBatchService;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(properties = {"APP_USERNAME=test-owner", "APP_PASSWORD=test-only-password"})
@org.springframework.test.context.ActiveProfiles("synthetic-integration")
class SandboxFlowIntegrationTest {
    private static final String SCHEMA = "flow_" + UUID.randomUUID().toString().replace("-", "");
    private static final UUID ITEM = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID ACCOUNT = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID TRANSACTION = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private final SecretKeySpec key = new SecretKeySpec(new byte[32], "AES");
    private final CountDownLatch itemRequested = new CountDownLatch(1);
    private final CountDownLatch releaseItem = new CountDownLatch(1);
    private final AtomicBoolean pauseItem = new AtomicBoolean();
    private final AtomicBoolean changed = new AtomicBoolean();
    private final AtomicBoolean failTransactions = new AtomicBoolean();
    @Autowired JdbcTemplate jdbc;
    @Autowired LocalConsentRepository consent;
    @Autowired CredentialVaultRepository vault;
    @Autowired SyntheticBatchService batches;
    @Autowired ConflictReviewRepository reviews;
    private HttpServer server;
    private String owner;
    private UUID source;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> required("TEST_DB_URL") + "?currentSchema=" + SCHEMA);
        registry.add("spring.flyway.schemas", () -> SCHEMA);
        registry.add("spring.flyway.default-schema", () -> SCHEMA);
        registry.add("spring.datasource.username", () -> required("TEST_DB_USERNAME"));
        registry.add("spring.datasource.password", () -> required("TEST_DB_PASSWORD"));
    }

    private static String required(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) throw new IllegalStateException("Missing test database setting");
        return value;
    }

    @BeforeEach
    void setUp() throws IOException {
        owner = "synthetic-" + UUID.randomUUID();
        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
                org.springframework.security.authentication.UsernamePasswordAuthenticationToken.authenticated(owner, null, java.util.List.of()));
        source = UUID.randomUUID();
        jdbc.update("INSERT INTO reconciliation_sources (id, owner_id) VALUES (?, ?)", source, owner);
        assertTrue(consent.activate(owner, source, 0, Instant.now().plusSeconds(3600)));
        assertTrue(vault.create(owner, source, 1, 1, key, "synthetic-secret".getBytes(StandardCharsets.UTF_8)));
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::handle);
        server.start();
    }

    @AfterEach
    void tearDown() { releaseItem.countDown(); if (server != null) server.stop(0); org.springframework.security.core.context.SecurityContextHolder.clearContext(); }

    @Test
    void syntheticLoopbackReadCanBeReplayedAndConflictsRemainReviewable() {
        var first = fetch();
        var stored = batches.ingest(owner, source, 1, convert(first));
        assertEquals(SyntheticBatchService.Status.STORED_UNVERIFIED, stored.status());
        assertEquals(1, stored.created());
        assertEquals(1, batches.ingest(owner, source, 1, convert(fetch())).repeated());
        changed.set(true);
        assertEquals(SyntheticBatchService.Status.REVIEW_REQUIRED, batches.ingest(owner, source, 1, convert(fetch())).status());
        assertEquals(1, reviews.findOpen(owner).size());
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM reconciliation_captures WHERE owner_id = ? AND source_id = ?", Integer.class, owner, source));
        assertEquals("UNKNOWN", jdbc.queryForObject("SELECT capture_state FROM reconciliation_captures WHERE owner_id = ? AND source_id = ?", String.class, owner, source));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM manual_transactions WHERE owner_id = ?", Integer.class, owner));
    }

    @Test
    void providerFailureAfterAccountResponseDoesNotWritePartialData() {
        failTransactions.set(true);
        assertThrows(PluggySandboxClient.PluggyException.class, this::fetch);
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM reconciliation_captures WHERE owner_id = ? AND source_id = ?", Integer.class, owner, source));
    }

    @Test
    void revocationDuringLoopbackReadPreventsLaterBatchWrite() throws Exception {
        pauseItem.set(true);
        try (var pool = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            try {
                var pending = pool.submit(this::fetch);
                assertTrue(itemRequested.await(5, TimeUnit.SECONDS));
                assertTrue(consent.revoke(owner, source));
                releaseItem.countDown();
                var snapshot = pending.get(10, TimeUnit.SECONDS);
                assertThrows(SyntheticBatchService.BatchException.class, () -> batches.ingest(owner, source, 1, convert(snapshot)));
                assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM reconciliation_captures WHERE owner_id = ? AND source_id = ?", Integer.class, owner, source));
            } finally {
                releaseItem.countDown();
            }
        }
    }

    private PluggySandboxClient.Snapshot fetch() {
        byte[] secret = vault.load(owner, source, 1, 1, key).orElseThrow();
        try {
            var client = PluggySandboxClient.forLoopbackTest(URI.create("http://localhost:" + server.getAddress().getPort()));
            return client.fetch(ITEM, "synthetic-id", new String(secret, StandardCharsets.UTF_8));
        } finally {
            java.util.Arrays.fill(secret, (byte) 0);
        }
    }

    private static List<IdempotentCaptureRepository.Data> convert(PluggySandboxClient.Snapshot snapshot) {
        return snapshot.accounts().stream().flatMap(account -> account.transactions().stream().map(movement ->
                new IdempotentCaptureRepository.Data(account.id().toString(), movement.id().toString(),
                        movement.amountMinor().orElse(null), movement.currency().orElse(null), null,
                        IdempotentCaptureRepository.State.UNKNOWN))).toList();
    }

    private void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        String body;
        if (path.equals("/auth")) {
            var payload = new com.fasterxml.jackson.databind.ObjectMapper().readTree(exchange.getRequestBody());
            if (!"POST".equals(exchange.getRequestMethod()) || payload == null
                    || !"synthetic-id".equals(payload.path("clientId").asText())
                    || !"synthetic-secret".equals(payload.path("clientSecret").asText())) {
                exchange.sendResponseHeaders(401, -1);
                exchange.close();
                return;
            }
            body = "{\"apiKey\":\"synthetic-token\"}";
        } else if (path.equals("/items/" + ITEM)) {
            if (pauseItem.get()) {
                itemRequested.countDown();
                try {
                    if (!releaseItem.await(10, TimeUnit.SECONDS)) { exchange.sendResponseHeaders(503, -1); exchange.close(); return; }
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                    exchange.close();
                    return;
                }
            }
            body = "{\"id\":\"" + ITEM + "\",\"connector\":{\"isSandbox\":true},\"status\":\"UPDATED\",\"executionStatus\":\"SUCCESS\",\"lastUpdatedAt\":\"2026-12-01T12:00:00Z\"}";
        } else if (path.equals("/accounts")) {
            body = "{\"page\":1,\"totalPages\":1,\"total\":1,\"results\":[{\"id\":\"" + ACCOUNT + "\",\"itemId\":\"" + ITEM + "\"}]}";
        } else if (path.equals("/v2/transactions")) {
            if (failTransactions.get()) { exchange.sendResponseHeaders(503, -1); exchange.close(); return; }
            String amount = changed.get() ? "-12.35" : "-12.34";
            body = "{\"results\":[{\"id\":\"" + TRANSACTION + "\",\"accountId\":\"" + ACCOUNT + "\",\"amount\":" + amount + ",\"currencyCode\":\"BRL\",\"status\":\"POSTED\"}],\"next\":null}";
        } else {
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
            return;
        }
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(200, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}
