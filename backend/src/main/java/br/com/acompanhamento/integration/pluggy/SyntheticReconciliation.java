package br.com.acompanhamento.integration.pluggy;

import br.com.acompanhamento.integration.pluggy.SyntheticBindings.Binding;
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

    public record ManualSelection(UUID id, long revision) {
        public ManualSelection {
            if (id == null || revision < 0) throw new SyntheticLoopbackFlow.FlowException();
        }
        @Override public String toString() { return "ManualSelection[redacted]"; }
    }

    @Transactional
    public boolean link(String owner, UUID source, Binding binding, UUID capture, ManualSelection manual, long revision) {
        SyntheticLoopbackFlow.authorize(owner);
        if (manual == null || lockManual(owner, manual.id()).filter(current -> current == manual.revision()).isEmpty()
                || !lockRevision(owner, source, binding, capture, revision, true)) return false;
        Boolean blocked = jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM synthetic_capture_rejections "
                + "WHERE owner_id = ? AND capture_id = ?) OR EXISTS (SELECT 1 FROM reconciliation_conflicts "
                + "WHERE owner_id = ? AND capture_id = ? AND review_state = 'OPEN') OR EXISTS "
                + "(SELECT 1 FROM reconciliation_links WHERE owner_id = ? AND capture_id = ? AND unlinked_at IS NULL)",
                Boolean.class, owner, capture, owner, capture, owner, capture);
        return !Boolean.TRUE.equals(blocked) && links.link(owner, UUID.randomUUID(), capture, manual.id());
    }

    @Transactional
    public boolean unlink(String owner, UUID source, Binding binding, UUID capture, long revision) {
        SyntheticLoopbackFlow.authorize(owner);
        if (capture == null) return false;
        var observed = links.activeLink(owner, capture);
        if (observed.isEmpty() || lockManual(owner, observed.get().manualId()).isEmpty()
                || !lockRevision(owner, source, binding, capture, revision, false)) return false;
        return links.unlinkIfUnchanged(owner, capture, observed.get());
    }

    @Transactional
    public boolean reject(String owner, UUID source, Binding binding, UUID capture, long revision) {
        SyntheticLoopbackFlow.authorize(owner);
        if (!lockRevision(owner, source, binding, capture, revision, true)) return false;
        int changed = jdbc.update("INSERT INTO synthetic_capture_rejections (owner_id, capture_id) "
                + "SELECT ?, ? WHERE NOT EXISTS (SELECT 1 FROM reconciliation_links "
                + "WHERE owner_id = ? AND capture_id = ? AND unlinked_at IS NULL) ON CONFLICT DO NOTHING",
                owner, capture, owner, capture);
        if (changed == 0) return false;
        recordDecision(owner, capture, revision, "REJECT");
        return true;
    }

    @Transactional
    public boolean reopen(String owner, UUID source, Binding binding, UUID capture, long revision) {
        SyntheticLoopbackFlow.authorize(owner);
        if (!lockRevision(owner, source, binding, capture, revision, false)) return false;
        int changed = jdbc.update("DELETE FROM synthetic_capture_rejections WHERE owner_id = ? AND capture_id = ?", owner, capture);
        if (changed == 0) return false;
        recordDecision(owner, capture, revision, "REOPEN");
        return true;
    }

    public record RejectionState(long revision, boolean rejected, boolean priorHistoryUnknown) {
        @Override public String toString() { return "RejectionState[redacted]"; }
    }

    @Transactional
    public Optional<RejectionState> rejectionState(String owner, UUID source, Binding binding, UUID capture) {
        SyntheticLoopbackFlow.authorize(owner);
        if (!lock(owner, source, binding, capture, false)) return Optional.empty();
        return jdbc.query("SELECT p.decision_revision, EXISTS (SELECT 1 FROM synthetic_capture_rejections r "
                + "WHERE r.owner_id = p.owner_id AND r.capture_id = p.capture_id), p.prior_decision_history_unknown FROM synthetic_capture_provenance p "
                + "WHERE p.owner_id = ? AND p.capture_id = ?", (rs, row) -> new RejectionState(rs.getLong(1), rs.getBoolean(2), rs.getBoolean(3)),
                owner, capture).stream().findFirst();
    }

    private boolean lockRevision(String owner, UUID source, Binding binding, UUID capture, long revision, boolean newDecision) {
        if (revision < 0 || revision == Long.MAX_VALUE || !lock(owner, source, binding, capture, newDecision)) return false;
        Long current = jdbc.queryForObject("SELECT decision_revision FROM synthetic_capture_provenance WHERE owner_id = ? AND capture_id = ?",
                Long.class, owner, capture);
        return current != null && current == revision;
    }

    private void recordDecision(String owner, UUID capture, long revision, String action) {
        int advanced = jdbc.update("UPDATE synthetic_capture_provenance SET decision_revision = ? "
                + "WHERE owner_id = ? AND capture_id = ? AND decision_revision = ?", revision + 1, owner, capture, revision);
        if (advanced != 1) throw new SyntheticLoopbackFlow.FlowException();
        int recorded = jdbc.update("INSERT INTO synthetic_decision_events (owner_id, capture_id, revision, action) VALUES (?, ?, ?, ?)",
                owner, capture, revision + 1, action);
        if (recorded != 1) throw new SyntheticLoopbackFlow.FlowException();
    }

    private Optional<Long> lockManual(String owner, UUID manual) {
        return jdbc.query("SELECT revision FROM manual_transactions WHERE owner_id = ? AND id = ? AND deleted_at IS NULL FOR UPDATE",
                (rs, row) -> rs.getLong(1), owner, manual).stream().findFirst();
    }

    // An old decision may be reversed against the current binding without attributing the capture to it.
    private boolean lock(String owner, UUID source, Binding binding, UUID capture, boolean newDecision) {
        if (source == null || binding == null || capture == null) return false;
        // A transaction-wide snapshot could hide a newly committed conflict even after taking this lock.
        var sources = jdbc.query("SELECT id FROM reconciliation_sources WHERE owner_id = ? AND id = ? "
                + "AND current_setting('transaction_isolation') = 'read committed' FOR UPDATE",
                (rs, row) -> rs.getObject(1, UUID.class), owner, source);
        if (sources.isEmpty()) return false;
        return !jdbc.query("""
                SELECT c.id FROM reconciliation_captures c
                JOIN synthetic_capture_provenance p ON p.owner_id = c.owner_id AND p.capture_id = c.id
                JOIN synthetic_source_bindings b ON b.owner_id = c.owner_id AND b.source_id = c.source_id
                WHERE c.owner_id = ? AND c.source_id = ? AND c.id = ? AND b.item_id = ? AND b.item_generation = ?
                  AND p.reader IS DISTINCT FROM 'SANDBOX'
                  AND (NOT ? OR (p.reader = 'PERSONAL' AND p.item_id = b.item_id AND p.item_generation = b.item_generation
                      AND EXISTS (SELECT 1 FROM synthetic_reviewed_bindings r WHERE r.owner_id = b.owner_id
                          AND r.source_id = b.source_id AND r.item_generation = b.item_generation)))
                FOR UPDATE OF b, c, p
                """, (rs, row) -> rs.getObject(1, UUID.class),
                owner, source, capture, binding.item(), binding.generation(), newDecision).isEmpty();
    }
}
