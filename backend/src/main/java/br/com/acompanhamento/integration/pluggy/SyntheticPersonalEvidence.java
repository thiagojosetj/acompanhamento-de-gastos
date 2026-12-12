package br.com.acompanhamento.integration.pluggy;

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
    public void set(String owner, UUID source, String layer, boolean active, Instant expires) {
        SyntheticLoopbackFlow.authorize(owner);
        if (source == null || expires == null || !("PROVIDER".equals(layer) || "BANK".equals(layer))) {
            throw new SyntheticLoopbackFlow.FlowException();
        }
        var locked = jdbc.query("SELECT b.item_id FROM reconciliation_sources s JOIN synthetic_source_bindings b "
                + "ON b.owner_id = s.owner_id AND b.source_id = s.id WHERE s.owner_id = ? AND s.id = ? FOR UPDATE OF s, b",
                (rs, row) -> rs.getObject(1, UUID.class), owner, source);
        if (locked.size() != 1) throw new SyntheticLoopbackFlow.FlowException();
        jdbc.update("INSERT INTO synthetic_personal_evidence (owner_id, source_id, item_id, layer, active, revision, expires_at) "
                + "VALUES (?, ?, ?, ?, ?, 1, ?) ON CONFLICT (owner_id, source_id, layer) DO UPDATE SET "
                + "item_id = EXCLUDED.item_id, active = EXCLUDED.active, revision = synthetic_personal_evidence.revision + 1, expires_at = EXCLUDED.expires_at",
                owner, source, locked.getFirst(), layer, active, Timestamp.from(expires));
    }

    record Revisions(long provider, long bank) { }

    Revisions current(String owner, UUID source) {
        SyntheticLoopbackFlow.authorize(owner);
        var values = jdbc.query("SELECT e.layer, e.revision FROM synthetic_personal_evidence e JOIN synthetic_source_bindings b "
                + "ON b.owner_id = e.owner_id AND b.source_id = e.source_id AND b.item_id = e.item_id "
                + "WHERE e.owner_id = ? AND e.source_id = ? AND e.active AND e.expires_at > clock_timestamp() ORDER BY e.layer",
                (rs, row) -> new EvidenceRow(rs.getString(1), rs.getLong(2)), owner, source);
        if (values.size() != 2 || !"BANK".equals(values.getFirst().layer())
                || !"PROVIDER".equals(values.getLast().layer())) throw new SyntheticLoopbackFlow.FlowException();
        return new Revisions(values.getLast().revision(), values.getFirst().revision());
    }

    @Transactional(propagation = Propagation.MANDATORY)
    void requireCurrent(String owner, UUID source, long consentRevision, Revisions expected) {
        if (expected == null || !consent.lockForBatch(owner, source, consentRevision)
                || !expected.equals(current(owner, source))) throw new SyntheticLoopbackFlow.FlowException();
    }

    private record EvidenceRow(String layer, long revision) { }
}
