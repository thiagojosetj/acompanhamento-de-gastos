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
    private final AtomicBoolean nonSandbox = new AtomicBoolean();
    private final java.util.concurrent.atomic.AtomicInteger requests = new java.util.concurrent.atomic.AtomicInteger();
    @Autowired JdbcTemplate jdbc;
    @Autowired LocalConsentRepository consent;
    @Autowired CredentialVaultRepository vault;
    @Autowired SyntheticBatchService batches;
    @Autowired SyntheticLoopbackFlow flow;
    @Autowired SyntheticPersonalFlow personalFlow;
    @Autowired SyntheticPersonalEvidence personalEvidence;
    @Autowired SyntheticBoundBatch boundBatch;
    @Autowired IdempotentCaptureRepository captures;
    @Autowired ConflictReviewRepository reviews;
    @Autowired SyntheticReconciliation decisions;
    @Autowired br.com.acompanhamento.ledger.LedgerRepository ledger;
    @Autowired br.com.acompanhamento.ledger.ReconciliationRepository reconciliation;
    @Autowired org.springframework.transaction.PlatformTransactionManager transactionManager;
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
        source = createBoundSource(ITEM);
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::handle);
        server.start();
    }

    @AfterEach
    void tearDown() { releaseItem.countDown(); if (server != null) server.stop(0); org.springframework.security.core.context.SecurityContextHolder.clearContext(); }

    @Test
    void personalReadRejectsMissingExternalEvidenceBeforeHttp() {
        assertThrows(SyntheticLoopbackFlow.FlowException.class, this::runPersonalFlow);
        assertEquals(0, requests.get());
        assertTrue(capturedAmounts(source).isEmpty());
    }

    @Test
    void personalReadStoresOnlyWithAllSyntheticEvidence() {
        activatePersonalEvidence();
        var result = runPersonalFlow();
        assertEquals(SyntheticBatchService.Status.REVIEW_REQUIRED, result.status());
        assertEquals(List.of(-1234L), capturedAmounts(source));
    }

    @Test
    void personalCaptureNeedsExplicitAuthenticatedDecisionAndCanBeUnlinked() {
        activatePersonalEvidence();
        runPersonalFlow();
        UUID capture = jdbc.queryForObject("SELECT id FROM reconciliation_captures WHERE owner_id = ? AND source_id = ?", UUID.class, owner, source);
        UUID manual = UUID.randomUUID();
        ledger.insert(manual, UUID.randomUUID(), owner, java.time.LocalDate.of(2026, 12, 1), "synthetic", 1234,
                br.com.acompanhamento.domain.Transaction.Kind.EXPENSE);
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM reconciliation_links WHERE owner_id = ?", Integer.class, owner));
        assertFalse(decisions.link(owner, source, ORIGINAL, capture, null, 0));
        assertFalse(decisions.link(owner, null, ORIGINAL, capture, selected(manual), 0));
        assertTrue(decisions.link(owner, source, ORIGINAL, capture, selected(manual), 0));
        assertFalse(decisions.link(owner, source, ORIGINAL, capture, selected(manual), 0));
        assertTrue(decisions.unlink(owner, source, ORIGINAL, capture, 1));
        assertFalse(decisions.unlink(owner, source, ORIGINAL, capture, 1));
        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
                org.springframework.security.authentication.UsernamePasswordAuthenticationToken.authenticated("other-owner", null, List.of()));
        assertThrows(SyntheticLoopbackFlow.FlowException.class, () -> decisions.link(owner, source, ORIGINAL, capture, selected(manual), 0));
    }

    @Test
    void noOpDecisionsWithCurrentRevisionDoNotInventHistory() {
        activatePersonalEvidence();
        UUID capture = runPersonalFlow().createdIds().getFirst();
        UUID missing = UUID.randomUUID();
        assertTrue(decisions.rejectionState(owner, source, ORIGINAL, missing).isEmpty());
        assertFalse(decisions.reject(owner, source, ORIGINAL, missing, 0));
        assertFalse(decisions.reopen(owner, source, ORIGINAL, missing, 0));
        assertFalse(decisions.unlink(owner, source, ORIGINAL, null, 0));
        assertFalse(decisions.reopen(owner, source, ORIGINAL, capture, 0));
        assertTrue(decisions.reject(owner, source, ORIGINAL, capture, 0));
        assertFalse(decisions.reject(owner, source, ORIGINAL, capture, 1));
        assertTrue(decisions.reopen(owner, source, ORIGINAL, capture, 1));
        assertFalse(decisions.reopen(owner, source, ORIGINAL, capture, 2));
        assertEquals(new SyntheticReconciliation.RejectionState(2, false, false),
                decisions.rejectionState(owner, source, ORIGINAL, capture).orElseThrow());
        assertEquals(List.of("REJECT", "REOPEN"), jdbc.queryForList(
                "SELECT action FROM synthetic_decision_events WHERE owner_id = ? ORDER BY revision", String.class, owner));
    }

    @Test
    void missingManualDoesNotWaitForLockedSource() throws Exception {
        activatePersonalEvidence();
        UUID capture = runPersonalFlow().createdIds().getFirst();
        try (var pool = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            var tx = new org.springframework.transaction.support.TransactionTemplate(transactionManager);
            tx.executeWithoutResult(status -> {
                jdbc.queryForObject("SELECT id FROM reconciliation_sources WHERE owner_id = ? AND id = ? FOR UPDATE",
                        UUID.class, owner, source);
                var pending = pool.submit(() -> {
                    authenticate();
                    try {
                        return tx.execute(ignored -> {
                            jdbc.execute("SET LOCAL lock_timeout = '750ms'");
                            return decisions.link(owner, source, ORIGINAL, capture, selected(UUID.randomUUID()), 0);
                        });
                    } finally { org.springframework.security.core.context.SecurityContextHolder.clearContext(); }
                });
                assertFalse(assertDoesNotThrow(() -> pending.get(5, TimeUnit.SECONDS)));
            });
        }
    }

    @Test
    void waitingUnlinkDoesNotActOnASubstitutedManualEvenWithMatchingRevision() throws Exception {
        verifyWaitingUnlink(false, false);
    }

    @Test
    void directUnlinkCannotSubstituteAnotherManualAfterWaiting() throws Exception {
        verifyWaitingUnlink(true, false);
    }

    @Test
    void directUnlinkCannotRemoveAReplacementLinkEvenForTheSameManual() throws Exception {
        verifyWaitingUnlink(true, true);
    }

    @Test
    void waitingDecisionCannotSubstituteAReplacementLinkWithTheSameManual() throws Exception {
        verifyWaitingUnlink(false, true);
    }

    private void verifyWaitingUnlink(boolean direct, boolean reuseManual) throws Exception {
        activatePersonalEvidence();
        UUID capture = runPersonalFlow().createdIds().getFirst();
        UUID first = UUID.randomUUID(), second = UUID.randomUUID();
        UUID next = reuseManual ? first : second;
        for (UUID manual : List.of(first, second)) {
            ledger.insert(manual, UUID.randomUUID(), owner, java.time.LocalDate.of(2026, 12, 1), "synthetic", 1234,
                    br.com.acompanhamento.domain.Transaction.Kind.EXPENSE);
        }
        assertTrue(decisions.link(owner, source, ORIGINAL, capture, selected(first), 0));
        try (var pool = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            var pending = new org.springframework.transaction.support.TransactionTemplate(transactionManager).execute(status -> {
                jdbc.queryForObject("SELECT id FROM manual_transactions WHERE owner_id = ? AND id = ? FOR UPDATE", UUID.class, owner, first);
                var unlink = pool.submit(() -> {
                    authenticate();
                    try { return direct ? reconciliation.unlink(owner, capture) : decisions.unlink(owner, source, ORIGINAL, capture, 3); }
                    finally { org.springframework.security.core.context.SecurityContextHolder.clearContext(); }
                });
                awaitCompetingLock(unlink);
                assertTrue(decisions.unlink(owner, source, ORIGINAL, capture, 1));
                assertTrue(decisions.link(owner, source, ORIGINAL, capture, selected(next), 2));
                return unlink;
            });
            assertFalse(pending.get(10, TimeUnit.SECONDS));
        }
        assertEquals("ActiveLink[redacted]", reconciliation.activeLink(owner, capture).orElseThrow().toString());
        assertEquals(next, jdbc.queryForObject("SELECT manual_transaction_id FROM reconciliation_links "
                + "WHERE owner_id = ? AND capture_id = ? AND unlinked_at IS NULL", UUID.class, owner, capture));
        assertEquals(3, decisions.rejectionState(owner, source, ORIGINAL, capture).orElseThrow().revision());
    }

    private void awaitCompetingLock(java.util.concurrent.Future<?> pending) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        while (!pending.isDone() && System.nanoTime() < deadline) {
            if (Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM pg_locks "
                    + "WHERE NOT granted AND pg_backend_pid() = ANY(pg_blocking_pids(pid)))", Boolean.class))) return;
            try { Thread.sleep(15); }
            catch (InterruptedException ex) { Thread.currentThread().interrupt(); throw new AssertionError(ex); }
        }
        fail("Expected the competing transaction to wait for our lock");
    }

    @Test
    void reopeningRequiresCurrentRevisionAndPreservesDecisionHistory() {
        activatePersonalEvidence();
        runPersonalFlow();
        UUID capture = jdbc.queryForObject("SELECT id FROM reconciliation_captures WHERE owner_id = ? AND source_id = ?", UUID.class, owner, source);
        assertTrue(decisions.reject(owner, source, ORIGINAL, capture, 0));
        assertFalse(decisions.reopen(owner, source, ORIGINAL, capture, 0));
        assertTrue(decisions.reopen(owner, source, ORIGINAL, capture, 1));
        assertTrue(decisions.reject(owner, source, ORIGINAL, capture, 2));
        assertFalse(decisions.reopen(owner, source, ORIGINAL, capture, 1));
        assertEquals(List.of("REJECT", "REOPEN", "REJECT"), jdbc.queryForList(
                "SELECT action FROM synthetic_decision_events WHERE owner_id = ? AND capture_id = ? ORDER BY revision", String.class, owner, capture));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM synthetic_capture_rejections WHERE owner_id = ? AND capture_id = ?", Integer.class, owner, capture));
    }

    @Test
    void oldRejectionCannotOverrideLaterLinkAndUnlink() {
        activatePersonalEvidence();
        runPersonalFlow();
        UUID capture = jdbc.queryForObject("SELECT id FROM reconciliation_captures WHERE owner_id = ? AND source_id = ?", UUID.class, owner, source);
        UUID manual = UUID.randomUUID();
        ledger.insert(manual, UUID.randomUUID(), owner, java.time.LocalDate.of(2026, 12, 1), "synthetic", 1234,
                br.com.acompanhamento.domain.Transaction.Kind.EXPENSE);
        assertTrue(decisions.link(owner, source, ORIGINAL, capture, selected(manual), 0));
        assertTrue(decisions.unlink(owner, source, ORIGINAL, capture, 1));
        assertFalse(decisions.reject(owner, source, ORIGINAL, capture, 0));
        assertEquals(2, decisions.rejectionState(owner, source, ORIGINAL, capture).orElseThrow().revision());
        assertTrue(decisions.reject(owner, source, ORIGINAL, capture, 2));
        assertTrue(decisions.reopen(owner, source, ORIGINAL, capture, 3));
        assertFalse(decisions.link(owner, source, ORIGINAL, capture, selected(manual), 0));
        assertTrue(decisions.link(owner, source, ORIGINAL, capture, selected(manual), 4));
        assertFalse(decisions.unlink(owner, source, ORIGINAL, capture, 1));
        assertEquals(List.of("LINK", "UNLINK", "REJECT", "REOPEN", "LINK"), jdbc.queryForList(
                "SELECT action FROM synthetic_decision_events WHERE owner_id = ? AND capture_id = ? ORDER BY revision", String.class, owner, capture));
    }

    @Test
    void deletingLinkedManualEntryInvalidatesOldDecisionRevision() {
        activatePersonalEvidence();
        runPersonalFlow();
        UUID capture = jdbc.queryForObject("SELECT id FROM reconciliation_captures WHERE owner_id = ? AND source_id = ?", UUID.class, owner, source);
        UUID manual = UUID.randomUUID();
        ledger.insert(manual, UUID.randomUUID(), owner, java.time.LocalDate.of(2026, 12, 1), "synthetic", 1234,
                br.com.acompanhamento.domain.Transaction.Kind.EXPENSE);
        assertTrue(decisions.link(owner, source, ORIGINAL, capture, selected(manual), 0));
        assertTrue(ledger.delete(manual, owner));
        assertFalse(decisions.reject(owner, source, ORIGINAL, capture, 1));
        assertEquals(2, decisions.rejectionState(owner, source, ORIGINAL, capture).orElseThrow().revision());
        assertEquals(List.of("LINK", "UNLINK_DELETED"), jdbc.queryForList(
                "SELECT action FROM synthetic_decision_events WHERE owner_id = ? AND capture_id = ? ORDER BY revision", String.class, owner, capture));
    }

    @Test
    void revisionExhaustionDoesNotPreventManualDeletionAndMarksHistoryIncomplete() {
        activatePersonalEvidence();
        runPersonalFlow();
        UUID capture = jdbc.queryForObject("SELECT id FROM reconciliation_captures WHERE owner_id = ? AND source_id = ?", UUID.class, owner, source);
        UUID manual = UUID.randomUUID();
        ledger.insert(manual, UUID.randomUUID(), owner, java.time.LocalDate.of(2026, 12, 1), "synthetic", 1234,
                br.com.acompanhamento.domain.Transaction.Kind.EXPENSE);
        assertTrue(decisions.link(owner, source, ORIGINAL, capture, selected(manual), 0));
        jdbc.update("UPDATE synthetic_capture_provenance SET decision_revision = ? WHERE owner_id = ? AND capture_id = ?", Long.MAX_VALUE, owner, capture);
        assertTrue(ledger.delete(manual, owner));
        var state = decisions.rejectionState(owner, source, ORIGINAL, capture).orElseThrow();
        assertEquals(Long.MAX_VALUE, state.revision());
        assertTrue(state.priorHistoryUnknown());
        assertEquals("RejectionState[redacted]", state.toString());
        assertFalse(decisions.reject(owner, source, ORIGINAL, capture, Long.MAX_VALUE));
    }

    @Test
    void deletionWaitsForSourceWithoutDeadlockingCompetingLink() throws Exception {
        activatePersonalEvidence();
        runPersonalFlow();
        UUID capture = jdbc.queryForObject("SELECT id FROM reconciliation_captures WHERE owner_id = ? AND source_id = ?", UUID.class, owner, source);
        UUID first = UUID.randomUUID(), second = UUID.randomUUID();
        ledger.insert(first, UUID.randomUUID(), owner, java.time.LocalDate.of(2026, 12, 1), "synthetic-a", 100, br.com.acompanhamento.domain.Transaction.Kind.EXPENSE);
        ledger.insert(second, UUID.randomUUID(), owner, java.time.LocalDate.of(2026, 12, 1), "synthetic-b", 100, br.com.acompanhamento.domain.Transaction.Kind.EXPENSE);
        assertTrue(decisions.link(owner, source, ORIGINAL, capture, selected(first), 0));
        try (var pool = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            var pending = new java.util.concurrent.atomic.AtomicReference<java.util.concurrent.Future<Boolean>>();
            var started = new CountDownLatch(1);
            new org.springframework.transaction.support.TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                jdbc.query("SELECT id FROM reconciliation_sources WHERE owner_id = ? AND id = ? FOR UPDATE",
                        (rs, row) -> rs.getObject(1, UUID.class), owner, source);
                pending.set(pool.submit(() -> { started.countDown(); return ledger.delete(first, owner); }));
                try { assertTrue(started.await(5, TimeUnit.SECONDS)); }
                catch (InterruptedException ex) { Thread.currentThread().interrupt(); throw new AssertionError(ex); }
                assertThrows(java.util.concurrent.TimeoutException.class, () -> pending.get().get(500, TimeUnit.MILLISECONDS));
                assertFalse(decisions.link(owner, source, ORIGINAL, capture, selected(second), 1));
            });
            assertTrue(pending.get().get(10, TimeUnit.SECONDS));
        }
        assertFalse(decisions.link(owner, source, ORIGINAL, capture, selected(second), 1));
        assertEquals(2, decisions.rejectionState(owner, source, ORIGINAL, capture).orElseThrow().revision());
    }

    @Test
    void directRepositoryLinkRechecksRejectionAfterWaitingForSource() throws Exception {
        activatePersonalEvidence();
        UUID capture = runPersonalFlow().createdIds().getFirst();
        UUID manual = UUID.randomUUID();
        ledger.insert(manual, UUID.randomUUID(), owner, java.time.LocalDate.of(2026, 12, 1), "synthetic", 1234,
                br.com.acompanhamento.domain.Transaction.Kind.EXPENSE);
        try (var pool = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            var pending = new org.springframework.transaction.support.TransactionTemplate(transactionManager).execute(status -> {
                jdbc.queryForObject("SELECT id FROM reconciliation_sources WHERE owner_id = ? AND id = ? FOR UPDATE",
                        UUID.class, owner, source);
                var link = pool.submit(() -> reconciliation.link(owner, UUID.randomUUID(), capture, manual));
                awaitCompetingLock(link);
                assertTrue(decisions.reject(owner, source, ORIGINAL, capture, 0));
                return link;
            });
            assertFalse(pending.get(10, TimeUnit.SECONDS));
        }
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM reconciliation_links WHERE owner_id = ?", Integer.class, owner));
        assertEquals(1, decisions.rejectionState(owner, source, ORIGINAL, capture).orElseThrow().revision());
    }

    @Test
    void directRepositoryUnlinkLocksSourceBeforeChangingSyntheticLink() throws Exception {
        activatePersonalEvidence();
        runPersonalFlow();
        UUID capture = jdbc.queryForObject("SELECT id FROM reconciliation_captures WHERE owner_id = ? AND source_id = ?", UUID.class, owner, source);
        UUID first = UUID.randomUUID(), second = UUID.randomUUID();
        ledger.insert(first, UUID.randomUUID(), owner, java.time.LocalDate.of(2026, 12, 1), "synthetic-a", 100, br.com.acompanhamento.domain.Transaction.Kind.EXPENSE);
        ledger.insert(second, UUID.randomUUID(), owner, java.time.LocalDate.of(2026, 12, 1), "synthetic-b", 100, br.com.acompanhamento.domain.Transaction.Kind.EXPENSE);
        assertTrue(decisions.link(owner, source, ORIGINAL, capture, selected(first), 0));
        try (var pool = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            var pending = new java.util.concurrent.atomic.AtomicReference<java.util.concurrent.Future<Boolean>>();
            new org.springframework.transaction.support.TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                jdbc.query("SELECT id FROM reconciliation_sources WHERE owner_id = ? AND id = ? FOR UPDATE",
                        (rs, row) -> rs.getObject(1, UUID.class), owner, source);
                pending.set(pool.submit(() -> reconciliation.unlink(owner, capture)));
                awaitCompetingLock(pending.get());
                assertEquals(first, jdbc.queryForObject("SELECT manual_transaction_id FROM reconciliation_links "
                        + "WHERE owner_id = ? AND capture_id = ? AND unlinked_at IS NULL FOR UPDATE NOWAIT",
                        UUID.class, owner, capture));
                assertFalse(decisions.link(owner, source, ORIGINAL, capture, selected(second), 1));
            });
            assertTrue(pending.get().get(10, TimeUnit.SECONDS));
        }
        assertEquals(2, decisions.rejectionState(owner, source, ORIGINAL, capture).orElseThrow().revision());
    }

    @Test
    void concurrentDeletionsLockMultipleSyntheticSourcesInSameOrder() throws Exception {
        UUID item2 = UUID.randomUUID(), source2 = createBoundSource(item2);
        UUID first = UUID.randomUUID(), second = UUID.randomUUID();
        ledger.insert(first, UUID.randomUUID(), owner, java.time.LocalDate.of(2026, 12, 1), "synthetic-a", 100, br.com.acompanhamento.domain.Transaction.Kind.EXPENSE);
        ledger.insert(second, UUID.randomUUID(), owner, java.time.LocalDate.of(2026, 12, 1), "synthetic-b", 100, br.com.acompanhamento.domain.Transaction.Kind.EXPENSE);
        for (var sourceAndItem : List.of(new UUID[]{source, ITEM}, new UUID[]{source2, item2})) {
            for (UUID manual : List.of(first, second)) {
                UUID capture = UUID.randomUUID();
                jdbc.update("INSERT INTO reconciliation_captures (id, owner_id, source_id) VALUES (?, ?, ?)", capture, owner, sourceAndItem[0]);
                jdbc.update("INSERT INTO synthetic_capture_provenance (owner_id, capture_id, item_id, source_id, item_generation, reader) "
                        + "VALUES (?, ?, ?, ?, 1, 'PERSONAL')", owner, capture, sourceAndItem[1], sourceAndItem[0]);
                assertTrue(decisions.link(owner, sourceAndItem[0], new SyntheticBindings.Binding(sourceAndItem[1], 1), capture, selected(manual), 0));
            }
        }
        var start = new CountDownLatch(1);
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var a = pool.submit(() -> { start.await(); return ledger.delete(first, owner); });
            var b = pool.submit(() -> { start.await(); return ledger.delete(second, owner); });
            start.countDown();
            assertTrue(a.get(15, TimeUnit.SECONDS));
            assertTrue(b.get(15, TimeUnit.SECONDS));
        }
        assertEquals(4, jdbc.queryForObject("SELECT count(*) FROM synthetic_decision_events WHERE owner_id = ? AND action = 'UNLINK_DELETED'", Integer.class, owner));
    }

    @Test
    void ownerCanReadRejectionStateButOtherPrincipalCannot() {
        activatePersonalEvidence();
        runPersonalFlow();
        UUID capture = jdbc.queryForObject("SELECT id FROM reconciliation_captures WHERE owner_id = ? AND source_id = ?", UUID.class, owner, source);
        var initial = decisions.rejectionState(owner, source, ORIGINAL, capture).orElseThrow();
        assertEquals(0, initial.revision());
        assertFalse(initial.rejected());
        assertFalse(initial.priorHistoryUnknown());
        assertTrue(decisions.reject(owner, source, ORIGINAL, capture, 0));
        var rejected = decisions.rejectionState(owner, source, ORIGINAL, capture).orElseThrow();
        assertEquals(1, rejected.revision());
        assertTrue(rejected.rejected());
        assertFalse(decisions.reopen(owner, source, ORIGINAL, capture, -1));
        assertFalse(decisions.reopen(owner, source, ORIGINAL, capture, Long.MAX_VALUE));
        assertFalse(decisions.reopen(owner, source, new SyntheticBindings.Binding(UUID.randomUUID(), 1), capture, 1));
        assertFalse(decisions.reject(owner, source, ORIGINAL, capture, -1));
        assertFalse(decisions.reject(owner, source, ORIGINAL, capture, Long.MAX_VALUE));
        assertEquals(rejected, decisions.rejectionState(owner, source, ORIGINAL, capture).orElseThrow());
        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
                org.springframework.security.authentication.UsernamePasswordAuthenticationToken.authenticated("other-owner", null, List.of()));
        assertThrows(SyntheticLoopbackFlow.FlowException.class, () -> decisions.rejectionState(owner, source, ORIGINAL, capture));
        assertThrows(SyntheticLoopbackFlow.FlowException.class, () -> decisions.reopen(owner, source, ORIGINAL, capture, 1));
        assertTrue(decisions.rejectionState("other-owner", source, ORIGINAL, capture).isEmpty());
        assertFalse(decisions.reopen("other-owner", source, ORIGINAL, capture, 1));
    }

    @Test
    void simultaneousReopenWithSameRevisionHasOnlyOneWinner() throws Exception {
        activatePersonalEvidence();
        runPersonalFlow();
        UUID capture = jdbc.queryForObject("SELECT id FROM reconciliation_captures WHERE owner_id = ? AND source_id = ?", UUID.class, owner, source);
        assertTrue(decisions.reject(owner, source, ORIGINAL, capture, 0));
        var start = new CountDownLatch(1);
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var a = pool.submit(() -> { start.await(); authenticate(); try { return decisions.reopen(owner, source, ORIGINAL, capture, 1); }
                finally { org.springframework.security.core.context.SecurityContextHolder.clearContext(); } });
            var b = pool.submit(() -> { start.await(); authenticate(); try { return decisions.reopen(owner, source, ORIGINAL, capture, 1); }
                finally { org.springframework.security.core.context.SecurityContextHolder.clearContext(); } });
            start.countDown();
            assertNotEquals(a.get(10, TimeUnit.SECONDS), b.get(10, TimeUnit.SECONDS));
        }
        var state = decisions.rejectionState(owner, source, ORIGINAL, capture).orElseThrow();
        assertEquals(2, state.revision());
        assertFalse(state.rejected());
        assertEquals(2, jdbc.queryForObject("SELECT count(*) FROM synthetic_decision_events WHERE owner_id = ? AND capture_id = ?", Integer.class, owner, capture));
    }

    @Test
    void reopeningLegacyRejectionRetainsUnknownEarlierHistory() {
        activatePersonalEvidence();
        runPersonalFlow();
        UUID capture = jdbc.queryForObject("SELECT id FROM reconciliation_captures WHERE owner_id = ? AND source_id = ?", UUID.class, owner, source);
        jdbc.update("INSERT INTO synthetic_capture_rejections (owner_id, capture_id) VALUES (?, ?)", owner, capture);
        jdbc.update("UPDATE synthetic_capture_provenance SET prior_decision_history_unknown = true WHERE owner_id = ? AND capture_id = ?", owner, capture);
        assertTrue(decisions.reopen(owner, source, ORIGINAL, capture, 0));
        assertEquals(new SyntheticReconciliation.RejectionState(1, false, true), decisions.rejectionState(owner, source, ORIGINAL, capture).orElseThrow());
        assertEquals(List.of("REOPEN"), jdbc.queryForList("SELECT action FROM synthetic_decision_events WHERE owner_id = ? AND capture_id = ?", String.class, owner, capture));
    }

    @Test
    void historyFailureRollsBackRejectionAndReopening() {
        activatePersonalEvidence();
        runPersonalFlow();
        UUID capture = jdbc.queryForObject("SELECT id FROM reconciliation_captures WHERE owner_id = ? AND source_id = ?", UUID.class, owner, source);
        jdbc.execute("CREATE FUNCTION fail_rejection_event() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN RAISE EXCEPTION 'synthetic failure'; END $$");
        jdbc.execute("CREATE TRIGGER fail_rejection_event BEFORE INSERT ON synthetic_decision_events FOR EACH ROW EXECUTE FUNCTION fail_rejection_event()");
        try {
            assertThrows(org.springframework.dao.DataAccessException.class, () -> decisions.reject(owner, source, ORIGINAL, capture, 0));
            assertEquals(new SyntheticReconciliation.RejectionState(0, false, false), decisions.rejectionState(owner, source, ORIGINAL, capture).orElseThrow());
        } finally {
            jdbc.execute("DROP TRIGGER fail_rejection_event ON synthetic_decision_events");
        }
        try {
            assertTrue(decisions.reject(owner, source, ORIGINAL, capture, 0));
            jdbc.execute("CREATE TRIGGER fail_rejection_event BEFORE INSERT ON synthetic_decision_events FOR EACH ROW EXECUTE FUNCTION fail_rejection_event()");
            assertThrows(org.springframework.dao.DataAccessException.class, () -> decisions.reopen(owner, source, ORIGINAL, capture, 1));
            assertEquals(new SyntheticReconciliation.RejectionState(1, true, false), decisions.rejectionState(owner, source, ORIGINAL, capture).orElseThrow());
        } finally {
            jdbc.execute("DROP TRIGGER IF EXISTS fail_rejection_event ON synthetic_decision_events");
            jdbc.execute("DROP FUNCTION fail_rejection_event()");
        }
    }

    @Test
    void historyFailureRollsBackLinkAndManualDeletion() {
        activatePersonalEvidence();
        runPersonalFlow();
        UUID capture = jdbc.queryForObject("SELECT id FROM reconciliation_captures WHERE owner_id = ? AND source_id = ?", UUID.class, owner, source);
        UUID manual = UUID.randomUUID();
        ledger.insert(manual, UUID.randomUUID(), owner, java.time.LocalDate.of(2026, 12, 1), "synthetic", 1234,
                br.com.acompanhamento.domain.Transaction.Kind.EXPENSE);
        jdbc.execute("CREATE FUNCTION fail_link_event() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN RAISE EXCEPTION 'synthetic failure'; END $$");
        jdbc.execute("CREATE TRIGGER fail_link_event BEFORE INSERT ON synthetic_decision_events FOR EACH ROW EXECUTE FUNCTION fail_link_event()");
        try {
            assertThrows(org.springframework.dao.DataAccessException.class, () -> decisions.link(owner, source, ORIGINAL, capture, selected(manual), 0));
            assertEquals(0, decisions.rejectionState(owner, source, ORIGINAL, capture).orElseThrow().revision());
            assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM reconciliation_links WHERE owner_id = ? AND capture_id = ?", Integer.class, owner, capture));
        } finally { jdbc.execute("DROP TRIGGER fail_link_event ON synthetic_decision_events"); }
        try {
            assertTrue(decisions.link(owner, source, ORIGINAL, capture, selected(manual), 0));
            jdbc.execute("CREATE TRIGGER fail_link_event BEFORE INSERT ON synthetic_decision_events FOR EACH ROW EXECUTE FUNCTION fail_link_event()");
            assertThrows(org.springframework.dao.DataAccessException.class, () -> ledger.delete(manual, owner));
            assertEquals(1, decisions.rejectionState(owner, source, ORIGINAL, capture).orElseThrow().revision());
            assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM reconciliation_links WHERE owner_id = ? AND capture_id = ? AND unlinked_at IS NULL", Integer.class, owner, capture));
            assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM manual_transactions WHERE owner_id = ? AND id = ? AND deleted_at IS NULL", Integer.class, owner, manual));
        } finally {
            jdbc.execute("DROP TRIGGER IF EXISTS fail_link_event ON synthetic_decision_events");
            jdbc.execute("DROP FUNCTION fail_link_event()");
        }
    }

    @Test
    void rejectionAndOpenConflictsPreventLinkAndOldProvenanceIsNotInvented() {
        activatePersonalEvidence();
        runPersonalFlow();
        UUID capture = jdbc.queryForObject("SELECT id FROM reconciliation_captures WHERE owner_id = ? AND source_id = ?", UUID.class, owner, source);
        UUID manual = UUID.randomUUID();
        ledger.insert(manual, UUID.randomUUID(), owner, java.time.LocalDate.of(2026, 12, 1), "synthetic", 1234,
                br.com.acompanhamento.domain.Transaction.Kind.CARD_PURCHASE);
        changed.set(true);
        assertEquals(SyntheticBatchService.Status.REVIEW_REQUIRED, runPersonalFlow().status());
        assertFalse(decisions.link(owner, source, ORIGINAL, capture, selected(manual), 0));
        assertTrue(decisions.reject(owner, source, ORIGINAL, capture, 0));
        assertFalse(decisions.reject(owner, source, ORIGINAL, capture, 0));
        assertFalse(decisions.link(owner, source, ORIGINAL, capture, selected(manual), 1));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM manual_transactions WHERE owner_id = ?", Integer.class, owner));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM reconciliation_links WHERE owner_id = ?", Integer.class, owner));
    }

    @Test
    void directRepositoryCannotLinkARejectedSyntheticCapture() {
        activatePersonalEvidence();
        runPersonalFlow();
        UUID capture = jdbc.queryForObject("SELECT id FROM reconciliation_captures WHERE owner_id = ? AND source_id = ?", UUID.class, owner, source);
        UUID manual = UUID.randomUUID();
        ledger.insert(manual, UUID.randomUUID(), owner, java.time.LocalDate.of(2026, 12, 1), "synthetic", 1234,
                br.com.acompanhamento.domain.Transaction.Kind.EXPENSE);
        assertTrue(decisions.reject(owner, source, ORIGINAL, capture, 0));
        assertFalse(reconciliation.link(owner, UUID.randomUUID(), capture, manual));
    }

    @Test
    void directRepositoryCannotLinkSyntheticCaptureWithOpenConflict() {
        activatePersonalEvidence();
        runPersonalFlow();
        UUID capture = jdbc.queryForObject("SELECT id FROM reconciliation_captures WHERE owner_id = ? AND source_id = ?", UUID.class, owner, source);
        UUID manual = UUID.randomUUID();
        ledger.insert(manual, UUID.randomUUID(), owner, java.time.LocalDate.of(2026, 12, 1), "synthetic", 1234,
                br.com.acompanhamento.domain.Transaction.Kind.EXPENSE);
        changed.set(true);
        runPersonalFlow();
        assertFalse(reconciliation.link(owner, UUID.randomUUID(), capture, manual));
    }

    @Test
    void anotherPrincipalCannotUnlinkOrRejectForTheOwner() {
        activatePersonalEvidence();
        runPersonalFlow();
        UUID capture = jdbc.queryForObject("SELECT id FROM reconciliation_captures WHERE owner_id = ? AND source_id = ?", UUID.class, owner, source);
        UUID manual = UUID.randomUUID();
        ledger.insert(manual, UUID.randomUUID(), owner, java.time.LocalDate.of(2026, 12, 1), "synthetic", 1234,
                br.com.acompanhamento.domain.Transaction.Kind.EXPENSE);
        assertTrue(decisions.link(owner, source, ORIGINAL, capture, selected(manual), 0));
        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
                org.springframework.security.authentication.UsernamePasswordAuthenticationToken.authenticated("other-owner", null, List.of()));
        assertThrows(SyntheticLoopbackFlow.FlowException.class, () -> decisions.unlink(owner, source, ORIGINAL, capture, 1));
        authenticate();
        assertTrue(decisions.unlink(owner, source, ORIGINAL, capture, 1));
        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
                org.springframework.security.authentication.UsernamePasswordAuthenticationToken.authenticated("other-owner", null, List.of()));
        assertThrows(SyntheticLoopbackFlow.FlowException.class, () -> decisions.reject(owner, source, ORIGINAL, capture, 0));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM synthetic_capture_rejections WHERE owner_id = ? AND capture_id = ?", Integer.class, owner, capture));
    }

    @Test
    void everyIncompleteFieldNeedsReviewAndChangedItemCannotClaimKnownIdentity() {
        activatePersonalEvidence();
        var revisions = personalEvidence.current(owner, source);
        var date = java.time.LocalDate.of(2026, 12, 1);
        var known = new IdempotentCaptureRepository.Data("account", "known", -100L, "BRL", date, IdempotentCaptureRepository.State.CONFIRMED);
        var noAmount = new IdempotentCaptureRepository.Data("account", "amount", null, "BRL", date, IdempotentCaptureRepository.State.CONFIRMED);
        var noDate = new IdempotentCaptureRepository.Data("account", "date", -100L, "BRL", null, IdempotentCaptureRepository.State.CONFIRMED);
        var unknown = new IdempotentCaptureRepository.Data("account", "state", -100L, "BRL", date, IdempotentCaptureRepository.State.UNKNOWN);
        var noIdentity = new IdempotentCaptureRepository.Data(null, null, -100L, "BRL", date, IdempotentCaptureRepository.State.CONFIRMED);
        assertEquals(SyntheticBatchService.Status.STORED_UNVERIFIED,
                boundBatch.storePersonal(owner, source, 1, ORIGINAL, 1, 1, revisions, Instant.now().plusSeconds(3600), List.of(known)).status());
        for (var data : List.of(noAmount, noDate, unknown, noIdentity)) {
            assertEquals(SyntheticBatchService.Status.REVIEW_REQUIRED,
                    boundBatch.storePersonal(owner, source, 1, ORIGINAL, 1, 1, revisions, Instant.now().plusSeconds(3600), List.of(data)).status());
        }
        UUID nextItem = UUID.randomUUID();
        changeItemDirectly(nextItem);
        var next = new SyntheticBindings.Binding(nextItem, 2);
        assertTrue(bindings.review(owner, source, 1, next));
        activatePersonalEvidence(next);
        var updated = personalEvidence.current(owner, source);
        assertThrows(SyntheticLoopbackFlow.FlowException.class, () -> boundBatch.storePersonal(owner, source, 1, next, 1, 1,
                updated, Instant.now().plusSeconds(3600), List.of(known)));
        assertTrue(reviews.findOpen(owner).isEmpty());
    }

    @Test
    void changedItemAndLegacyCaptureRequireReviewWithoutProvenanceGuessing() {
        activatePersonalEvidence();
        runPersonalFlow();
        UUID capture = jdbc.queryForObject("SELECT id FROM reconciliation_captures WHERE owner_id = ? AND source_id = ?", UUID.class, owner, source);
        UUID other = UUID.randomUUID();
        jdbc.update("UPDATE synthetic_source_bindings SET item_id = ? WHERE owner_id = ? AND source_id = ?", other, owner, source);
        assertFalse(decisions.reject(owner, source, new SyntheticBindings.Binding(other, 2), capture, 0));
        jdbc.update("UPDATE synthetic_source_bindings SET item_id = ? WHERE owner_id = ? AND source_id = ?", ITEM, owner, source);
        jdbc.update("DELETE FROM synthetic_capture_provenance WHERE owner_id = ? AND capture_id = ?", owner, capture);
        var returned = new SyntheticBindings.Binding(ITEM, 3);
        assertTrue(bindings.review(owner, source, 1, returned));
        activatePersonalEvidence(returned);
        assertThrows(SyntheticLoopbackFlow.FlowException.class, this::runPersonalFlow);
        assertFalse(decisions.reject(owner, source, ORIGINAL, capture, 0));
        assertFalse(decisions.reject(owner, source, returned, capture, 0));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM synthetic_capture_provenance WHERE owner_id = ? AND capture_id = ?", Integer.class, owner, capture));
    }

    @Test
    void twoSyntheticAccountsRepeatWithoutDuplicatesAndMissingIdentityNeedsReview() {
        activatePersonalEvidence();
        var revisions = personalEvidence.current(owner, source);
        var first = new IdempotentCaptureRepository.Data("synthetic-a", "same-id", -100L, "BRL", null, IdempotentCaptureRepository.State.UNKNOWN);
        var second = new IdempotentCaptureRepository.Data("synthetic-b", "same-id", -200L, "BRL", null, IdempotentCaptureRepository.State.UNKNOWN);
        var missing = new IdempotentCaptureRepository.Data(null, null, null, null, null, IdempotentCaptureRepository.State.UNKNOWN);
        var result = boundBatch.storePersonal(owner, source, 1, ORIGINAL, 1, 1, revisions, Instant.now().plusSeconds(3600), List.of(first, second, missing));
        assertEquals(SyntheticBatchService.Status.REVIEW_REQUIRED, result.status());
        assertEquals(3, result.created());
        assertEquals(1, result.unidentified());
        var repeated = boundBatch.storePersonal(owner, source, 1, ORIGINAL, 1, 1, revisions, Instant.now().plusSeconds(3600), List.of(first, second));
        assertEquals(2, repeated.repeated());
        assertEquals(3, jdbc.queryForObject("SELECT count(*) FROM reconciliation_captures WHERE owner_id = ? AND source_id = ?", Integer.class, owner, source));
        String other = "other-" + UUID.randomUUID();
        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
                org.springframework.security.authentication.UsernamePasswordAuthenticationToken.authenticated(other, null, List.of()));
        UUID firstCapture = result.createdIds().getFirst();
        assertFalse(decisions.reject(other, source, ORIGINAL, firstCapture, 0));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM synthetic_capture_rejections WHERE capture_id = ?", Integer.class, firstCapture));
    }

    @Test
    void concurrentRejectAndLinkCannotBothWin() throws Exception {
        activatePersonalEvidence();
        runPersonalFlow();
        UUID capture = jdbc.queryForObject("SELECT id FROM reconciliation_captures WHERE owner_id = ? AND source_id = ?", UUID.class, owner, source);
        UUID manual = UUID.randomUUID();
        ledger.insert(manual, UUID.randomUUID(), owner, java.time.LocalDate.of(2026, 12, 1), "synthetic", 1234,
                br.com.acompanhamento.domain.Transaction.Kind.OWN_TRANSFER);
        var start = new CountDownLatch(1);
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var link = pool.submit(() -> { start.await(); authenticate(); try { return decisions.link(owner, source, ORIGINAL, capture, selected(manual), 0); }
                finally { org.springframework.security.core.context.SecurityContextHolder.clearContext(); } });
            var reject = pool.submit(() -> { start.await(); authenticate(); try { return decisions.reject(owner, source, ORIGINAL, capture, 0); }
                finally { org.springframework.security.core.context.SecurityContextHolder.clearContext(); } });
            start.countDown();
            assertNotEquals(link.get(10, TimeUnit.SECONDS), reject.get(10, TimeUnit.SECONDS));
        }
        assertEquals(1, jdbc.queryForObject("SELECT (SELECT count(*) FROM reconciliation_links WHERE owner_id = ? AND capture_id = ? AND unlinked_at IS NULL) + "
                + "(SELECT count(*) FROM synthetic_capture_rejections WHERE owner_id = ? AND capture_id = ?)", Integer.class, owner, capture, owner, capture));
    }

    @Test
    void linkWaitsForConcurrentDivergenceAndThenSeesConflict() throws Exception {
        activatePersonalEvidence();
        runPersonalFlow();
        UUID capture = jdbc.queryForObject("SELECT id FROM reconciliation_captures WHERE owner_id = ? AND source_id = ?", UUID.class, owner, source);
        UUID manual = UUID.randomUUID();
        ledger.insert(manual, UUID.randomUUID(), owner, java.time.LocalDate.of(2026, 12, 1), "synthetic", 1234,
                br.com.acompanhamento.domain.Transaction.Kind.EXPENSE);
        var revisions = personalEvidence.current(owner, source);
        try (var pool = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            var pending = new java.util.concurrent.atomic.AtomicReference<java.util.concurrent.Future<Boolean>>();
            var started = new CountDownLatch(1);
            new org.springframework.transaction.support.TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                boundBatch.storePersonal(owner, source, 1, ORIGINAL, 1, 1, revisions, Instant.now().plusSeconds(3600),
                        singleRecordBatch(TRANSACTION, -999L));
                pending.set(pool.submit(() -> { authenticate(); started.countDown();
                    try { return decisions.link(owner, source, ORIGINAL, capture, selected(manual), 0); }
                    finally { org.springframework.security.core.context.SecurityContextHolder.clearContext(); } }));
                try { assertTrue(started.await(5, TimeUnit.SECONDS)); }
                catch (InterruptedException ex) { Thread.currentThread().interrupt(); throw new AssertionError(ex); }
                assertThrows(java.util.concurrent.TimeoutException.class, () -> pending.get().get(500, TimeUnit.MILLISECONDS));
            });
            assertFalse(pending.get().get(10, TimeUnit.SECONDS));
        }
    }

    @Test
    void provenanceWriteFailureRollsBackTheWholePersonalBatch() {
        activatePersonalEvidence();
        jdbc.execute("CREATE FUNCTION fail_synthetic_provenance() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN RAISE EXCEPTION 'synthetic failure'; END $$");
        jdbc.execute("CREATE TRIGGER fail_synthetic_provenance BEFORE INSERT ON synthetic_capture_provenance FOR EACH ROW EXECUTE FUNCTION fail_synthetic_provenance()");
        try {
            assertThrows(org.springframework.dao.DataAccessException.class, this::runPersonalFlow);
            assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM reconciliation_captures WHERE owner_id = ? AND source_id = ?", Integer.class, owner, source));
        } finally {
            jdbc.execute("DROP TRIGGER fail_synthetic_provenance ON synthetic_capture_provenance");
            jdbc.execute("DROP FUNCTION fail_synthetic_provenance()");
        }
    }

    private void authenticate() {
        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
                org.springframework.security.authentication.UsernamePasswordAuthenticationToken.authenticated(owner, null, List.of()));
    }

    @Test void personalReadRejectsProviderRevocationDuringHttp() throws Exception {
        personalReadInterruptedBy(() -> personalEvidence.set(owner, source, ORIGINAL, "PROVIDER", false, Instant.now().plusSeconds(3600)));
    }

    @Test void personalReadRejectsBankRevocationDuringHttp() throws Exception {
        personalReadInterruptedBy(() -> personalEvidence.set(owner, source, ORIGINAL, "BANK", false, Instant.now().plusSeconds(3600)));
    }

    @Test void personalReadRejectsLocalRevocationDuringHttp() throws Exception {
        personalReadInterruptedBy(() -> assertTrue(consent.revoke(owner, source)));
    }

    @Test void personalReadRejectsCredentialRotationDuringHttp() throws Exception {
        personalReadInterruptedBy(() -> {
            byte[] next = new byte[32];
            next[0] = 1;
            assertTrue(vault.rotate(owner, source, 1, 1, 1, key, 2, new SecretKeySpec(next, "AES")));
        });
    }

    @Test void personalReadRejectsChangedBindingDuringHttp() throws Exception {
        personalReadInterruptedBy(() -> assertEquals(1, jdbc.update(
                "UPDATE synthetic_source_bindings SET item_id = ? WHERE owner_id = ? AND source_id = ?",
                UUID.randomUUID(), owner, source)));
    }

    @Test void personalReadRejectsEvidenceFromAnEarlierBindingBeforeHttp() {
        activatePersonalEvidence();
        assertEquals(1, jdbc.update("UPDATE synthetic_source_bindings SET item_id = ? WHERE owner_id = ? AND source_id = ?",
                UUID.randomUUID(), owner, source));
        assertThrows(SyntheticLoopbackFlow.FlowException.class, this::runPersonalFlow);
        assertEquals(0, requests.get());
    }

    @Test void boundItemCannotChangeUntilBatchTransactionFinishes() throws Exception {
        try (var pool = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            var pending = new java.util.concurrent.atomic.AtomicReference<java.util.concurrent.Future<Integer>>();
            var started = new CountDownLatch(1);
            var tx = new org.springframework.transaction.support.TransactionTemplate(transactionManager);
            tx.executeWithoutResult(status -> {
                boundBatch.store(owner, source, 1, ORIGINAL, 1, 1, singleRecordBatch(TRANSACTION, -1234L));
                pending.set(pool.submit(() -> {
                    started.countDown();
                    return jdbc.update("UPDATE synthetic_source_bindings SET item_id = ? WHERE owner_id = ? AND source_id = ?",
                            UUID.randomUUID(), owner, source);
                }));
                try { assertTrue(started.await(5, TimeUnit.SECONDS)); }
                catch (InterruptedException ex) { Thread.currentThread().interrupt(); throw new AssertionError(ex); }
                assertThrows(java.util.concurrent.TimeoutException.class, () -> pending.get().get(500, TimeUnit.MILLISECONDS));
            });
            assertEquals(1, pending.get().get(10, TimeUnit.SECONDS));
            assertEquals(List.of(-1234L), capturedAmounts(source));
        }
    }

    @Test void personalReadRejectsChangedEvidenceEvenIfReactivated() throws Exception {
        personalReadInterruptedBy(() -> personalEvidence.set(owner, source, ORIGINAL, "BANK", true, Instant.now().plusSeconds(3600)));
    }

    @Test void expiredEvidenceAndOtherOwnerDenyBeforeHttp() {
        activatePersonalEvidence();
        personalEvidence.set(owner, source, ORIGINAL, "BANK", true, Instant.now().minusSeconds(1));
        assertThrows(SyntheticLoopbackFlow.FlowException.class, this::runPersonalFlow);
        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
                org.springframework.security.authentication.UsernamePasswordAuthenticationToken.authenticated("other-owner", null, List.of()));
        assertThrows(SyntheticLoopbackFlow.FlowException.class, this::runPersonalFlow);
        assertEquals(0, requests.get());
        assertTrue(capturedAmounts(source).isEmpty());
    }

    @Test void otherPrincipalCannotReadWhenEveryEvidenceIsValid() {
        activatePersonalEvidence();
        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
                org.springframework.security.authentication.UsernamePasswordAuthenticationToken.authenticated("other-owner", null, List.of()));
        assertThrows(SyntheticLoopbackFlow.FlowException.class, this::runPersonalFlow);
        assertEquals(0, requests.get());
        assertTrue(capturedAmounts(source).isEmpty());
    }

    @Test void otherPrincipalCannotChangeSyntheticEvidence() {
        activatePersonalEvidence();
        var original = personalEvidence.current(owner, source);
        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
                org.springframework.security.authentication.UsernamePasswordAuthenticationToken.authenticated("other-owner", null, List.of()));
        assertThrows(SyntheticLoopbackFlow.FlowException.class,
                () -> personalEvidence.set(owner, source, ORIGINAL, "BANK", false, Instant.now().plusSeconds(3600)));
        assertThrows(SyntheticLoopbackFlow.FlowException.class, () -> personalEvidence.current(owner, source));
        authenticate();
        assertEquals(original, personalEvidence.current(owner, source));
        assertEquals(0, requests.get());
    }

    @Test void expiredItemConsentCannotBeStoredAfterHttp() {
        activatePersonalEvidence();
        var revisions = personalEvidence.current(owner, source);
        assertThrows(SyntheticLoopbackFlow.FlowException.class, () -> boundBatch.storePersonal(owner, source, 1, ORIGINAL,
                1, 1, revisions, Instant.now().minusSeconds(1), singleRecordBatch(TRANSACTION, -1234L)));
        assertTrue(capturedAmounts(source).isEmpty());
    }

    @Test
    void bankRevocationWhileWaitingForSourcePreventsEvenAuthentication() throws Exception {
        activatePersonalEvidence();
        try (var pool = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            var pending = new org.springframework.transaction.support.TransactionTemplate(transactionManager).execute(status -> {
                personalEvidence.set(owner, source, ORIGINAL, "BANK", false, Instant.now().plusSeconds(3600));
                var read = pool.submit(() -> {
                    authenticate();
                    try { return runPersonalFlow(); }
                    finally { org.springframework.security.core.context.SecurityContextHolder.clearContext(); }
                });
                awaitCompetingLock(read);
                return read;
            });
            var failure = assertThrows(java.util.concurrent.ExecutionException.class, () -> pending.get(10, TimeUnit.SECONDS));
            assertInstanceOf(SyntheticLoopbackFlow.FlowException.class, failure.getCause());
            assertEquals(0, requests.get());
            assertTrue(capturedAmounts(source).isEmpty());
        }
    }

    @Test
    void expirationDuringStorageRollsBackTheEntireBatch() {
        activatePersonalEvidence();
        var revisions = personalEvidence.current(owner, source);
        jdbc.execute("CREATE FUNCTION expire_evidence() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN "
                + "UPDATE synthetic_personal_evidence SET expires_at = clock_timestamp() "
                + "WHERE owner_id = NEW.owner_id AND source_id = NEW.source_id AND layer = 'BANK'; RETURN NEW; END $$");
        jdbc.execute("CREATE TRIGGER expire_evidence AFTER INSERT ON reconciliation_captures "
                + "FOR EACH ROW EXECUTE FUNCTION expire_evidence()");
        try {
            assertThrows(SyntheticLoopbackFlow.FlowException.class, () -> boundBatch.storePersonal(owner, source, 1, ORIGINAL,
                    1, 1, revisions, Instant.now().plusSeconds(3600), singleRecordBatch(TRANSACTION, -1234L)));
            assertTrue(capturedAmounts(source).isEmpty());
            assertEquals(revisions, personalEvidence.current(owner, source));
        } finally {
            jdbc.execute("DROP TRIGGER expire_evidence ON reconciliation_captures");
            jdbc.execute("DROP FUNCTION expire_evidence()");
        }
    }

    @Test
    void disabledCredentialDuringCaptureRollsBackSandboxBatch() {
        duringBatch("reconciliation_captures", () -> boundBatch.store(owner, source, 1, ORIGINAL, 1, 1,
                singleRecordBatch(TRANSACTION, -1234L)));
    }

    @Test
    void disabledCredentialDuringProvenanceRollsBackPersonalBatch() {
        activatePersonalEvidence();
        var revisions = personalEvidence.current(owner, source);
        duringBatch("synthetic_capture_provenance", () -> boundBatch.storePersonal(owner, source, 1, ORIGINAL,
                1, 1, revisions, Instant.now().plusSeconds(3600), singleRecordBatch(TRANSACTION, -1234L)));
    }

    private void duringBatch(String table, Runnable store) {
        jdbc.execute("CREATE FUNCTION disable_on_insert() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN "
                + "UPDATE credential_envelopes SET disabled_at = clock_timestamp(), disabled_consent_revision = 1 "
                + "WHERE owner_id = NEW.owner_id; RETURN NEW; END $$");
        jdbc.execute("CREATE TRIGGER disable_on_insert AFTER INSERT ON " + table
                + " FOR EACH ROW EXECUTE FUNCTION disable_on_insert()");
        try {
            assertThrows(SyntheticLoopbackFlow.FlowException.class, store::run);
            assertTrue(capturedAmounts(source).isEmpty());
            assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM credential_envelopes "
                    + "WHERE owner_id = ? AND source_id = ? AND disabled_at IS NULL", Integer.class, owner, source));
        } finally {
            jdbc.execute("DROP TRIGGER disable_on_insert ON " + table);
            jdbc.execute("DROP FUNCTION disable_on_insert()");
        }
    }

    @Autowired SyntheticBindings bindings;
    private static final SyntheticBindings.Binding ORIGINAL = new SyntheticBindings.Binding(ITEM, 1);

    @Test
    void bindingHistoryDistinguishesAnAcknowledgedReturnFromTheFirstObservation() {
        UUID replacement = UUID.randomUUID();
        assertEquals(ORIGINAL, bindings.current(owner, source));
        assertEquals(ORIGINAL, bindings.readable(owner, source));
        var first = bindings.history(owner, source, 1).orElseThrow();
        assertEquals(ORIGINAL, first.binding());
        assertNull(first.previousItem());
        assertNotNull(first.observedAt());
        assertFalse(first.priorHistoryUnknown());
        assertTrue(first.reviewedAt().isEmpty());
        assertEquals("Entry[redacted]", first.toString());
        assertEquals("Binding[redacted]", ORIGINAL.toString());
        assertFalse(bindings.review(owner, source, 1, null));
        assertFalse(bindings.review(owner, source, 1, ORIGINAL));
        assertFalse(bindings.change(owner, source, 1, ORIGINAL, ITEM));
        assertTrue(bindings.change(owner, source, 1, ORIGINAL, replacement));
        var second = new SyntheticBindings.Binding(replacement, 2);
        assertEquals(second, bindings.current(owner, source));
        assertEquals(ITEM, bindings.history(owner, source, 2).orElseThrow().previousItem());
        assertThrows(SyntheticLoopbackFlow.FlowException.class, () -> bindings.readable(owner, source));
        assertFalse(bindings.change(owner, source, 1, ORIGINAL, UUID.randomUUID()));
        assertFalse(bindings.review(owner, source, 1, ORIGINAL));
        assertTrue(bindings.review(owner, source, 1, second));
        assertFalse(bindings.review(owner, source, 1, second));
        assertEquals(second, bindings.readable(owner, source));
        assertTrue(bindings.history(owner, source, 2).orElseThrow().reviewedAt().isPresent());
        assertTrue(bindings.change(owner, source, 1, second, ITEM));
        assertFalse(bindings.change(owner, source, 1, ORIGINAL, replacement));
        assertFalse(bindings.review(owner, source, 1, ORIGINAL));
        assertThrows(SyntheticLoopbackFlow.FlowException.class, () -> bindings.readable(owner, source));
        var third = new SyntheticBindings.Binding(ITEM, 3);
        assertEquals(third, bindings.current(owner, source));
        assertEquals(replacement, bindings.history(owner, source, 3).orElseThrow().previousItem());
        assertTrue(bindings.review(owner, source, 1, third));
        assertEquals(third, bindings.readable(owner, source));
        assertTrue(bindings.history(owner, source, 4).isEmpty());
        assertEquals(first, bindings.history(owner, source, 1).orElseThrow());
    }

    @Test
    void writersCannotResetAnExistingGenerationEvenThroughDirectSql() {
        changeItemDirectly(ITEM);
        assertTrue(bindings.history(owner, source, 2).isEmpty());
        returnToOriginalItem();
        var third = new SyntheticBindings.Binding(ITEM, 3);
        assertEquals(third, bindings.current(owner, source));
        for (String operation : List.of(
                "UPDATE synthetic_source_bindings SET item_generation = 1",
                "UPDATE synthetic_source_bindings SET item_generation = 4, item_id = gen_random_uuid()",
                "UPDATE synthetic_source_bindings SET owner_id = 'other'",
                "UPDATE synthetic_source_bindings SET source_id = gen_random_uuid()",
                "DELETE FROM synthetic_source_bindings")) {
            assertThrows(org.springframework.dao.DataAccessException.class, () ->
                    jdbc.update(operation + " WHERE owner_id = ? AND source_id = ?", owner, source));
        }
        var unbound = UUID.randomUUID();
        jdbc.update("INSERT INTO reconciliation_sources (id, owner_id) VALUES (?, ?)", unbound, owner);
        assertThrows(org.springframework.dao.DataAccessException.class, () -> jdbc.update(
                "INSERT INTO synthetic_source_bindings (owner_id, source_id, item_id, item_generation) VALUES (?, ?, ?, 2)",
                owner, unbound, UUID.randomUUID()));
        assertEquals(third, bindings.current(owner, source));
        assertTrue(bindings.history(owner, source, 4).isEmpty());
    }

    @Test
    void failedHistoryAppendRollsBackTheBindingChange() {
        jdbc.execute("CREATE FUNCTION fail_binding_history() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN "
                + "RAISE EXCEPTION 'test rollback'; END $$");
        jdbc.execute("CREATE TRIGGER fail_binding_history BEFORE INSERT ON synthetic_binding_history "
                + "FOR EACH ROW EXECUTE FUNCTION fail_binding_history()");
        try {
            assertThrows(org.springframework.dao.DataAccessException.class, () ->
                    bindings.change(owner, source, 1, ORIGINAL, UUID.randomUUID()));
            assertEquals(ORIGINAL, bindings.current(owner, source));
            assertTrue(bindings.history(owner, source, 2).isEmpty());
        } finally {
            jdbc.execute("DROP TRIGGER fail_binding_history ON synthetic_binding_history");
            jdbc.execute("DROP FUNCTION fail_binding_history()");
        }
    }

    @Test
    void competingChangesFromTheSameGenerationHaveASingleWinner() throws Exception {
        var other = UUID.randomUUID();
        try (var pool = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            var losing = new org.springframework.transaction.support.TransactionTemplate(transactionManager).execute(status -> {
                assertTrue(bindings.change(owner, source, 1, ORIGINAL, other));
                var pending = pool.submit(() -> {
                    authenticate();
                    try { return bindings.change(owner, source, 1, ORIGINAL, UUID.randomUUID()); }
                    finally { org.springframework.security.core.context.SecurityContextHolder.clearContext(); }
                });
                awaitCompetingLock(pending);
                return pending;
            });
            assertFalse(losing.get(10, TimeUnit.SECONDS));
        }
        assertEquals(new SyntheticBindings.Binding(other, 2), bindings.current(owner, source));
        assertTrue(bindings.history(owner, source, 3).isEmpty());
    }

    @Test
    void consentLossWhileAcknowledgingRollsBackTheReview() {
        UUID next = UUID.randomUUID();
        assertTrue(bindings.change(owner, source, 1, ORIGINAL, next));
        var expected = new SyntheticBindings.Binding(next, 2);
        jdbc.execute("CREATE FUNCTION revoke_at_review() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN "
                + "UPDATE reconciliation_sources SET local_consent_active = FALSE, "
                + "local_consent_revision = local_consent_revision + 1 "
                + "WHERE owner_id = NEW.owner_id AND id = NEW.source_id; RETURN NEW; END $$");
        jdbc.execute("CREATE TRIGGER revoke_at_review AFTER INSERT ON synthetic_binding_reviews "
                + "FOR EACH ROW EXECUTE FUNCTION revoke_at_review()");
        try {
            assertThrows(SyntheticLoopbackFlow.FlowException.class, () -> bindings.review(owner, source, 1, expected));
            assertTrue(bindings.history(owner, source, 2).orElseThrow().reviewedAt().isEmpty());
            assertThrows(SyntheticLoopbackFlow.FlowException.class, () -> bindings.readable(owner, source));
        } finally {
            jdbc.execute("DROP TRIGGER revoke_at_review ON synthetic_binding_reviews");
            jdbc.execute("DROP FUNCTION revoke_at_review()");
        }
        assertTrue(bindings.review(owner, source, 1, expected));
    }

    @Test
    void expiredItemIsRejectedBeforeReadingEvenTheFirstRecord() {
        activatePersonalEvidence();
        var revisions = personalEvidence.current(owner, source);
        var unreadable = new java.util.AbstractList<IdempotentCaptureRepository.Data>() {
            @Override public int size() { return 1; }
            @Override public IdempotentCaptureRepository.Data get(int index) {
                throw new AssertionError("An expired batch must not be read");
            }
        };
        assertThrows(SyntheticLoopbackFlow.FlowException.class, () -> boundBatch.storePersonal(owner, source, 1, ORIGINAL,
                1, 1, revisions, Instant.now().minusSeconds(60), unreadable));
        assertTrue(capturedAmounts(source).isEmpty());
    }

    @Test
    void itemExpiringAfterCaptureRollsBackProvenanceAndCapture() {
        activatePersonalEvidence();
        var revisions = personalEvidence.current(owner, source);
        var expiry = Instant.now().plusSeconds(3600);
        var clock = org.mockito.Mockito.mock(JdbcTemplate.class, org.mockito.AdditionalAnswers.delegatesTo(jdbc));
        // Override only the database time comparison. The second observation sees the provisional insert.
        var observations = new java.util.ArrayList<Integer>();
        org.mockito.Mockito.doAnswer(invocation -> {
            int count = capturedAmounts(source).size();
            observations.add(count);
            return count == 0;
        }).when(clock).queryForObject("SELECT ? > clock_timestamp()", Boolean.class, java.sql.Timestamp.from(expiry));
        var store = new SyntheticBoundBatch(clock, consent, captures, personalEvidence);
        var tx = new org.springframework.transaction.support.TransactionTemplate(transactionManager);
        assertThrows(SyntheticLoopbackFlow.FlowException.class, () -> tx.executeWithoutResult(status ->
                store.storePersonal(owner, source, 1, ORIGINAL, 1, 1, revisions, expiry, singleRecordBatch(TRANSACTION, -1234L))));
        assertEquals(List.of(0, 1), observations);
        assertTrue(capturedAmounts(source).isEmpty());
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM synthetic_capture_provenance WHERE owner_id = ?",
                Integer.class, owner));
    }

    @Test
    void bindingCommandsRequireTheRightOwnerSourceAndConsent() {
        var item2 = UUID.randomUUID();
        var source2 = createBoundSource(item2);
        assertFalse(bindings.change(owner, source, 1, ORIGINAL, item2));
        assertFalse(bindings.change(owner, source2, 1, ORIGINAL, UUID.randomUUID()));
        assertThrows(SyntheticLoopbackFlow.FlowException.class, () -> bindings.change(owner, source, 0, ORIGINAL, UUID.randomUUID()));
        assertThrows(SyntheticLoopbackFlow.FlowException.class, () -> bindings.review(owner, source, 0, ORIGINAL));
        String initialOwner = owner;
        owner = "synthetic-" + UUID.randomUUID();
        authenticate();
        try {
            var other = createBoundSource(ITEM);
            assertEquals(ORIGINAL, bindings.current(owner, other));
            assertThrows(SyntheticLoopbackFlow.FlowException.class, () -> bindings.current(initialOwner, source));
            assertThrows(SyntheticLoopbackFlow.FlowException.class, () -> bindings.history(initialOwner, source, 1));
            assertThrows(SyntheticLoopbackFlow.FlowException.class, () -> bindings.readable(initialOwner, source));
            assertThrows(SyntheticLoopbackFlow.FlowException.class, () -> bindings.review(initialOwner, source, 1, ORIGINAL));
            assertThrows(SyntheticLoopbackFlow.FlowException.class, () -> bindings.change(initialOwner, source, 1, ORIGINAL, item2));
            assertThrows(SyntheticLoopbackFlow.FlowException.class, () -> bindings.change(owner, source, 1, ORIGINAL, item2));
            assertTrue(bindings.history(owner, source, 1).isEmpty());
            assertTrue(bindings.change(owner, other, 1, ORIGINAL, item2));
        } finally {
            owner = initialOwner;
            authenticate();
        }
        assertEquals(ORIGINAL, bindings.current(owner, source));
        assertEquals(new SyntheticBindings.Binding(item2, 1), bindings.current(owner, source2));
    }

    @Test
    void genericBatchCannotBypassGenerationChecksOnABoundSource() {
        UUID capture = runFlow().createdIds().getFirst();
        changeItemDirectly(UUID.randomUUID());
        for (var data : List.of(singleRecordBatch(TRANSACTION, -1234L), singleRecordBatch(TRANSACTION, -4321L),
                singleRecordBatch(UUID.randomUUID(), -1234L))) {
            assertThrows(SyntheticBatchService.BatchException.class, () -> batches.ingest(owner, source, 1, data));
        }
        assertTrue(bindings.review(owner, source, 1, bindings.current(owner, source)));
        assertThrows(SyntheticBatchService.BatchException.class, () -> batches.ingest(owner, source, 1, List.of()));
        assertThrows(SyntheticBatchService.BatchException.class, () ->
                batches.ingest(owner, source, 1, singleRecordBatch(TRANSACTION, -1234L)));
        assertEquals(List.of(capture), jdbc.queryForList("SELECT id FROM reconciliation_captures "
                + "WHERE owner_id = ? AND source_id = ?", UUID.class, owner, source));
        assertTrue(reviews.findOpen(owner).isEmpty());
    }

    @Test
    void initialBindingRechecksConsentAfterRecordingItsHistory() {
        var unbound = UUID.randomUUID();
        jdbc.update("INSERT INTO reconciliation_sources (id, owner_id) VALUES (?, ?)", unbound, owner);
        assertTrue(consent.activate(owner, unbound, 0, Instant.now().plusSeconds(3600)));
        jdbc.execute("CREATE FUNCTION expire_binding_consent() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN "
                + "UPDATE reconciliation_sources SET local_consent_expires_at = clock_timestamp() "
                + "WHERE owner_id = NEW.owner_id AND id = NEW.source_id; RETURN NEW; END $$");
        jdbc.execute("CREATE TRIGGER expire_binding_consent AFTER INSERT ON synthetic_binding_history "
                + "FOR EACH ROW EXECUTE FUNCTION expire_binding_consent()");
        try {
            assertThrows(SyntheticLoopbackFlow.FlowException.class, () -> flow.bind(owner, unbound, 1, UUID.randomUUID()));
            assertTrue(bindings.history(owner, unbound, 1).isEmpty());
            assertThrows(SyntheticLoopbackFlow.FlowException.class, () -> bindings.current(owner, unbound));
            assertThrows(SyntheticLoopbackFlow.FlowException.class, () ->
                    bindings.change(owner, source, 1, ORIGINAL, UUID.randomUUID()));
            assertEquals(ORIGINAL, bindings.current(owner, source));
            assertTrue(bindings.history(owner, source, 2).isEmpty());
        } finally {
            jdbc.execute("DROP TRIGGER expire_binding_consent ON synthetic_binding_history");
            jdbc.execute("DROP FUNCTION expire_binding_consent()");
        }
    }

    private SyntheticBindings.Binding returnAndReview() {
        returnToOriginalItem();
        var returned = new SyntheticBindings.Binding(ITEM, 3);
        assertTrue(bindings.review(owner, source, 1, returned));
        assertEquals(returned, bindings.readable(owner, source));
        return returned;
    }

    private UUID createManual() {
        UUID manual = UUID.randomUUID();
        ledger.insert(manual, UUID.randomUUID(), owner, java.time.LocalDate.of(2026, 12, 1), "synthetic", 1234,
                br.com.acompanhamento.domain.Transaction.Kind.EXPENSE);
        return manual;
    }

    @Test
    void reviewDoesNotRenewOldEvidenceOrMoveThePreviousCapture() {
        activatePersonalEvidence();
        var old = personalEvidence.current(owner, source);
        UUID capture = runPersonalFlow().createdIds().getFirst();
        var returned = returnAndReview();
        assertThrows(SyntheticLoopbackFlow.FlowException.class, () ->
                personalEvidence.set(owner, source, ORIGINAL, "BANK", true, Instant.now().plusSeconds(3600)));
        assertThrows(SyntheticLoopbackFlow.FlowException.class, () -> personalEvidence.current(owner, source));
        personalEvidence.set(owner, source, returned, "BANK", true, Instant.now().plusSeconds(3600));
        assertThrows(SyntheticLoopbackFlow.FlowException.class, () -> personalEvidence.current(owner, source));
        personalEvidence.set(owner, source, returned, "PROVIDER", true, Instant.now().plusSeconds(3600));
        var renewed = personalEvidence.current(owner, source);
        assertEquals(returned, renewed.binding());
        assertNotEquals(old, renewed);
        assertThrows(SyntheticLoopbackFlow.FlowException.class, () ->
                boundBatch.storePersonal(owner, source, 1, ORIGINAL, 1, 1, old, Instant.now().plusSeconds(60), List.of()));
        assertThrows(SyntheticLoopbackFlow.FlowException.class, () ->
                boundBatch.storePersonal(owner, source, 1, returned, 1, 1, old, Instant.now().plusSeconds(60), List.of()));
        assertThrows(SyntheticLoopbackFlow.FlowException.class, () ->
                boundBatch.store(owner, source, 1, ORIGINAL, 1, 1, List.of()));
        for (long amount : List.of(-1234L, -4432L)) {
            var batch = List.of(singleRecordBatch(UUID.randomUUID(), -1234L).getFirst(),
                    singleRecordBatch(TRANSACTION, amount).getFirst());
            assertThrows(SyntheticLoopbackFlow.FlowException.class, () ->
                    boundBatch.storePersonal(owner, source, 1, returned, 1, 1, renewed, Instant.now().plusSeconds(60), batch));
        }
        assertEquals(1, capturedAmounts(source).size());
        assertTrue(reviews.findOpen(owner).isEmpty());
        assertEquals(1L, jdbc.queryForObject("SELECT item_generation FROM synthetic_capture_provenance "
                + "WHERE owner_id = ? AND capture_id = ?", Long.class, owner, capture));
        var fresh = singleRecordBatch(UUID.randomUUID(), -900L);
        var result = boundBatch.storePersonal(owner, source, 1, returned, 1, 1, renewed, Instant.now().plusSeconds(60), fresh);
        assertEquals(1, result.created());
        assertEquals(1, boundBatch.storePersonal(owner, source, 1, returned, 1, 1,
                renewed, Instant.now().plusSeconds(60), fresh).repeated());
        var newCapture = result.createdIds().getFirst();
        assertEquals(3L, jdbc.queryForObject("SELECT item_generation FROM synthetic_capture_provenance "
                + "WHERE owner_id = ? AND capture_id = ?", Long.class, owner, newCapture));
        assertFalse(decisions.reject(owner, source, ORIGINAL, newCapture, 0));
        assertTrue(decisions.reject(owner, source, returned, newCapture, 0));
    }

    @Test
    void oldManualLinkCanBeUndoneWithoutClaimingTheNewOrigin() {
        activatePersonalEvidence();
        UUID capture = runPersonalFlow().createdIds().getFirst(), manual = createManual();
        assertTrue(decisions.link(owner, source, ORIGINAL, capture, selected(manual), 0));
        var returned = returnAndReview();
        assertFalse(decisions.unlink(owner, source, ORIGINAL, capture, 1));
        assertFalse(decisions.unlink(owner, source, returned, capture, 0));
        assertTrue(decisions.unlink(owner, source, returned, capture, 1));
        assertFalse(decisions.unlink(owner, source, returned, capture, 1));
        assertFalse(decisions.link(owner, source, returned, capture, selected(manual), 2));
        assertFalse(reconciliation.link(owner, UUID.randomUUID(), capture, manual));
        assertFalse(decisions.reject(owner, source, returned, capture, 2));
        assertEquals(2L, decisions.rejectionState(owner, source, returned, capture).orElseThrow().revision());
        assertEquals(1L, jdbc.queryForObject("SELECT item_generation FROM synthetic_capture_provenance "
                + "WHERE owner_id = ? AND capture_id = ?", Long.class, owner, capture));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM manual_transactions WHERE owner_id = ? AND deleted_at IS NULL",
                Integer.class, owner));
    }

    @Test
    void oldRejectionCanOnlyBeReversedWithTheCurrentBindingAndDecisionRevision() {
        activatePersonalEvidence();
        UUID capture = runPersonalFlow().createdIds().getFirst();
        assertTrue(decisions.reject(owner, source, ORIGINAL, capture, 0));
        var returned = returnAndReview();
        assertTrue(decisions.rejectionState(owner, source, ORIGINAL, capture).isEmpty());
        assertFalse(decisions.reopen(owner, source, ORIGINAL, capture, 1));
        assertFalse(decisions.reopen(owner, source, returned, capture, 0));
        assertTrue(decisions.reopen(owner, source, returned, capture, 1));
        assertFalse(decisions.reject(owner, source, returned, capture, 2));
    }

    @Test
    void sandboxIdentitiesStaySeparateAfterReviewAndCannotBeClaimedByPersonalReader() {
        var capture = runFlow().createdIds().getFirst();
        activatePersonalEvidence();
        assertThrows(SyntheticLoopbackFlow.FlowException.class, this::runPersonalFlow);
        assertFalse(decisions.reject(owner, source, ORIGINAL, capture, 0));
        assertFalse(decisions.link(owner, source, ORIGINAL, capture, selected(createManual()), 0));
        assertTrue(decisions.rejectionState(owner, source, ORIGINAL, capture).isEmpty());
        var returned = returnAndReview();
        assertThrows(SyntheticLoopbackFlow.FlowException.class, this::runFlow);
        changed.set(true);
        assertThrows(SyntheticLoopbackFlow.FlowException.class, this::runFlow);
        assertEquals(1, capturedAmounts(source).size());
        assertTrue(reviews.findOpen(owner).isEmpty());
        assertEquals(1, boundBatch.store(owner, source, 1, returned, 1, 1,
                singleRecordBatch(UUID.randomUUID(), -987L)).created());
    }

    @Test
    void unknownLegacyGenerationIsNotAssignedEvenAfterReview() {
        activatePersonalEvidence();
        var capture = runPersonalFlow().createdIds().getFirst();
        assertTrue(decisions.reject(owner, source, ORIGINAL, capture, 0));
        jdbc.update("UPDATE synthetic_capture_provenance SET item_generation = NULL, reader = NULL, source_id = NULL "
                + "WHERE owner_id = ? AND capture_id = ?", owner, capture);
        // Same legacy shape asserted by MigrationTest after a V32 upgrade.
        jdbc.update("UPDATE synthetic_binding_history SET prior_history_unknown = TRUE WHERE owner_id = ? AND source_id = ?",
                owner, source);
        assertEquals(2, jdbc.update("UPDATE synthetic_personal_evidence SET item_generation = NULL "
                + "WHERE owner_id = ? AND source_id = ?", owner, source));
        assertThrows(SyntheticLoopbackFlow.FlowException.class, () -> bindings.readable(owner, source));
        assertTrue(bindings.review(owner, source, 1, ORIGINAL));
        assertFalse(bindings.review(owner, source, 1, ORIGINAL));
        assertEquals(ORIGINAL, bindings.readable(owner, source));
        var first = bindings.history(owner, source, 1).orElseThrow();
        assertTrue(first.priorHistoryUnknown());
        assertTrue(first.reviewedAt().isPresent());
        assertThrows(SyntheticLoopbackFlow.FlowException.class, () -> personalEvidence.current(owner, source));
        personalEvidence.set(owner, source, ORIGINAL, "BANK", true, Instant.now().plusSeconds(3600));
        assertThrows(SyntheticLoopbackFlow.FlowException.class, () -> personalEvidence.current(owner, source));
        personalEvidence.set(owner, source, ORIGINAL, "PROVIDER", true, Instant.now().plusSeconds(3600));
        assertEquals(ORIGINAL, personalEvidence.current(owner, source).binding());
        assertTrue(decisions.reopen(owner, source, ORIGINAL, capture, 1));
        assertFalse(decisions.link(owner, source, ORIGINAL, capture, selected(createManual()), 2));
        assertFalse(decisions.reject(owner, source, ORIGINAL, capture, 2));
        assertThrows(SyntheticLoopbackFlow.FlowException.class, this::runPersonalFlow);
        changed.set(true);
        assertThrows(SyntheticLoopbackFlow.FlowException.class, this::runPersonalFlow);
        assertTrue(reviews.findOpen(owner).isEmpty());
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM synthetic_capture_provenance "
                + "WHERE owner_id = ? AND capture_id = ? AND item_generation IS NULL AND reader IS NULL",
                Integer.class, owner, capture));
    }

    @Test
    void pendingReviewDeniesBoundReadsBatchesAndEvidenceRenewal() {
        returnToOriginalItem();
        var returned = bindings.current(owner, source);
        assertThrows(SyntheticLoopbackFlow.FlowException.class, this::runFlow);
        assertThrows(SyntheticLoopbackFlow.FlowException.class, () -> activatePersonalEvidence(returned));
        assertThrows(SyntheticLoopbackFlow.FlowException.class, () ->
                boundBatch.store(owner, source, 1, returned, 1, 1, List.of()));
        personalEvidence.set(owner, source, returned, "BANK", false, Instant.now().plusSeconds(3600));
        assertTrue(bindings.review(owner, source, 1, returned));
        assertThrows(SyntheticLoopbackFlow.FlowException.class, this::runPersonalFlow);
        assertEquals(0, requests.get());
        assertEquals(1, runFlow().created());
    }

    @Test
    void provenanceCannotNameAnotherSourceOrMismatchedGeneration() {
        var otherSource = createBoundSource(UUID.randomUUID());
        var capture = runFlow().createdIds().getFirst();
        assertThrows(org.springframework.dao.DataAccessException.class, () -> jdbc.update(
                "UPDATE synthetic_capture_provenance SET source_id = ? WHERE owner_id = ? AND capture_id = ?", otherSource, owner, capture));
        assertThrows(org.springframework.dao.DataAccessException.class, () -> jdbc.update(
                "UPDATE synthetic_capture_provenance SET item_generation = 2 WHERE owner_id = ? AND capture_id = ?", owner, capture));
        assertThrows(org.springframework.dao.DataAccessException.class, () -> jdbc.update(
                "UPDATE synthetic_capture_provenance SET reader = NULL WHERE owner_id = ? AND capture_id = ?", owner, capture));
        assertThrows(org.springframework.dao.DataAccessException.class, () -> jdbc.update(
                "UPDATE synthetic_capture_provenance SET reader = 'other' WHERE owner_id = ? AND capture_id = ?", owner, capture));
        assertEquals(1, runFlow().repeated());
    }

    @Test
    void sharedBatchSnapshotsTheInputBeforeCheckingAndPersistingIt() {
        var data = singleRecordBatch(TRANSACTION, -1234L).getFirst();
        var reads = new java.util.concurrent.atomic.AtomicInteger();
        var onlyOnce = new java.util.AbstractList<IdempotentCaptureRepository.Data>() {
            @Override public int size() { return 1; }
            @Override public IdempotentCaptureRepository.Data get(int index) {
                if (index != 0) throw new IndexOutOfBoundsException();
                if (reads.incrementAndGet() > 1) throw new AssertionError("The caller list was read twice");
                return data;
            }
        };
        activatePersonalEvidence();
        var result = boundBatch.storePersonal(owner, source, 1, ORIGINAL, 1, 1,
                personalEvidence.current(owner, source), Instant.now().plusSeconds(60), onlyOnce);
        assertEquals(1, result.created());
        assertEquals(1, reads.get());
        assertEquals(List.of(-1234L), capturedAmounts(source));
    }

    private UUID createUnboundSource() {
        var unbound = UUID.randomUUID();
        jdbc.update("INSERT INTO reconciliation_sources (id, owner_id) VALUES (?, ?)", unbound, owner);
        assertTrue(consent.activate(owner, unbound, 0, Instant.now().plusSeconds(3600)));
        return unbound;
    }

    @Test
    void directRepositoryCannotUseAnOlderSnapshotToMissANewBinding() {
        var unbound = createUnboundSource();
        var capture = batches.ingest(owner, unbound, 1, singleRecordBatch(TRANSACTION, -1234L)).createdIds().getFirst();
        var manual = createManual();
        var snapshot = new org.springframework.transaction.support.TransactionTemplate(transactionManager);
        snapshot.setIsolationLevel(org.springframework.transaction.TransactionDefinition.ISOLATION_REPEATABLE_READ);
        var binding = new org.springframework.transaction.support.TransactionTemplate(transactionManager);
        binding.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        snapshot.executeWithoutResult(status -> {
            assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM synthetic_source_bindings WHERE owner_id = ? "
                    + "AND source_id = ?", Integer.class, owner, unbound));
            binding.executeWithoutResult(inner -> assertTrue(flow.bind(owner, unbound, 1, UUID.randomUUID())));
            assertFalse(reconciliation.link(owner, UUID.randomUUID(), capture, manual));
        });
        assertFalse(reconciliation.link(owner, UUID.randomUUID(), capture, manual));
    }

    @Test
    void unlinkChecksBothPartsOfTheObservedLinkForTheSameOwnerAndCapture() {
        var unbound = createUnboundSource();
        var result = batches.ingest(owner, unbound, 1, singleRecordBatch(TRANSACTION, -1234L));
        var capture = result.createdIds().getFirst();
        UUID manual = createManual(), id = UUID.randomUUID();
        assertTrue(reconciliation.link(owner, id, capture, manual));
        var observed = reconciliation.activeLink(owner, capture).orElseThrow();
        assertEquals(id, observed.id());
        assertEquals(manual, observed.manualId());
        assertFalse(reconciliation.unlinkIfUnchanged(owner, capture, null));
        assertFalse(reconciliation.unlinkIfUnchanged(owner, UUID.randomUUID(), observed));
        assertFalse(reconciliation.unlinkIfUnchanged("another-owner", capture, observed));
        assertFalse(reconciliation.unlinkIfUnchanged(owner, capture,
                new br.com.acompanhamento.ledger.ReconciliationRepository.ActiveLink(id, createManual())));
        assertFalse(reconciliation.unlinkIfUnchanged(owner, capture,
                new br.com.acompanhamento.ledger.ReconciliationRepository.ActiveLink(UUID.randomUUID(), manual)));
        assertEquals(observed, reconciliation.activeLink(owner, capture).orElseThrow());
        assertTrue(reconciliation.unlinkIfUnchanged(owner, capture, observed));
        assertFalse(reconciliation.unlinkIfUnchanged(owner, capture, observed));
        assertTrue(reconciliation.activeLink(owner, capture).isEmpty());
        assertEquals("Result[redacted]", result.toString());
    }

    @Test
    void directRepositoryRequiresFreshSnapshotsOnUnlinkEvenForUnboundCaptures() {
        var unbound = createUnboundSource();
        var capture = batches.ingest(owner, unbound, 1, singleRecordBatch(TRANSACTION, -1234L)).createdIds().getFirst();
        assertTrue(reconciliation.link(owner, UUID.randomUUID(), capture, createManual()));
        var snapshot = new org.springframework.transaction.support.TransactionTemplate(transactionManager);
        snapshot.setIsolationLevel(org.springframework.transaction.TransactionDefinition.ISOLATION_REPEATABLE_READ);
        snapshot.executeWithoutResult(status -> assertFalse(reconciliation.unlink(owner, capture)));
        assertTrue(reconciliation.unlink(owner, capture));
    }

    @Test
    void directRepositoryCannotTreatUnboundLegacyProvenanceAsAGenericCapture() {
        var unbound = createUnboundSource();
        var capture = batches.ingest(owner, unbound, 1, singleRecordBatch(TRANSACTION, -1234L)).createdIds().getFirst();
        var manual = createManual();
        jdbc.update("INSERT INTO synthetic_capture_provenance (owner_id, capture_id, item_id) VALUES (?, ?, ?)",
                owner, capture, UUID.randomUUID());
        assertFalse(reconciliation.link(owner, UUID.randomUUID(), capture, manual));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM reconciliation_links WHERE owner_id = ?", Integer.class, owner));
    }

    @Test
    void directRepositoryWaitsForTheFirstBindingBeforeLinkingAGenericCapture() throws Exception {
        var unbound = createUnboundSource();
        var capture = batches.ingest(owner, unbound, 1, singleRecordBatch(TRANSACTION, -1234L)).createdIds().getFirst();
        var manual = createManual();
        try (var pool = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            var pending = new org.springframework.transaction.support.TransactionTemplate(transactionManager).execute(status -> {
                assertTrue(flow.bind(owner, unbound, 1, UUID.randomUUID()));
                var link = pool.submit(() -> reconciliation.link(owner, UUID.randomUUID(), capture, manual));
                awaitCompetingLock(link);
                return link;
            });
            assertFalse(pending.get(10, TimeUnit.SECONDS));
        }
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM reconciliation_links WHERE owner_id = ?", Integer.class, owner));
    }

    @Test
    void genericBatchCannotUseAnOlderSnapshotToMissANewBinding() {
        var unbound = createUnboundSource();
        var snapshot = new org.springframework.transaction.support.TransactionTemplate(transactionManager);
        snapshot.setIsolationLevel(org.springframework.transaction.TransactionDefinition.ISOLATION_REPEATABLE_READ);
        var binding = new org.springframework.transaction.support.TransactionTemplate(transactionManager);
        binding.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        var item = UUID.randomUUID();
        assertThrows(SyntheticBatchService.BatchException.class, () -> snapshot.executeWithoutResult(status -> {
            assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM synthetic_source_bindings WHERE owner_id = ? "
                    + "AND source_id = ?", Integer.class, owner, unbound));
            binding.executeWithoutResult(inner -> assertTrue(flow.bind(owner, unbound, 1, item)));
            batches.ingest(owner, unbound, 1, singleRecordBatch(TRANSACTION, -1234L));
        }));
        assertEquals(new SyntheticBindings.Binding(item, 1), bindings.current(owner, unbound));
        assertTrue(capturedAmounts(unbound).isEmpty());
    }

    @Test
    void oldSnapshotCannotIgnoreARevokedPersonalAuthorization() {
        activatePersonalEvidence();
        var snapshot = new org.springframework.transaction.support.TransactionTemplate(transactionManager);
        snapshot.setIsolationLevel(org.springframework.transaction.TransactionDefinition.ISOLATION_REPEATABLE_READ);
        var update = new org.springframework.transaction.support.TransactionTemplate(transactionManager);
        update.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        assertThrows(SyntheticLoopbackFlow.FlowException.class, () -> snapshot.executeWithoutResult(status -> {
            var revisions = personalEvidence.current(owner, source);
            update.executeWithoutResult(inner ->
                    personalEvidence.set(owner, source, ORIGINAL, "BANK", false, Instant.now().plusSeconds(3600)));
            boundBatch.storePersonal(owner, source, 1, ORIGINAL, 1, 1, revisions,
                    Instant.now().plusSeconds(60), singleRecordBatch(TRANSACTION, -1234L));
        }));
        assertThrows(SyntheticLoopbackFlow.FlowException.class, () -> personalEvidence.current(owner, source));
        assertTrue(capturedAmounts(source).isEmpty());
    }

    @Test
    void staleSnapshotCannotLinkACaptureAfterNewConflict() {
        activatePersonalEvidence();
        UUID capture = runPersonalFlow().createdIds().getFirst(), manual = createManual();
        var snapshot = new org.springframework.transaction.support.TransactionTemplate(transactionManager);
        snapshot.setIsolationLevel(org.springframework.transaction.TransactionDefinition.ISOLATION_REPEATABLE_READ);
        var update = new org.springframework.transaction.support.TransactionTemplate(transactionManager);
        update.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        snapshot.executeWithoutResult(status -> {
            var revisions = personalEvidence.current(owner, source);
            update.executeWithoutResult(inner -> assertEquals(1,
                    boundBatch.storePersonal(owner, source, 1, ORIGINAL, 1, 1, revisions,
                            Instant.now().plusSeconds(60), singleRecordBatch(TRANSACTION, -999L)).conflicts()));
            assertFalse(decisions.link(owner, source, ORIGINAL, capture, selected(manual), 0));
        });
        assertEquals(1, reviews.findOpen(owner).size());
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM reconciliation_links WHERE owner_id = ?", Integer.class, owner));
    }

    @Test
    void genericBatchRechecksBindingAfterWaitingAtDefaultIsolation() throws Exception {
        var unbound = createUnboundSource();
        try (var pool = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            var losing = new org.springframework.transaction.support.TransactionTemplate(transactionManager).execute(status -> {
                assertTrue(flow.bind(owner, unbound, 1, UUID.randomUUID()));
                var pending = pool.submit(() -> {
                    authenticate();
                    try { return batches.ingest(owner, unbound, 1, singleRecordBatch(TRANSACTION, -1234L)); }
                    finally { org.springframework.security.core.context.SecurityContextHolder.clearContext(); }
                });
                awaitCompetingLock(pending);
                return pending;
            });
            var failure = assertThrows(java.util.concurrent.ExecutionException.class, () -> losing.get(10, TimeUnit.SECONDS));
            assertInstanceOf(SyntheticBatchService.BatchException.class, failure.getCause());
        }
        assertTrue(capturedAmounts(unbound).isEmpty());
    }

    private void changeItemDirectly(UUID item) {
        assertEquals(1, jdbc.update("UPDATE synthetic_source_bindings SET item_id = ? WHERE owner_id = ? AND source_id = ?",
                item, owner, source));
    }

    private void returnToOriginalItem() {
        changeItemDirectly(UUID.randomUUID());
        changeItemDirectly(ITEM);
    }

    @Test
    void oldEvidenceDoesNotBecomeValidOnReturnToOriginalItem() {
        activatePersonalEvidence();
        returnAndReview();
        assertThrows(SyntheticLoopbackFlow.FlowException.class, this::runPersonalFlow);
        assertEquals(0, requests.get());
        assertTrue(capturedAmounts(source).isEmpty());
    }

    @Test
    void personalReadCannotFinishAcrossRoundTripItemChange() throws Exception {
        personalReadInterruptedBy(() -> activatePersonalEvidence(returnAndReview()));
    }

    @Test
    void sandboxReadCannotFinishAcrossRoundTripItemChange() throws Exception {
        pauseItem.set(true);
        try (var pool = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            try {
                var pending = pool.submit(() -> {
                    authenticate();
                    try { return runFlow(); }
                    finally { org.springframework.security.core.context.SecurityContextHolder.clearContext(); }
                });
                awaitItemRequest(pending);
                returnAndReview();
                releaseItem.countDown();
                var failure = assertThrows(java.util.concurrent.ExecutionException.class, () -> pending.get(10, TimeUnit.SECONDS));
                assertInstanceOf(SyntheticLoopbackFlow.FlowException.class, failure.getCause());
                assertEquals(2, requests.get());
                assertTrue(capturedAmounts(source).isEmpty());
            } finally { releaseItem.countDown(); }
        }
    }

    @Test
    void oldDecisionCannotBeAppliedAfterReturnToOriginalItem() {
        activatePersonalEvidence();
        UUID capture = runPersonalFlow().createdIds().getFirst();
        var returned = returnAndReview();
        assertFalse(decisions.reject(owner, source, ORIGINAL, capture, 0));
        assertFalse(decisions.reject(owner, source, returned, capture, 0));
    }

    @Test
    void missingProvenanceCanNeverBeReportedAsAnIdenticalRepeatOrConflict() {
        UUID capture = runFlow().createdIds().getFirst();
        jdbc.update("DELETE FROM synthetic_capture_provenance WHERE owner_id = ? AND capture_id = ?", owner, capture);
        assertThrows(SyntheticLoopbackFlow.FlowException.class, this::runFlow);
        changed.set(true);
        assertThrows(SyntheticLoopbackFlow.FlowException.class, this::runFlow);
        assertTrue(reviews.findOpen(owner).isEmpty());
    }

    private void activatePersonalEvidence() {
        activatePersonalEvidence(ORIGINAL);
    }

    private void activatePersonalEvidence(SyntheticBindings.Binding binding) {
        personalEvidence.set(owner, source, binding, "PROVIDER", true, Instant.now().plusSeconds(3600));
        personalEvidence.set(owner, source, binding, "BANK", true, Instant.now().plusSeconds(3600));
    }

    private void awaitItemRequest(java.util.concurrent.Future<?> pending) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (!itemRequested.await(20, TimeUnit.MILLISECONDS)) {
            if (pending.isDone()) fail("The reader stopped before requesting its item");
            if (System.nanoTime() >= deadline) fail("The reader did not request its item in time");
        }
    }

    private void personalReadInterruptedBy(Runnable change) throws Exception {
        activatePersonalEvidence();
        pauseItem.set(true);
        try (var pool = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            try {
                var pending = pool.submit(() -> {
                    org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
                            org.springframework.security.authentication.UsernamePasswordAuthenticationToken.authenticated(owner, null, List.of()));
                    try { return runPersonalFlow(); } finally { org.springframework.security.core.context.SecurityContextHolder.clearContext(); }
                });
                awaitItemRequest(pending);
                change.run();
                releaseItem.countDown();
                var failure = assertThrows(java.util.concurrent.ExecutionException.class, () -> pending.get(10, TimeUnit.SECONDS));
                assertInstanceOf(SyntheticLoopbackFlow.FlowException.class, failure.getCause());
                assertEquals(2, requests.get(), "No page may be requested after authorization changes");
                assertTrue(capturedAmounts(source).isEmpty());
            } finally { releaseItem.countDown(); }
        }
    }

    private SyntheticBatchService.Result runPersonalFlow() {
        return personalFlow.read(owner, source, 1, 1, key,
                URI.create("http://127.0.0.1:" + server.getAddress().getPort()));
    }

    @Test
    void syntheticLoopbackReadCanBeReplayedAndConflictsRemainReviewable() {
        var stored = runFlow();
        assertEquals(SyntheticBatchService.Status.STORED_UNVERIFIED, stored.status());
        assertEquals(1, stored.created());
        assertEquals(1, runFlow().repeated());
        changed.set(true);
        assertEquals(SyntheticBatchService.Status.REVIEW_REQUIRED, runFlow().status());
        assertEquals(1, reviews.findOpen(owner).size());
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM reconciliation_captures WHERE owner_id = ? AND source_id = ?", Integer.class, owner, source));
        assertEquals("UNKNOWN", jdbc.queryForObject("SELECT capture_state FROM reconciliation_captures WHERE owner_id = ? AND source_id = ?", String.class, owner, source));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM manual_transactions WHERE owner_id = ?", Integer.class, owner));
    }

    @Test
    void providerFailureAfterAccountResponseDoesNotWritePartialData() {
        failTransactions.set(true);
        assertThrows(PluggySandboxClient.PluggyException.class, this::runFlow);
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM reconciliation_captures WHERE owner_id = ? AND source_id = ?", Integer.class, owner, source));
    }

    @Test
    void revocationDuringLoopbackReadPreventsLaterBatchWrite() throws Exception {
        pauseItem.set(true);
        try (var pool = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            try {
                var pending = pool.submit(() -> {
                    org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
                            org.springframework.security.authentication.UsernamePasswordAuthenticationToken.authenticated(owner, null, List.of()));
                    try { return runFlow(); } finally { org.springframework.security.core.context.SecurityContextHolder.clearContext(); }
                });
                awaitItemRequest(pending);
                assertTrue(consent.revoke(owner, source));
                releaseItem.countDown();
                var failure = assertThrows(java.util.concurrent.ExecutionException.class, () -> pending.get(10, TimeUnit.SECONDS));
                assertInstanceOf(SyntheticLoopbackFlow.FlowException.class, failure.getCause());
                assertEquals(2, requests.get(), "No page may be requested after authorization changes");
                assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM reconciliation_captures WHERE owner_id = ? AND source_id = ?", Integer.class, owner, source));
            } finally {
                releaseItem.countDown();
            }
        }
    }

    @Test
    void disablingCredentialDuringReadPreventsBatchWrite() throws Exception {
        pauseItem.set(true);
        try (var pool = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            try {
                var pending = pool.submit(() -> {
                    org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
                            org.springframework.security.authentication.UsernamePasswordAuthenticationToken.authenticated(owner, null, List.of()));
                    try { return runFlow(); } finally { org.springframework.security.core.context.SecurityContextHolder.clearContext(); }
                });
                awaitItemRequest(pending);
                assertTrue(vault.disable(owner, source, 1));
                releaseItem.countDown();
                var failure = assertThrows(java.util.concurrent.ExecutionException.class, () -> pending.get(10, TimeUnit.SECONDS));
                assertInstanceOf(SyntheticLoopbackFlow.FlowException.class, failure.getCause());
                assertEquals(2, requests.get(), "No page may be requested after authorization changes");
                assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM reconciliation_captures WHERE owner_id = ? AND source_id = ?", Integer.class, owner, source));
            } finally { releaseItem.countDown(); }
        }
    }

    @Test
    void bindingIsImmutableAndAuthenticationPrecedesAccess() {
        assertTrue(flow.bind(owner, source, 1, ITEM));
        assertFalse(flow.bind(owner, source, 1, UUID.randomUUID()));
        org.springframework.security.core.context.SecurityContextHolder.clearContext();
        assertThrows(SyntheticLoopbackFlow.FlowException.class, this::runFlow);
        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
                org.springframework.security.authentication.UsernamePasswordAuthenticationToken.authenticated("another-owner", null, List.of()));
        assertThrows(SyntheticLoopbackFlow.FlowException.class, this::runFlow);
        assertEquals(0, requests.get());
    }

    @Test
    void nonSandboxItemCannotCreateCaptures() {
        nonSandbox.set(true);
        assertThrows(PluggySandboxClient.PluggyException.class, this::runFlow);
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM reconciliation_captures WHERE owner_id = ? AND source_id = ?", Integer.class, owner, source));
    }

    @Test
    void rotatingCredentialDuringReadPreventsBatchWrite() throws Exception {
        pauseItem.set(true);
        try (var pool = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            try {
                var pending = pool.submit(() -> {
                    org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
                            org.springframework.security.authentication.UsernamePasswordAuthenticationToken.authenticated(owner, null, List.of()));
                    try { return runFlow(); } finally { org.springframework.security.core.context.SecurityContextHolder.clearContext(); }
                });
                awaitItemRequest(pending);
                byte[] nextBytes = new byte[32];
                nextBytes[0] = 1;
                assertTrue(vault.rotate(owner, source, 1, 1, 1, key, 2, new SecretKeySpec(nextBytes, "AES")));
                releaseItem.countDown();
                var failure = assertThrows(java.util.concurrent.ExecutionException.class, () -> pending.get(10, TimeUnit.SECONDS));
                assertInstanceOf(SyntheticLoopbackFlow.FlowException.class, failure.getCause());
                assertEquals(2, requests.get(), "No page may be requested after authorization changes");
                assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM reconciliation_captures WHERE owner_id = ? AND source_id = ?", Integer.class, owner, source));
            } finally { releaseItem.countDown(); }
        }
    }

    @Test
    void batchRejectsDisabledCredentialEvenWhenRevisionMatches() {
        assertEquals(1, jdbc.update("UPDATE credential_envelopes SET disabled_at = now(), disabled_consent_revision = 1 WHERE owner_id = ? AND source_id = ?", owner, source));
        assertThrows(SyntheticLoopbackFlow.FlowException.class,
                () -> boundBatch.store(owner, source, 1, ORIGINAL, 1, 1, List.of()));
    }

    @Test
    void batchRejectsChangedCredentialRevisionEvenWhenActiveAndVersionMatches() {
        assertEquals(1, jdbc.update("UPDATE credential_envelopes SET revision = revision + 1 WHERE owner_id = ? AND source_id = ?", owner, source));
        assertThrows(SyntheticLoopbackFlow.FlowException.class,
                () -> boundBatch.store(owner, source, 1, ORIGINAL, 1, 1, List.of()));
    }

    @Test
    void batchRejectsItemNotBoundToSource() {
        assertThrows(SyntheticLoopbackFlow.FlowException.class,
                () -> boundBatch.store(owner, source, 1, new SyntheticBindings.Binding(UUID.randomUUID(), 1), 1, 1, List.of()));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM reconciliation_captures WHERE owner_id = ? AND source_id = ?", Integer.class, owner, source));
    }

    @Test
    void onlyTheBoundItemCanStoreTheSamePopulatedBatch() {
        var records = singleRecordBatch(TRANSACTION, -1234L);

        assertThrows(SyntheticLoopbackFlow.FlowException.class,
                () -> boundBatch.store(owner, source, 1, new SyntheticBindings.Binding(UUID.randomUUID(), 1), 1, 1, records));
        assertTrue(capturedAmounts(source).isEmpty());

        var accepted = boundBatch.store(owner, source, 1, ORIGINAL, 1, 1, records);
        assertEquals(1, accepted.created());
        assertEquals(List.of(-1234L), capturedAmounts(source));
    }

    @Test
    void itemBoundToAnotherSourceOfTheSameOwnerCannotWriteHere() {
        UUID secondItem = UUID.randomUUID();
        UUID secondSource = createBoundSource(secondItem);
        var firstBatch = singleRecordBatch(TRANSACTION, -1234L);
        var secondBatch = singleRecordBatch(UUID.randomUUID(), -5678L);

        assertEquals(1, boundBatch.store(owner, source, 1, ORIGINAL, 1, 1, firstBatch).created());
        assertThrows(SyntheticLoopbackFlow.FlowException.class,
                () -> boundBatch.store(owner, source, 1, new SyntheticBindings.Binding(secondItem, 1), 1, 1, secondBatch));
        assertEquals(List.of(-1234L), capturedAmounts(source));
        assertTrue(capturedAmounts(secondSource).isEmpty());

        assertEquals(1, boundBatch.store(owner, secondSource, 1, new SyntheticBindings.Binding(secondItem, 1), 1, 1, secondBatch).created());
        assertEquals(List.of(-1234L), capturedAmounts(source));
        assertEquals(List.of(-5678L), capturedAmounts(secondSource));
    }

    @Test
    void externalTransactionAndNonLiteralEndpointAreRejectedBeforeNetwork() {
        var tx = new org.springframework.transaction.support.TransactionTemplate(transactionManager);
        assertThrows(SyntheticLoopbackFlow.FlowException.class, () -> tx.execute(status -> runFlow()));
        assertThrows(SyntheticLoopbackFlow.FlowException.class, () -> flow.read(owner, source, 1, 1, key,
                URI.create("http://localhost:" + server.getAddress().getPort()), "synthetic-id"));
        assertEquals(0, requests.get());
    }

    @Test
    void disabledCredentialAndForeignSourcePreventFetch() {
        assertTrue(vault.disable(owner, source, 1));
        assertThrows(SyntheticLoopbackFlow.FlowException.class, this::runFlow);
        assertThrows(SyntheticLoopbackFlow.FlowException.class, () -> flow.read(owner, UUID.randomUUID(), 1, 1, key,
                URI.create("http://127.0.0.1:" + server.getAddress().getPort()), "synthetic-id"));
    }

    private static SyntheticReconciliation.ManualSelection selected(UUID manual) {
        return new SyntheticReconciliation.ManualSelection(manual, 0);
    }

    private UUID createBoundSource(UUID item) {
        UUID sourceId = UUID.randomUUID();
        jdbc.update("INSERT INTO reconciliation_sources (id, owner_id) VALUES (?, ?)", sourceId, owner);
        assertTrue(consent.activate(owner, sourceId, 0, Instant.now().plusSeconds(3600)));
        assertTrue(vault.create(owner, sourceId, 1, 1, key, "synthetic-secret".getBytes(StandardCharsets.UTF_8)));
        assertTrue(flow.bind(owner, sourceId, 1, item));
        return sourceId;
    }

    private static List<IdempotentCaptureRepository.Data> singleRecordBatch(UUID recordId, long amountMinor) {
        return List.of(new IdempotentCaptureRepository.Data(ACCOUNT.toString(), recordId.toString(),
                amountMinor, "BRL", null, IdempotentCaptureRepository.State.UNKNOWN));
    }

    private List<Long> capturedAmounts(UUID sourceId) {
        return jdbc.queryForList("SELECT amount_minor FROM reconciliation_captures WHERE owner_id = ? AND source_id = ?",
                Long.class, owner, sourceId);
    }

    private SyntheticBatchService.Result runFlow() {
        return flow.read(owner, source, 1, 1, key,
                URI.create("http://127.0.0.1:" + server.getAddress().getPort()), "synthetic-id");
    }

    private void handle(HttpExchange exchange) throws IOException {
        requests.incrementAndGet();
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
            body = "{\"id\":\"" + ITEM + "\",\"connector\":{\"isSandbox\":" + !nonSandbox.get() + "},\"status\":\"UPDATED\",\"executionStatus\":\"SUCCESS\",\"lastUpdatedAt\":\"2026-12-01T12:00:00Z\",\"consentExpiresAt\":\"" + Instant.now().plusSeconds(3600) + "\"}";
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
