package br.com.acompanhamento.integration.pluggy;

import static br.com.acompanhamento.integration.pluggy.SyntheticDecisionReceipts.Action.*;
import static br.com.acompanhamento.integration.pluggy.SyntheticDecisionReceipts.Outcome.*;
import static java.util.UUID.randomUUID;
import static org.junit.jupiter.api.Assertions.*;

import br.com.acompanhamento.domain.Transaction;
import br.com.acompanhamento.integration.pluggy.SyntheticDecisionReceipts.Action;
import br.com.acompanhamento.integration.pluggy.SyntheticDecisionReceipts.Command;
import br.com.acompanhamento.integration.pluggy.SyntheticDecisionReceipts.Receipt;
import br.com.acompanhamento.integration.pluggy.SyntheticLoopbackFlow.FlowException;
import br.com.acompanhamento.integration.pluggy.SyntheticReconciliation.ManualSelection;
import br.com.acompanhamento.ledger.LedgerRepository;
import br.com.acompanhamento.ledger.ReconciliationRepository;
import java.sql.Connection;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest(properties = {"APP_USERNAME=test-owner", "APP_PASSWORD=test-only-password"})
@ActiveProfiles("synthetic-integration")
class SyntheticDecisionReceiptTest {
    private static final String SCHEMA = "receipts_" + randomUUID().toString().replace("-", "");
    private final String owner = "synthetic-" + randomUUID();
    private final UUID source = randomUUID(), item = randomUUID(), capture = randomUUID(), manual = randomUUID();
    private final UUID operation = randomUUID();
    @Autowired SyntheticDecisionReceipts receipts;
    @Autowired JdbcTemplate jdbc;
    @Autowired LedgerRepository ledger;
    @Autowired PlatformTransactionManager manager;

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

    private static void signIn(String principal) {
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(principal, null, List.of()));
    }

    @BeforeEach
    void setUp() {
        signIn(owner);
        jdbc.update("INSERT INTO reconciliation_sources (id, owner_id) VALUES (?, ?)", source, owner);
        jdbc.update("INSERT INTO synthetic_source_bindings (owner_id, source_id, item_id) VALUES (?, ?, ?)", owner, source, item);
        jdbc.update("INSERT INTO reconciliation_captures (id, owner_id, source_id) VALUES (?, ?, ?)", capture, owner, source);
        jdbc.update("INSERT INTO synthetic_capture_provenance (owner_id, capture_id, source_id, item_id, item_generation, reader) "
                + "VALUES (?, ?, ?, ?, 1, 'PERSONAL')", owner, capture, source, item);
        ledger.insert(manual, randomUUID(), owner, LocalDate.of(2026, 12, 1), "synthetic", 100, Transaction.Kind.EXPENSE);
    }

    @AfterEach
    void signOut() { SecurityContextHolder.clearContext(); }

    private Command command(Action action, long revision) {
        return new Command(action, source, 1, capture, action == LINK ? new ManualSelection(manual, 0) : null, revision);
    }

    private List<String> events() {
        return jdbc.queryForList("SELECT action FROM synthetic_decision_events WHERE owner_id = ? ORDER BY revision",
                String.class, owner);
    }

    private Receipt apply(UUID id, Command command) {
        var receipt = receipts.apply(owner, id, command);
        assertEquals(new Receipt(id, APPLIED, command.action(), capture, command.expectedRevision() + 1), receipt);
        assertEquals(receipt, receipts.find(owner, id).orElseThrow());
        return receipt;
    }

    @Test
    void lostLinkResponseCanBeRecoveredAfterUnlinkRelinkAndManualDeletion() {
        var link = command(LINK, 0);
        assertTrue(receipts.find(owner, operation).isEmpty());
        var first = apply(operation, link);
        UUID unlinkId = randomUUID();
        var undo = command(UNLINK, 1);
        var second = apply(unlinkId, undo);
        apply(randomUUID(), command(LINK, 2));
        assertEquals(second, receipts.apply(owner, unlinkId, undo));
        assertTrue(ledger.delete(manual, owner));
        assertEquals(first, receipts.apply(owner, operation, link));
        assertEquals(first, receipts.find(owner, operation).orElseThrow());
        assertEquals(List.of("LINK", "UNLINK", "LINK", "UNLINK_DELETED"), events());
    }

    @Test
    void lostRejectionSurvivesAnItemRoundTripAndAnUndoAgainstTheCurrentGeneration() {
        var reject = command(REJECT, 0);
        var first = apply(operation, reject);
        for (UUID replacement : List.of(randomUUID(), item)) {
            jdbc.update("UPDATE synthetic_source_bindings SET item_id = ? WHERE owner_id = ?", replacement, owner);
        }
        assertEquals(DECLINED, receipts.apply(owner, randomUUID(), command(REOPEN, 1)).outcome());
        var reopen = new Command(REOPEN, source, 3, capture, null, 1);
        UUID reopenId = randomUUID();
        var undo = apply(reopenId, reopen);
        assertEquals(first, receipts.apply(owner, operation, reject));
        assertEquals(undo, receipts.apply(owner, reopenId, reopen));
        assertEquals(DECLINED, receipts.apply(owner, randomUUID(), new Command(REJECT, source, 3, capture, null, 2)).outcome());
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM synthetic_capture_rejections WHERE owner_id = ?", Integer.class, owner));
        assertEquals(List.of("REJECT", "REOPEN"), events());
    }

    @Test
    void aPreviouslyDeclinedRequestCannotBecomeValidAfterOtherDecisions() {
        var future = command(UNLINK, 1);
        var declined = receipts.apply(owner, operation, future);
        assertEquals(new Receipt(operation, DECLINED, null, null, null), declined);
        assertEquals(declined, receipts.find(owner, operation).orElseThrow());
        apply(randomUUID(), command(LINK, 0));
        assertEquals(declined, receipts.apply(owner, operation, future));
        assertEquals(declined, receipts.apply(owner, operation, command(REJECT, 1)));
        assertEquals(List.of("LINK"), events());
        apply(randomUUID(), future);
        assertEquals(List.of("LINK", "UNLINK"), events());
    }

    @Test
    void anAppliedKeyCannotAuthorizeAnotherPayload() {
        var first = apply(operation, command(LINK, 0));
        for (Command different : List.of(command(REJECT, 0), command(LINK, 1),
                new Command(LINK, source, 2, capture, new ManualSelection(manual, 0), 0),
                new Command(LINK, randomUUID(), 1, capture, new ManualSelection(manual, 0), 0),
                new Command(LINK, source, 1, randomUUID(), new ManualSelection(manual, 0), 0),
                new Command(LINK, source, 1, capture, new ManualSelection(manual, 1), 0),
                new Command(LINK, source, 1, capture, new ManualSelection(randomUUID(), 0), 0))) {
            assertThrows(FlowException.class, () -> receipts.apply(owner, operation, different));
        }
        assertEquals(first, receipts.find(owner, operation).orElseThrow());
        assertEquals(List.of("LINK"), events());
    }

    @Test
    void anotherOwnerCannotReadOrClaimTheOperationAndDeclinesStoreNoSubmittedReferences() {
        String other = "other-" + randomUUID();
        signIn(other);
        var link = command(LINK, 0);
        assertThrows(FlowException.class, () -> receipts.apply(owner, operation, link));
        assertThrows(FlowException.class, () -> receipts.find(owner, operation));
        var declined = receipts.apply(other, operation, link);
        assertEquals(DECLINED, declined.outcome());
        assertEquals(1, jdbc.queryForObject("""
                SELECT count(*) FROM synthetic_decision_receipts WHERE owner_id = ? AND operation_id = ?
                    AND source_id IS NULL AND item_generation IS NULL AND capture_id IS NULL
                    AND manual_transaction_id IS NULL AND manual_revision IS NULL AND action IS NULL AND event_revision IS NULL
                """, Integer.class, other, operation));
        signIn(owner);
        assertTrue(receipts.find(owner, operation).isEmpty());
        var receipt = apply(operation, link);
        signIn(other);
        assertEquals(declined, receipts.find(other, operation).orElseThrow());
        assertThrows(FlowException.class, () -> receipts.find(owner, operation));
        assertThrows(FlowException.class, () -> receipts.apply(owner, operation, link));
        signOut();
        assertThrows(FlowException.class, () -> receipts.find(owner, operation));
        assertThrows(FlowException.class, () -> receipts.apply(owner, operation, link));
        assertEquals("Command[redacted]", link.toString());
        assertEquals("Receipt[redacted]", receipt.toString());
    }

    @Test
    void aBlankPrincipalCannotLookUpOrRecordAReceipt() {
        String blank = "   ";
        signIn(blank);
        assertAll(
                () -> assertThrows(FlowException.class, () -> receipts.find(blank, operation)),
                () -> assertThrows(FlowException.class, () -> receipts.apply(blank, operation, command(REJECT, 0))));
        assertTrue(events().isEmpty());
    }

    @Test
    void validatesAllCommandFieldsAndDoesNotConsumeKeysOnMalformedInput() {
        assertThrows(FlowException.class, () -> new Command(null, source, 1, capture, null, 0));
        assertThrows(FlowException.class, () -> new Command(REJECT, null, 1, capture, null, 0));
        assertThrows(FlowException.class, () -> new Command(REJECT, source, 0, capture, null, 0));
        assertThrows(FlowException.class, () -> new Command(REJECT, source, 1, null, null, 0));
        assertThrows(FlowException.class, () -> new Command(REJECT, source, 1, capture, new ManualSelection(manual, 0), 0));
        assertThrows(FlowException.class, () -> new Command(LINK, source, 1, capture, null, 0));
        assertThrows(FlowException.class, () -> new ManualSelection(null, 0));
        assertThrows(FlowException.class, () -> new ManualSelection(manual, -1));
        assertEquals("ManualSelection[redacted]", new ManualSelection(manual, 1).toString());
        assertThrows(FlowException.class, () -> command(REJECT, -1));
        assertThrows(FlowException.class, () -> command(REJECT, Long.MAX_VALUE));
        assertThrows(FlowException.class, () -> receipts.apply(owner, operation, null));
        assertThrows(FlowException.class, () -> receipts.apply(owner, null, command(REJECT, 0)));
        assertThrows(FlowException.class, () -> receipts.find(owner, null));
        assertTrue(receipts.find(owner, operation).isEmpty());
        assertTrue(events().isEmpty());
    }

    @Test
    void recoversTheLastRepresentableRevisionWithoutWrapping() {
        jdbc.update("UPDATE synthetic_capture_provenance SET decision_revision = ? WHERE owner_id = ?", Long.MAX_VALUE - 1, owner);
        var reject = command(REJECT, Long.MAX_VALUE - 1);
        var receipt = apply(operation, reject);
        assertEquals(Long.MAX_VALUE, receipt.revision());
        assertEquals(receipt, receipts.apply(owner, operation, reject));
        assertEquals(List.of("REJECT"), events());
    }

    @Test
    void changingTheSelectedManualBeforeLinkingDeclinesTheOldChoice() {
        var selected = command(LINK, 0);
        assertTrue(ledger.update(manual, owner, 0, LocalDate.of(2026, 12, 2), "synthetic edited", 202, Transaction.Kind.INCOME));
        assertEquals(DECLINED, receipts.apply(owner, operation, selected).outcome());
        var current = new Command(LINK, source, 1, capture, new ManualSelection(manual, 1), 0);
        assertEquals(DECLINED, receipts.apply(owner, operation, current).outcome());
        assertTrue(events().isEmpty());
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM reconciliation_links WHERE owner_id = ?", Integer.class, owner));
    }

    @Test
    void manualRevisionIsPartOfTheDurableCommandEvenAfterUnlinkAndEdit() {
        long high = 4_294_967_424L;
        jdbc.update("UPDATE manual_transactions SET revision = ? WHERE owner_id = ?", high, owner);
        var stale = new Command(LINK, source, 1, capture, new ManualSelection(manual, 128), 0);
        assertEquals(DECLINED, receipts.apply(owner, randomUUID(), stale).outcome());
        var selected = new Command(LINK, source, 1, capture, new ManualSelection(manual, high), 0);
        var first = apply(operation, selected);
        apply(randomUUID(), command(UNLINK, 1));
        assertTrue(ledger.update(manual, owner, high, LocalDate.of(2026, 12, 2), "synthetic edited", 321, Transaction.Kind.INCOME));
        assertEquals(first, receipts.apply(owner, operation, selected));
        assertThrows(FlowException.class, () -> receipts.apply(owner, operation, stale));
        assertEquals(List.of("LINK", "UNLINK"), events());
        apply(randomUUID(), new Command(LINK, source, 1, capture, new ManualSelection(manual, high + 1), 2));
    }

    @Test
    void aManualEditCommittedDuringTheLockWaitCannotSlipIntoTheSelectedLink() throws Exception {
        var selected = command(LINK, 0);
        try (var pool = Executors.newSingleThreadExecutor()) {
            var pending = new TransactionTemplate(manager).execute(status -> {
                jdbc.queryForObject("SELECT id FROM manual_transactions WHERE owner_id = ? FOR UPDATE", UUID.class, owner);
                Future<Receipt> first = pool.submit(() -> asOwner(operation, selected));
                awaitBlocked(first, Wait.FIRST);
                assertTrue(ledger.update(manual, owner, 0, LocalDate.of(2026, 12, 3), "synthetic edited", 333, Transaction.Kind.INCOME));
                return first;
            });
            assertNotNull(pending);
            var result = pending.get(8, TimeUnit.SECONDS);
            assertEquals(DECLINED, result.outcome());
            assertEquals(result, receipts.find(owner, operation).orElseThrow());
            assertTrue(events().isEmpty());
            assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM reconciliation_links WHERE owner_id = ?", Integer.class, owner));
        }
    }

    @Test
    void concurrentRetriesWaitForTheCommittedReceiptBeforeCheckingTheCapture() throws Exception {
        var link = command(LINK, 0);
        try (var pool = Executors.newFixedThreadPool(3)) {
            var pair = new TransactionTemplate(manager).execute(status -> {
                jdbc.queryForObject("SELECT id FROM manual_transactions WHERE owner_id = ? FOR UPDATE", UUID.class, owner);
                Future<Receipt> first = pool.submit(() -> asOwner(operation, link));
                awaitBlocked(first, Wait.FIRST);
                Future<Receipt> retry = pool.submit(() -> asOwner(operation, link));
                awaitBlocked(retry, Wait.ADVISORY);
                assertTrue(receiptsWhileBlocked(pool).isEmpty());
                assertTrue(events().isEmpty());
                return List.of(first, retry);
            });
            assertNotNull(pair);
            var result = pair.get(0).get(8, TimeUnit.SECONDS);
            assertEquals(APPLIED, result.outcome());
            assertEquals(result, pair.get(1).get(8, TimeUnit.SECONDS));
            assertEquals(result, receipts.find(owner, operation).orElseThrow());
            assertEquals(List.of("LINK"), events());
        }
    }

    @Test
    void differentOperationsForTheSameRevisionCannotShareAnEvent() throws Exception {
        var secondId = randomUUID();
        try (var pool = Executors.newFixedThreadPool(2)) {
            var pair = new TransactionTemplate(manager).execute(status -> {
                jdbc.queryForObject("SELECT id FROM reconciliation_sources WHERE owner_id = ? FOR UPDATE", UUID.class, owner);
                Future<Receipt> first = pool.submit(() -> asOwner(operation, command(REJECT, 0)));
                awaitBlocked(first, Wait.FIRST);
                Future<Receipt> second = pool.submit(() -> asOwner(secondId, command(REJECT, 0)));
                awaitBlocked(second, Wait.SECOND);
                return List.of(first, second);
            });
            assertNotNull(pair);
            var first = pair.get(0).get(8, TimeUnit.SECONDS);
            var second = pair.get(1).get(8, TimeUnit.SECONDS);
            assertNotEquals(first.outcome(), second.outcome());
            assertEquals(first, receipts.find(owner, operation).orElseThrow());
            assertEquals(second, receipts.find(owner, secondId).orElseThrow());
            assertEquals(List.of("REJECT"), events());
        }
    }

    private Receipt asOwner(UUID id, Command command) {
        signIn(owner);
        try { return receipts.apply(owner, id, command); }
        finally { signOut(); }
    }

    private java.util.Optional<Receipt> receiptsWhileBlocked(java.util.concurrent.ExecutorService reader) {
        try {
            return reader.submit(() -> {
                signIn(owner);
                try { return receipts.find(owner, operation); }
                finally { signOut(); }
            }).get(5, TimeUnit.SECONDS);
        } catch (Exception ex) {
            throw new AssertionError(ex);
        }
    }

    private enum Wait { FIRST, ADVISORY, SECOND }

    private void awaitBlocked(Future<?> pending, Wait wait) {
        String sql = switch (wait) {
            case FIRST -> "SELECT EXISTS (SELECT 1 FROM pg_locks WHERE NOT granted AND pg_backend_pid() = ANY(pg_blocking_pids(pid)))";
            case ADVISORY -> """
                SELECT EXISTS (SELECT 1 FROM pg_locks retry JOIN pg_locks first
                    ON first.pid = ANY(pg_blocking_pids(retry.pid))
                    WHERE NOT retry.granted AND retry.locktype = 'advisory' AND NOT first.granted
                      AND pg_backend_pid() = ANY(pg_blocking_pids(first.pid)))
                """;
            case SECOND -> """
                WITH RECURSIVE waiting(pid) AS (
                    SELECT pid FROM pg_locks WHERE NOT granted AND pg_backend_pid() = ANY(pg_blocking_pids(pid))
                    UNION
                    SELECT l.pid FROM pg_locks l JOIN waiting w ON w.pid = ANY(pg_blocking_pids(l.pid)) WHERE NOT l.granted
                )
                SELECT count(*) >= 2 FROM waiting
                """;
        };
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        while (!pending.isDone() && System.nanoTime() < deadline) {
            if (Boolean.TRUE.equals(jdbc.queryForObject(sql, Boolean.class))) return;
            try { Thread.sleep(15); }
            catch (InterruptedException ex) { Thread.currentThread().interrupt(); throw new AssertionError(ex); }
        }
        fail("Expected the competing operation to wait for a database lock");
    }

    @Test
    void failureOrSuppressionOfTheReceiptRollsBackTheDecisionAndAllowsRetry() {
        var reject = command(REJECT, 0);
        for (boolean suppress : List.of(true, false)) {
            jdbc.execute("CREATE FUNCTION stop_receipt() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN "
                    + (suppress ? "RETURN NULL;" : "RAISE EXCEPTION 'synthetic failure';") + " END $$");
            jdbc.execute("CREATE TRIGGER stop_receipt BEFORE INSERT ON synthetic_decision_receipts "
                    + "FOR EACH ROW EXECUTE FUNCTION stop_receipt()");
            try {
                if (suppress) assertThrows(FlowException.class, () -> receipts.apply(owner, operation, reject));
                else assertThrows(DataAccessException.class, () -> receipts.apply(owner, operation, reject));
                assertTrue(receipts.find(owner, operation).isEmpty());
                assertTrue(events().isEmpty());
                assertEquals(0L, jdbc.queryForObject("SELECT decision_revision FROM synthetic_capture_provenance "
                        + "WHERE owner_id = ?", Long.class, owner));
                assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM synthetic_capture_rejections WHERE owner_id = ?",
                        Integer.class, owner));
            } finally {
                jdbc.execute("DROP TRIGGER stop_receipt ON synthetic_decision_receipts");
                jdbc.execute("DROP FUNCTION stop_receipt()");
            }
        }
        apply(operation, reject);
    }

    @Test
    void suppressedRevisionOrEventCannotLeaveAnAppliedDecision() {
        for (Action action : List.of(REJECT, REOPEN)) {
            long prior = action == REJECT ? 0 : 1;
            var cmd = command(action, prior);
            var id = randomUUID();
            for (String target : List.of("UPDATE OF decision_revision ON synthetic_capture_provenance",
                    "INSERT ON synthetic_decision_events")) {
                jdbc.execute("CREATE FUNCTION skip_step() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN RETURN NULL; END $$");
                jdbc.execute("CREATE TRIGGER skip_step BEFORE " + target + " FOR EACH ROW EXECUTE FUNCTION skip_step()");
                try {
                    assertThrows(FlowException.class, () -> receipts.apply(owner, id, cmd));
                    assertTrue(receipts.find(owner, id).isEmpty());
                    assertEquals(prior, events().size());
                    assertEquals(prior, jdbc.queryForObject("SELECT decision_revision FROM synthetic_capture_provenance "
                            + "WHERE owner_id = ?", Long.class, owner));
                    assertEquals(prior, jdbc.queryForObject("SELECT count(*) FROM synthetic_capture_rejections "
                            + "WHERE owner_id = ?", Long.class, owner));
                } finally {
                    jdbc.execute("DROP TRIGGER skip_step ON " + target.substring(target.indexOf(" ON ") + 4));
                    jdbc.execute("DROP FUNCTION skip_step()");
                }
            }
            apply(id, cmd);
        }
        assertEquals(List.of("REJECT", "REOPEN"), events());
    }

    @Test
    void losingTheViewAfterLockWaitsRollsBackBothAppliedAndDeclinedReceipts() {
        var reject = command(REJECT, 0);
        assertThrows(FlowException.class, () -> receipts.apply(owner, operation, reject, null));
        for (Command request : List.of(reject, command(REJECT, 1))) {
            var stale = new IllegalStateException("test view expired");
            var failure = assertThrows(IllegalStateException.class, () ->
                    receipts.apply(owner, operation, request, () -> {
                        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM synthetic_decision_receipts "
                                + "WHERE owner_id = ? AND operation_id = ?", Integer.class, owner, operation));
                        assertEquals(request.expectedRevision() == 0 ? List.of("REJECT") : List.of(), events());
                        throw stale;
                    }));
            assertSame(stale, failure);
            assertTrue(events().isEmpty());
            assertTrue(receipts.find(owner, operation).isEmpty());
            assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM synthetic_capture_rejections WHERE owner_id = ?",
                    Integer.class, owner));
        }
        var confirmed = apply(operation, reject);
        assertEquals(confirmed, receipts.apply(owner, operation, reject, () -> fail("already committed")));
        assertEquals(List.of("REJECT"), events());
    }

    @Test
    void receiptUsesFreshStatementsEvenIfTheConnectionStartsWithAFixedSnapshot() throws Exception {
        try (var connection = jdbc.getDataSource().getConnection()) {
            connection.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            var isolated = new SingleConnectionDataSource(connection, true);
            var sql = new JdbcTemplate(isolated);
            var decisions = new SyntheticReconciliation(sql, new ReconciliationRepository(sql));
            var service = new SyntheticDecisionReceipts(sql, decisions, new DataSourceTransactionManager(isolated));
            assertEquals("repeatable read", sql.queryForObject("SHOW transaction_isolation", String.class));

            var result = service.apply(owner, operation, command(REJECT, 0),
                    () -> assertEquals("read committed", sql.queryForObject("SHOW transaction_isolation", String.class)));

            assertEquals(new Receipt(operation, APPLIED, REJECT, capture, 1L), result);
            assertEquals("repeatable read", sql.queryForObject("SHOW transaction_isolation", String.class));
        }
        assertEquals(List.of("REJECT"), events());
        assertEquals(APPLIED, receipts.find(owner, operation).orElseThrow().outcome());
    }

    @Test
    void independentTransactionsAreRequiredForBothWritesAndReceiptLookup() {
        var outer = new TransactionTemplate(manager);
        for (int isolation : List.of(TransactionTemplate.ISOLATION_READ_COMMITTED, TransactionTemplate.ISOLATION_REPEATABLE_READ)) {
            outer.setIsolationLevel(isolation);
            outer.executeWithoutResult(status -> {
                assertThrows(IllegalTransactionStateException.class, () -> receipts.apply(owner, operation, command(REJECT, 0)));
                assertThrows(IllegalTransactionStateException.class, () -> receipts.find(owner, operation));
            });
        }
        assertTrue(receipts.find(owner, operation).isEmpty());
        assertTrue(events().isEmpty());
    }

    @Test
    void normalAndRemoteProfilesDoNotRegisterTheReceiptService() {
        var runner = new ApplicationContextRunner().withUserConfiguration(SyntheticDecisionReceipts.class);
        for (String profiles : List.of("default", "remote", "remote,synthetic-integration")) {
            runner.withPropertyValues("spring.profiles.active=" + profiles).run(context -> {
                assertNull(context.getStartupFailure());
                assertTrue(context.getBeansOfType(SyntheticDecisionReceipts.class).isEmpty());
            });
        }
    }

    @Test
    void databaseRequiresAnExactEventAndOwnedReferencesAndRejectsPartialReceipts() {
        apply(operation, command(LINK, 0));
        var alien = randomUUID();
        ledger.insert(alien, randomUUID(), "other", LocalDate.of(2026, 12, 1), "synthetic", 100, Transaction.Kind.EXPENSE);
        for (String bad : List.of("action = NULL", "action = 'UNLINK', manual_transaction_id = NULL, manual_revision = NULL",
                "source_id = gen_random_uuid()", "source_id = NULL", "item_generation = 2", "item_generation = NULL",
                "capture_id = gen_random_uuid()", "capture_id = NULL", "event_revision = NULL", "event_revision = 2",
                "manual_transaction_id = NULL", "manual_revision = NULL", "manual_revision = -1", "outcome = 'DECLINED'")) {
            assertThrows(DataAccessException.class, () -> jdbc.update("UPDATE synthetic_decision_receipts SET " + bad
                    + " WHERE owner_id = ?", owner));
        }
        assertThrows(DataAccessException.class, () -> jdbc.update("UPDATE synthetic_decision_receipts "
                + "SET manual_transaction_id = ? WHERE owner_id = ?", alien, owner));
        assertThrows(DataAccessException.class, () -> jdbc.update("""
                INSERT INTO synthetic_decision_receipts
                    (owner_id, operation_id, outcome, source_id, item_generation, capture_id, event_revision, action, manual_transaction_id, manual_revision)
                SELECT owner_id, gen_random_uuid(), outcome, source_id, item_generation, capture_id, event_revision, action, manual_transaction_id, manual_revision
                FROM synthetic_decision_receipts WHERE owner_id = ?
                """, owner));
        assertTrue(ledger.delete(manual, owner));
        assertThrows(DataAccessException.class, () -> jdbc.update("""
                INSERT INTO synthetic_decision_receipts
                    (owner_id, operation_id, outcome, source_id, item_generation, capture_id, event_revision, action)
                VALUES (?, ?, 'APPLIED', ?, 1, ?, 2, 'UNLINK_DELETED')
                """, owner, randomUUID(), source, capture));
        assertEquals(List.of("LINK", "UNLINK_DELETED"), events());
    }
}
