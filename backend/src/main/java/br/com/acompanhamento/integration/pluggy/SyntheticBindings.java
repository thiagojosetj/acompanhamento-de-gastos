package br.com.acompanhamento.integration.pluggy;

import br.com.acompanhamento.ledger.LocalConsentRepository;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Item changes and acknowledgements never transfer evidence or captures between generations. */
@Service
@Profile("synthetic-integration & !remote")
public class SyntheticBindings {
    private final JdbcTemplate jdbc;
    private final LocalConsentRepository consent;

    public SyntheticBindings(JdbcTemplate jdbc, LocalConsentRepository consent) {
        this.jdbc = jdbc;
        this.consent = consent;
    }

    public record Binding(UUID item, long generation) {
        public Binding {
            if (item == null || generation < 1) throw new SyntheticLoopbackFlow.FlowException();
        }
        @Override public String toString() { return "Binding[redacted]"; }
    }

    public record Entry(Binding binding, UUID previousItem, Instant observedAt, boolean priorHistoryUnknown,
                        Optional<Instant> reviewedAt) {
        @Override public String toString() { return "Entry[redacted]"; }
    }

    public Binding current(String owner, UUID source) {
        SyntheticLoopbackFlow.authorize(owner);
        return jdbc.query("SELECT item_id, item_generation FROM synthetic_source_bindings WHERE owner_id = ? AND source_id = ?",
                (rs, row) -> new Binding(rs.getObject(1, UUID.class), rs.getLong(2)), owner, source)
                .stream().findFirst().orElseThrow(SyntheticLoopbackFlow.FlowException::new);
    }

    Binding readable(String owner, UUID source) {
        SyntheticLoopbackFlow.authorize(owner);
        return jdbc.query("SELECT item_id, item_generation FROM synthetic_reviewed_bindings WHERE owner_id = ? AND source_id = ?",
                (rs, row) -> new Binding(rs.getObject(1, UUID.class), rs.getLong(2)), owner, source)
                .stream().findFirst().orElseThrow(SyntheticLoopbackFlow.FlowException::new);
    }

    public Optional<Entry> history(String owner, UUID source, long generation) {
        SyntheticLoopbackFlow.authorize(owner);
        return jdbc.query("""
                SELECT h.item_id, h.item_generation, h.previous_item_id, h.observed_at, h.prior_history_unknown, r.reviewed_at
                FROM synthetic_binding_history h LEFT JOIN synthetic_binding_reviews r
                    USING (owner_id, source_id, item_generation, item_id)
                WHERE h.owner_id = ? AND h.source_id = ? AND h.item_generation = ?
                """, (rs, row) -> new Entry(new Binding(rs.getObject(1, UUID.class), rs.getLong(2)),
                        rs.getObject(3, UUID.class), rs.getTimestamp(4).toInstant(), rs.getBoolean(5),
                        Optional.ofNullable(rs.getTimestamp(6)).map(java.sql.Timestamp::toInstant)),
                owner, source, generation).stream().findFirst();
    }

    @Transactional
    public boolean change(String owner, UUID source, long consentRevision, Binding expected, UUID replacement) {
        authorizeAndLockSource(owner, source, consentRevision);
        if (expected == null || replacement == null || replacement.equals(expected.item())
                || expected.generation() == Long.MAX_VALUE) return false;
        try {
            int changed = jdbc.update("""
                    UPDATE synthetic_source_bindings SET item_id = ?
                    WHERE owner_id = ? AND source_id = ? AND item_id = ? AND item_generation = ?
                      AND NOT EXISTS (SELECT 1 FROM synthetic_source_bindings WHERE owner_id = ? AND item_id = ?)
                    """, replacement, owner, source, expected.item(), expected.generation(), owner, replacement);
            authorizeAndLockSource(owner, source, consentRevision);
            return changed == 1;
        } catch (DuplicateKeyException concurrentClaim) {
            throw new SyntheticLoopbackFlow.FlowException();
        }
    }

    @Transactional
    public boolean review(String owner, UUID source, long consentRevision, Binding expected) {
        authorizeAndLockSource(owner, source, consentRevision);
        if (expected == null) return false;
        int reviewed = jdbc.update("""
                INSERT INTO synthetic_binding_reviews (owner_id, source_id, item_generation, item_id)
                SELECT b.owner_id, b.source_id, b.item_generation, b.item_id
                FROM synthetic_source_bindings b JOIN synthetic_binding_history h
                    USING (owner_id, source_id, item_generation, item_id)
                WHERE b.owner_id = ? AND b.source_id = ? AND b.item_id = ? AND b.item_generation = ?
                  AND (b.item_generation > 1 OR h.prior_history_unknown)
                FOR UPDATE OF b ON CONFLICT DO NOTHING
                """, owner, source, expected.item(), expected.generation());
        authorizeAndLockSource(owner, source, consentRevision);
        return reviewed == 1;
    }

    private void authorizeAndLockSource(String owner, UUID source, long revision) {
        SyntheticLoopbackFlow.authorize(owner);
        if (!consent.lockForBatch(owner, source, revision)) throw new SyntheticLoopbackFlow.FlowException();
    }
}
