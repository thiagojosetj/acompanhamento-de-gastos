package br.com.acompanhamento.integration.pluggy;

import br.com.acompanhamento.ledger.ReconciliationRepository;
import java.util.UUID;
import java.util.Optional;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Explicit decisions for captures whose synthetic item provenance is known. */
@Service
@Profile("synthetic-integration & !remote")
public class SyntheticReconciliation {
    private final JdbcTemplate jdbc;
    private final ReconciliationRepository links;

    public SyntheticReconciliation(JdbcTemplate jdbc, ReconciliationRepository links) {
        this.jdbc = jdbc;
        this.links = links;
    }

    @Transactional
    public boolean link(String owner, UUID source, UUID item, UUID capture, UUID manual, long revision) {
        SyntheticLoopbackFlow.authorize(owner);
        if (manual == null || !lockManual(owner, manual) || !lockRevision(owner, source, item, capture, revision)) return false;
        Boolean blocked = jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM synthetic_capture_rejections "
                + "WHERE owner_id = ? AND capture_id = ?) OR EXISTS (SELECT 1 FROM reconciliation_conflicts "
                + "WHERE owner_id = ? AND capture_id = ? AND review_state = 'OPEN') OR EXISTS "
                + "(SELECT 1 FROM reconciliation_links WHERE owner_id = ? AND capture_id = ? AND unlinked_at IS NULL)",
                Boolean.class, owner, capture, owner, capture, owner, capture);
        return !Boolean.TRUE.equals(blocked) && links.link(owner, UUID.randomUUID(), capture, manual);
    }

    @Transactional
    public boolean unlink(String owner, UUID source, UUID item, UUID capture, long revision) {
        SyntheticLoopbackFlow.authorize(owner);
        if (capture == null) return false;
        var manual = jdbc.query("SELECT manual_transaction_id FROM reconciliation_links WHERE owner_id = ? AND capture_id = ? AND unlinked_at IS NULL",
                (rs, row) -> rs.getObject(1, UUID.class), owner, capture);
        if (manual.size() != 1 || !lockManual(owner, manual.getFirst()) || !lockRevision(owner, source, item, capture, revision)) return false;
        Boolean same = jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM reconciliation_links WHERE owner_id = ? AND capture_id = ? "
                + "AND manual_transaction_id = ? AND unlinked_at IS NULL)", Boolean.class, owner, capture, manual.getFirst());
        return Boolean.TRUE.equals(same) && links.unlink(owner, capture);
    }

    @Transactional
    public boolean reject(String owner, UUID source, UUID item, UUID capture, long revision) {
        SyntheticLoopbackFlow.authorize(owner);
        if (!lockRevision(owner, source, item, capture, revision)) return false;
        int changed = jdbc.update("INSERT INTO synthetic_capture_rejections (owner_id, capture_id) "
                + "SELECT ?, ? WHERE NOT EXISTS (SELECT 1 FROM reconciliation_links "
                + "WHERE owner_id = ? AND capture_id = ? AND unlinked_at IS NULL) ON CONFLICT DO NOTHING",
                owner, capture, owner, capture);
        if (changed == 0) return false;
        recordDecision(owner, capture, revision, "REJECT");
        return true;
    }

    @Transactional
    public boolean reopen(String owner, UUID source, UUID item, UUID capture, long revision) {
        SyntheticLoopbackFlow.authorize(owner);
        if (!lockRevision(owner, source, item, capture, revision)) return false;
        int changed = jdbc.update("DELETE FROM synthetic_capture_rejections WHERE owner_id = ? AND capture_id = ?", owner, capture);
        if (changed == 0) return false;
        recordDecision(owner, capture, revision, "REOPEN");
        return true;
    }

    public record RejectionState(long revision, boolean rejected, boolean priorHistoryUnknown) {
        @Override public String toString() { return "RejectionState[redacted]"; }
    }

    @Transactional
    public Optional<RejectionState> rejectionState(String owner, UUID source, UUID item, UUID capture) {
        SyntheticLoopbackFlow.authorize(owner);
        if (!lock(owner, source, item, capture)) return Optional.empty();
        return jdbc.query("SELECT p.decision_revision, EXISTS (SELECT 1 FROM synthetic_capture_rejections r "
                + "WHERE r.owner_id = p.owner_id AND r.capture_id = p.capture_id), p.prior_decision_history_unknown FROM synthetic_capture_provenance p "
                + "WHERE p.owner_id = ? AND p.capture_id = ?", (rs, row) -> new RejectionState(rs.getLong(1), rs.getBoolean(2), rs.getBoolean(3)),
                owner, capture).stream().findFirst();
    }

    private boolean lockRevision(String owner, UUID source, UUID item, UUID capture, long revision) {
        if (revision < 0 || revision == Long.MAX_VALUE || !lock(owner, source, item, capture)) return false;
        Long current = jdbc.queryForObject("SELECT decision_revision FROM synthetic_capture_provenance WHERE owner_id = ? AND capture_id = ?",
                Long.class, owner, capture);
        return current != null && current == revision;
    }

    private void recordDecision(String owner, UUID capture, long revision, String action) {
        jdbc.update("UPDATE synthetic_capture_provenance SET decision_revision = ? WHERE owner_id = ? AND capture_id = ?",
                revision + 1, owner, capture);
        jdbc.update("INSERT INTO synthetic_decision_events (owner_id, capture_id, revision, action) VALUES (?, ?, ?, ?)",
                owner, capture, revision + 1, action);
    }

    private boolean lockManual(String owner, UUID manual) {
        return !jdbc.query("SELECT id FROM manual_transactions WHERE owner_id = ? AND id = ? AND deleted_at IS NULL FOR UPDATE",
                (rs, row) -> rs.getObject(1, UUID.class), owner, manual).isEmpty();
    }

    private boolean lock(String owner, UUID source, UUID item, UUID capture) {
        if (source == null || item == null || capture == null) return false;
        var sources = jdbc.query("SELECT id FROM reconciliation_sources WHERE owner_id = ? AND id = ? FOR UPDATE",
                (rs, row) -> rs.getObject(1, UUID.class), owner, source);
        if (sources.isEmpty()) return false;
        return !jdbc.query("SELECT c.id FROM reconciliation_captures c "
                + "JOIN synthetic_capture_provenance p ON p.owner_id = c.owner_id AND p.capture_id = c.id "
                + "JOIN synthetic_source_bindings b ON b.owner_id = c.owner_id AND b.source_id = c.source_id "
                + "WHERE c.owner_id = ? AND c.source_id = ? AND c.id = ? AND p.item_id = ? AND b.item_id = ? "
                + "AND NOT EXISTS (SELECT 1 FROM reconciliation_captures prior JOIN synthetic_capture_provenance prior_p "
                + "ON prior_p.owner_id = prior.owner_id AND prior_p.capture_id = prior.id "
                + "WHERE prior.owner_id = c.owner_id AND prior.source_id = c.source_id AND prior_p.item_id <> ?) FOR UPDATE OF c, b",
                (rs, row) -> rs.getObject(1, UUID.class), owner, source, capture, item, item, item).isEmpty();
    }
}
