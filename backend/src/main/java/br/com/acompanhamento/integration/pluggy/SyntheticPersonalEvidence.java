package br.com.acompanhamento.integration.pluggy;

import br.com.acompanhamento.integration.pluggy.SyntheticBindings.Binding;
import br.com.acompanhamento.ledger.LocalConsentRepository;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Local synthetic evidence only; all writers serialize on the source row. */
@Service
@Profile("synthetic-integration & !remote")
public class SyntheticPersonalEvidence {
    private final JdbcTemplate jdbc;
    private final LocalConsentRepository consent;

    public SyntheticPersonalEvidence(JdbcTemplate jdbc, LocalConsentRepository consent) {
        this.jdbc = jdbc;
        this.consent = consent;
    }

    @Transactional
    public void set(String owner, UUID source, Binding expected, String layer, boolean active, Instant expires) {
        SyntheticLoopbackFlow.authorize(owner);
        if (source == null || expected == null || expires == null || !("PROVIDER".equals(layer) || "BANK".equals(layer))) {
            throw new SyntheticLoopbackFlow.FlowException();
        }
        if (jdbc.query("SELECT id FROM reconciliation_sources WHERE owner_id = ? AND id = ? FOR UPDATE",
                (rs, row) -> rs.getObject(1, UUID.class), owner, source).isEmpty()) throw new SyntheticLoopbackFlow.FlowException();
        var locked = jdbc.query("""
                SELECT b.item_id FROM synthetic_source_bindings b
                WHERE b.owner_id = ? AND b.source_id = ? AND b.item_id = ? AND b.item_generation = ?
                  AND (NOT ? OR EXISTS (SELECT 1 FROM synthetic_reviewed_bindings r
                       WHERE r.owner_id = b.owner_id AND r.source_id = b.source_id AND r.item_generation = b.item_generation))
                FOR UPDATE OF b
                """, (rs, row) -> rs.getObject(1, UUID.class), owner, source, expected.item(), expected.generation(), active);
        if (locked.size() != 1) throw new SyntheticLoopbackFlow.FlowException();
        jdbc.update("""
                INSERT INTO synthetic_personal_evidence (owner_id, source_id, item_id, item_generation, layer, active, revision, expires_at)
                VALUES (?, ?, ?, ?, ?, ?, 1, ?) ON CONFLICT (owner_id, source_id, layer) DO UPDATE SET
                    item_id = EXCLUDED.item_id, item_generation = EXCLUDED.item_generation, active = EXCLUDED.active,
                    revision = synthetic_personal_evidence.revision + 1, expires_at = EXCLUDED.expires_at
                """, owner, source, expected.item(), expected.generation(), layer, active, Timestamp.from(expires));
    }

    record Revisions(Binding binding, long provider, long bank) {
        @Override public String toString() { return "Revisions[redacted]"; }
    }

    Revisions current(String owner, UUID source) {
        SyntheticLoopbackFlow.authorize(owner);
        var values = jdbc.query("""
                SELECT e.layer, e.revision, e.item_id, e.item_generation
                FROM synthetic_personal_evidence e JOIN synthetic_reviewed_bindings b
                    USING (owner_id, source_id, item_id, item_generation)
                WHERE e.owner_id = ? AND e.source_id = ? AND e.active AND e.expires_at > clock_timestamp() ORDER BY e.layer
                """, (rs, row) -> new EvidenceRow(rs.getString(1), rs.getLong(2),
                        new Binding(rs.getObject(3, UUID.class), rs.getLong(4))), owner, source);
        if (values.size() != 2 || !"BANK".equals(values.getFirst().layer())
                || !"PROVIDER".equals(values.getLast().layer())) throw new SyntheticLoopbackFlow.FlowException();
        return new Revisions(values.getFirst().binding(), values.getLast().revision(), values.getFirst().revision());
    }

    @Transactional(propagation = Propagation.MANDATORY)
    void requireCurrent(String owner, UUID source, long consentRevision, Revisions expected) {
        SyntheticLoopbackFlow.authorize(owner);
        if (expected == null || !consent.lockForBatch(owner, source, consentRevision)
                || !expected.equals(current(owner, source))) throw new SyntheticLoopbackFlow.FlowException();
    }

    private record EvidenceRow(String layer, long revision, Binding binding) { }
}
