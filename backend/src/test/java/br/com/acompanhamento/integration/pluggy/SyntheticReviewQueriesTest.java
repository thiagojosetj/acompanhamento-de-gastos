package br.com.acompanhamento.integration.pluggy;

import static br.com.acompanhamento.integration.pluggy.SyntheticDecisionReceipts.Action.*;
import static br.com.acompanhamento.integration.pluggy.SyntheticDecisionReceipts.Outcome.*;
import static java.util.UUID.randomUUID;
import static org.junit.jupiter.api.Assertions.*;

import br.com.acompanhamento.domain.Transaction.Kind;
import br.com.acompanhamento.integration.pluggy.SyntheticDecisionReceipts.Action;
import br.com.acompanhamento.integration.pluggy.SyntheticDecisionReceipts.Command;
import br.com.acompanhamento.integration.pluggy.SyntheticLoopbackFlow.FlowException;
import br.com.acompanhamento.integration.pluggy.SyntheticReconciliation.ManualSelection;
import br.com.acompanhamento.integration.pluggy.SyntheticReviewQueries.Capture;
import br.com.acompanhamento.integration.pluggy.SyntheticReviewQueries.Manual;
import br.com.acompanhamento.integration.pluggy.SyntheticReviewQueries.Reader;
import br.com.acompanhamento.ledger.IdempotentCaptureRepository.State;
import br.com.acompanhamento.ledger.LedgerRepository;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest(properties = {"APP_USERNAME=test-owner", "APP_PASSWORD=test-only-password"})
@ActiveProfiles("synthetic-integration")
class SyntheticReviewQueriesTest {
    private static final String SCHEMA = "review_" + randomUUID().toString().replace("-", "");
    private static final LocalDate DAY = LocalDate.of(2026, 12, 1);
    private final String owner = "synthetic-" + randomUUID();
    private final UUID source = randomUUID(), item = randomUUID();
    @Autowired SyntheticReviewQueries queries;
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
        bind(owner, source, item);
    }

    private void bind(String user, UUID sourceId, UUID itemId) {
        jdbc.update("INSERT INTO reconciliation_sources (id, owner_id) VALUES (?, ?)", sourceId, user);
        jdbc.update("INSERT INTO synthetic_source_bindings (owner_id, source_id, item_id) VALUES (?, ?, ?)", user, sourceId, itemId);
    }

    @AfterEach
    void signOut() { SecurityContextHolder.clearContext(); }

    private void capture(String user, UUID sourceId, UUID id) {
        jdbc.update("INSERT INTO reconciliation_captures (id, owner_id, source_id) VALUES (?, ?, ?)", id, user, sourceId);
    }

    private void addProvenance(UUID id, Reader reader) {
        jdbc.update("""
                INSERT INTO synthetic_capture_provenance (owner_id, capture_id, source_id, item_id, item_generation, reader)
                SELECT owner_id, ?, source_id, item_id, item_generation, ? FROM synthetic_source_bindings
                WHERE owner_id = ? AND source_id = ?
                """, id, reader.name(), owner, source);
    }

    private UUID personal() {
        var id = randomUUID();
        capture(owner, source, id);
        addProvenance(id, Reader.PERSONAL);
        return id;
    }

    private void manual(UUID id, Kind kind) {
        ledger.insert(id, randomUUID(), owner, DAY, "synthetic manual", 321, kind);
    }

    private Capture row(UUID id) {
        return queries.captures(null, 50).entries().stream().filter(c -> c.id().equals(id)).findFirst().orElseThrow();
    }

    @Test
    void emptyPagesAndBoundsNeverBecomeUnboundedQueries() {
        assertTrue(queries.captures(null, 1).entries().isEmpty());
        assertNull(queries.captures(null, 50).next());
        assertTrue(queries.manuals(null, 1).entries().isEmpty());
        assertNull(queries.manuals(null, 50).next());
        for (int invalid : List.of(Integer.MIN_VALUE, -1, 0, 51, Integer.MAX_VALUE)) {
            assertThrows(FlowException.class, () -> queries.captures(null, invalid));
            assertThrows(FlowException.class, () -> queries.manuals(null, invalid));
        }
    }

    @org.junit.jupiter.api.RepeatedTest(2)
    void keysetUsesDatabaseUuidOrderAndReturnsTheLastVisibleRowAsCursor() {
        var a = new UUID(0, randomUUID().getLeastSignificantBits());
        var b = new UUID(Long.MAX_VALUE, randomUUID().getLeastSignificantBits());
        var c = new UUID(Long.MIN_VALUE, randomUUID().getLeastSignificantBits());
        var d = new UUID(-1, randomUUID().getLeastSignificantBits());
        for (var id : List.of(c, a, d, b)) {
            capture(owner, source, id);
            manual(id, Kind.EXPENSE);
        }
        var first = queries.captures(null, 2);
        assertEquals(List.of(a, b), first.entries().stream().map(Capture::id).toList());
        assertEquals(b, first.next());
        var second = queries.captures(first.next(), 2);
        assertEquals(List.of(c, d), second.entries().stream().map(Capture::id).toList());
        assertNull(second.next());
        assertTrue(queries.captures(d, 1).entries().isEmpty());
        var choices = queries.manuals(null, 2);
        assertEquals(List.of(a, b), choices.entries().stream().map(Manual::id).toList());
        assertEquals(b, choices.next());
        assertTrue(ledger.delete(b, owner));
        var remaining = queries.manuals(choices.next(), 2);
        assertEquals(List.of(c, d), remaining.entries().stream().map(Manual::id).toList());
        assertNull(remaining.next());
        assertEquals(a, queries.manuals(null, 1).next());
        assertThrows(UnsupportedOperationException.class, () -> choices.entries().clear());
        assertThrows(UnsupportedOperationException.class, () -> first.entries().clear());
    }

    @Test
    void eachPageUsesOnlyTheAuthenticatedOwnerEvenWithSomeoneElsesCursor() {
        String other = "other-" + randomUUID();
        var theirSource = randomUUID();
        bind(other, theirSource, randomUUID());
        var theirs = new UUID(3, randomUUID().getLeastSignificantBits());
        capture(other, theirSource, theirs);
        ledger.insert(theirs, randomUUID(), other, DAY, "synthetic other", 200, Kind.INCOME);
        var mine = new UUID(1, randomUUID().getLeastSignificantBits());
        var additional = new UUID(2, randomUUID().getLeastSignificantBits());
        for (UUID id : List.of(mine, additional)) {
            capture(owner, source, id);
            addProvenance(id, Reader.PERSONAL);
            manual(id, Kind.EXPENSE);
        }
        var unbound = randomUUID();
        jdbc.update("INSERT INTO reconciliation_sources (id, owner_id) VALUES (?, ?)", unbound, owner);
        capture(owner, unbound, randomUUID());
        assertEquals(List.of(mine, additional), queries.captures(null, 50).entries().stream().map(Capture::id).toList());
        assertEquals(List.of(mine, additional), queries.manuals(null, 50).entries().stream().map(Manual::id).toList());
        signIn(other);
        assertEquals(List.of(theirs), queries.captures(null, 50).entries().stream().map(Capture::id).toList());
        assertEquals(List.of(theirs), queries.manuals(null, 50).entries().stream().map(Manual::id).toList());
        var moreCaptures = queries.captures(mine, 1);
        assertEquals(List.of(theirs), moreCaptures.entries().stream().map(Capture::id).toList());
        assertNull(moreCaptures.next());
        var moreManuals = queries.manuals(mine, 1);
        assertEquals(List.of(theirs), moreManuals.entries().stream().map(Manual::id).toList());
        assertNull(moreManuals.next());
        signOut();
        assertDenied();
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.unauthenticated(owner, null));
        assertDenied();
        SecurityContextHolder.getContext().setAuthentication(new AnonymousAuthenticationToken("synthetic", owner,
                AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")));
        assertDenied();
        signIn("   ");
        assertDenied();
    }

    private void assertDenied() {
        assertThrows(FlowException.class, () -> queries.captures(null, 1));
        assertThrows(FlowException.class, () -> queries.manuals(null, 1));
    }

    @Test
    void readsCannotInheritAnOlderTransactionOrRunInNormalAndRemoteProfiles() {
        new TransactionTemplate(manager).executeWithoutResult(status -> {
            assertThrows(IllegalTransactionStateException.class, () -> queries.captures(null, 1));
            assertThrows(IllegalTransactionStateException.class, () -> queries.manuals(null, 1));
        });
        var runner = new ApplicationContextRunner().withUserConfiguration(SyntheticReviewQueries.class);
        for (String profile : List.of("default", "remote", "remote,synthetic-integration")) {
            runner.withPropertyValues("spring.profiles.active=" + profile).run(c -> {
                assertNull(c.getStartupFailure());
                assertTrue(c.getBeansOfType(SyntheticReviewQueries.class).isEmpty());
            });
        }
    }

    @Test
    void missingProvenanceAndLegacyProvenanceRemainDistinctFromKnownPersonalAndSandboxCaptures() {
        var missing = randomUUID();
        capture(owner, source, missing);
        var legacy = randomUUID();
        capture(owner, source, legacy);
        jdbc.update("INSERT INTO synthetic_capture_provenance (owner_id, capture_id, item_id, prior_decision_history_unknown) "
                + "VALUES (?, ?, ?, TRUE)", owner, legacy, item);
        jdbc.update("INSERT INTO synthetic_capture_rejections (owner_id, capture_id) VALUES (?, ?)", owner, legacy);
        var sandbox = randomUUID();
        capture(owner, source, sandbox);
        addProvenance(sandbox, Reader.SANDBOX);
        var fresh = personal();

        var unknown = row(missing);
        assertEquals(Reader.UNKNOWN, unknown.origin().reader());
        assertNull(unknown.origin().captureGeneration());
        assertNull(unknown.decision().revision());
        assertTrue(unknown.decision().priorHistoryUnknown());
        assertTrue(unknown.decision().actions().isEmpty());
        assertNull(unknown.amountMinor());
        assertNull(unknown.currency());
        assertNull(unknown.date());
        assertEquals(State.UNKNOWN, unknown.state());

        var old = row(legacy);
        assertEquals(Reader.UNKNOWN, old.origin().reader());
        assertTrue(old.decision().priorHistoryUnknown());
        assertEquals(0L, old.decision().revision());
        assertEquals(Set.of(REOPEN), old.decision().actions());
        assertEquals(APPLIED, receipts.apply(owner, randomUUID(), new Command(REOPEN, source, 1, legacy, null, 0)).outcome());
        assertTrue(row(legacy).decision().actions().isEmpty());
        assertTrue(row(legacy).decision().priorHistoryUnknown());
        assertEquals(Reader.SANDBOX, row(sandbox).origin().reader());
        assertTrue(row(sandbox).decision().actions().isEmpty());
        assertEquals(Reader.PERSONAL, row(fresh).origin().reader());
        assertEquals(Set.of(LINK, REJECT), row(fresh).decision().actions());
        assertFalse(row(fresh).decision().priorHistoryUnknown());
        jdbc.update("UPDATE synthetic_capture_provenance SET decision_revision = ? WHERE owner_id = ? AND capture_id = ?",
                Long.MAX_VALUE, owner, fresh);
        assertTrue(row(fresh).decision().actions().isEmpty());
    }

    @Test
    void aPageRetainsSignedAmountsUnknownValuesAndDatesWithoutProjectingExternalKeys() {
        var signed = personal();
        var zero = personal();
        jdbc.update("""
                UPDATE reconciliation_captures SET amount_minor = ?, currency = 'BRL', occurred_on = ?, capture_state = 'PENDING',
                    external_account_key = 'synthetic-account', external_record_key = 'synthetic-record'
                WHERE owner_id = ? AND id = ?
                """, Long.MIN_VALUE, DAY, owner, signed);
        jdbc.update("UPDATE reconciliation_captures SET amount_minor = 0, currency = 'BRL', capture_state = 'CONFIRMED' "
                + "WHERE owner_id = ? AND id = ?", owner, zero);
        var negative = row(signed);
        assertEquals(Long.MIN_VALUE, negative.amountMinor());
        assertEquals("BRL", negative.currency());
        assertEquals(DAY, negative.date());
        assertEquals(State.PENDING, negative.state());
        assertEquals(0L, row(zero).amountMinor());
        assertEquals(State.CONFIRMED, row(zero).state());
        assertNull(row(zero).date());
        assertEquals("Page[redacted]", queries.captures(null, 50).toString());
        assertEquals("Capture[redacted]", negative.toString());
        assertEquals("Origin[redacted]", negative.origin().toString());
        assertEquals("Decision[redacted]", negative.decision().toString());
        assertThrows(UnsupportedOperationException.class, () -> negative.decision().actions().clear());
        var serialized = assertDoesNotThrow(() -> new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules()
                .writeValueAsString(negative));
        for (String hidden : List.of("synthetic-account", "synthetic-record", item.toString(), owner)) {
            assertFalse(serialized.contains(hidden));
        }
    }

    @Test
    void openConflictsBlockOnlyLinkingAndMultipleConflictsDoNotMultiplyCaptures() {
        var id = personal();
        var target = randomUUID();
        manual(target, Kind.EXPENSE);
        for (String status : List.of("OPEN", "ACKNOWLEDGED")) {
            jdbc.update("INSERT INTO reconciliation_conflicts (id, owner_id, capture_id, incoming_state, review_state) "
                    + "VALUES (?, ?, ?, ?, ?)", randomUUID(), owner, id, status.equals("OPEN") ? "UNKNOWN" : "PENDING", status);
        }
        var page = queries.captures(null, 1);
        assertNull(page.next());
        var decision = page.entries().getFirst().decision();
        assertTrue(decision.openConflict());
        assertTrue(decision.acknowledgedConflict());
        assertEquals(Set.of(REJECT), decision.actions());
        assertEquals(DECLINED, receipts.apply(owner, randomUUID(),
                new Command(LINK, source, 1, id, new ManualSelection(target, 0), 0)).outcome());
        assertEquals(APPLIED, receipts.apply(owner, randomUUID(), new Command(REJECT, source, 1, id, null, 0)).outcome());
        var after = row(id).decision();
        assertEquals(1L, after.revision());
        assertTrue(after.rejected());
        assertEquals(Set.of(REOPEN), after.actions());
        assertEquals(APPLIED, receipts.apply(owner, randomUUID(), new Command(REOPEN, source, 1, id, null, 1)).outcome());
        jdbc.update("UPDATE reconciliation_conflicts SET review_state = 'ACKNOWLEDGED' WHERE owner_id = ?", owner);
        assertFalse(row(id).decision().openConflict());
        assertTrue(row(id).decision().acknowledgedConflict());
        assertEquals(Set.of(LINK, REJECT), row(id).decision().actions());
    }

    @Test
    void choicesExposeTheCurrentManualRevisionAndDoNotChangeTheLedgerOrPickMatches() {
        var id = personal();
        for (Kind kind : Kind.values()) manual(randomUUID(), kind);
        var selected = randomUUID();
        manual(selected, Kind.EXPENSE);
        assertTrue(ledger.update(selected, owner, 0, DAY.plusDays(1), "synthetic changed", 999, Kind.CARD_PURCHASE));
        var removed = randomUUID();
        manual(removed, Kind.EXPENSE);
        assertTrue(ledger.delete(removed, owner));
        var before = totals();
        var manuals = queries.manuals(null, 50).entries();
        assertEquals(Kind.values().length + 1, manuals.size());
        assertEquals(Set.of(Kind.values()), manuals.stream().map(Manual::kind).collect(java.util.stream.Collectors.toSet()));
        assertFalse(manuals.stream().anyMatch(m -> m.id().equals(removed)));
        var chosen = manuals.stream().filter(m -> m.id().equals(selected)).findFirst().orElseThrow();
        assertEquals(new Manual(selected, 1, DAY.plusDays(1), 999, "BRL", Kind.CARD_PURCHASE), chosen);
        assertEquals("Manual[redacted]", chosen.toString());
        var decision = row(id).decision();
        assertNull(decision.linkedManual());
        assertFalse(decision.rejected());
        assertEquals(0L, decision.revision());
        assertEquals(before, totals());
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM reconciliation_links WHERE owner_id = ?", Integer.class, owner));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM synthetic_decision_events WHERE owner_id = ?", Integer.class, owner));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM synthetic_decision_receipts WHERE owner_id = ?", Integer.class, owner));
        var choice = new ManualSelection(chosen.id(), chosen.revision());
        assertEquals(APPLIED, receipts.apply(owner, randomUUID(), new Command(LINK, source, 1, id, choice, 0)).outcome());
        assertEquals(Set.of(UNLINK), row(id).decision().actions());
        assertEquals(selected, row(id).decision().linkedManual());
        assertEquals(manuals, queries.manuals(null, 50).entries());
        assertEquals(before, totals());
        assertTrue(ledger.delete(selected, owner));
        assertNull(row(id).decision().linkedManual());
        assertEquals(2L, row(id).decision().revision());
        assertEquals(Set.of(REJECT, LINK), row(id).decision().actions());
        assertFalse(queries.manuals(null, 50).entries().contains(chosen));
    }

    private List<Long> totals() {
        return jdbc.queryForList("SELECT amount_minor FROM manual_transactions WHERE owner_id = ? AND deleted_at IS NULL ORDER BY id",
                Long.class, owner);
    }

    @Test
    void returningToTheSameItemDoesNotReassignEarlierCapturesOrEraseHistoryUncertainty() {
        var linked = personal();
        var untouched = personal();
        var manual = randomUUID();
        manual(manual, Kind.INCOME);
        assertEquals(APPLIED, receipts.apply(owner, randomUUID(),
                new Command(LINK, source, 1, linked, new ManualSelection(manual, 0), 0)).outcome());
        var first = row(linked).origin();
        assertEquals(source, first.source());
        assertEquals(1, first.currentGeneration());
        assertEquals(1L, first.captureGeneration());
        assertTrue(first.reviewed());
        assertFalse(first.priorHistoryUnknown());
        // Simulate an installation whose first observed binding predates V33.
        jdbc.update("UPDATE synthetic_binding_history SET prior_history_unknown = TRUE WHERE owner_id = ? AND item_generation = 1", owner);
        for (var next : List.of(randomUUID(), item)) {
            jdbc.update("UPDATE synthetic_source_bindings SET item_id = ? WHERE owner_id = ?", next, owner);
        }
        var old = row(linked);
        assertEquals(3, old.origin().currentGeneration());
        assertEquals(1L, old.origin().captureGeneration());
        assertFalse(old.origin().reviewed());
        assertTrue(old.origin().priorHistoryUnknown());
        assertEquals(Set.of(UNLINK), old.decision().actions());
        assertEquals(APPLIED, receipts.apply(owner, randomUUID(), new Command(UNLINK, source, 3, linked, null, 1)).outcome());
        assertTrue(row(linked).decision().actions().isEmpty());
        var recent = personal();
        assertTrue(row(recent).decision().actions().isEmpty());
        jdbc.update("INSERT INTO synthetic_binding_reviews (owner_id, source_id, item_id, item_generation) "
                + "SELECT owner_id, source_id, item_id, item_generation FROM synthetic_source_bindings WHERE owner_id = ?", owner);
        assertTrue(row(recent).origin().reviewed());
        assertEquals(Set.of(LINK, REJECT), row(recent).decision().actions());
        assertTrue(row(untouched).decision().actions().isEmpty());
        assertTrue(row(untouched).origin().priorHistoryUnknown());
    }
}
