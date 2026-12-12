package br.com.acompanhamento.ledger;

import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Internal reviewed links; callers must supply an authenticated owner. */
@Repository
public class ReconciliationRepository {
    private final JdbcTemplate jdbc;

    public ReconciliationRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional
    public boolean link(String owner, UUID linkId, UUID captureId, UUID manualId) {
        var manual = jdbc.query("SELECT id FROM manual_transactions WHERE owner_id = ? AND id = ? AND deleted_at IS NULL FOR UPDATE",
                (rs, row) -> rs.getObject(1, UUID.class), owner, manualId);
        if (manual.isEmpty()) return false;
        if (!lockSource(owner, captureId)) return false;
        Boolean blocked = jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM synthetic_capture_provenance p "
                + "WHERE p.owner_id = ? AND p.capture_id = ? AND (EXISTS (SELECT 1 FROM synthetic_capture_rejections r "
                + "WHERE r.owner_id = p.owner_id AND r.capture_id = p.capture_id) OR EXISTS "
                + "(SELECT 1 FROM reconciliation_conflicts c WHERE c.owner_id = p.owner_id AND c.capture_id = p.capture_id "
                + "AND c.review_state = 'OPEN')))", Boolean.class, owner, captureId);
        if (Boolean.TRUE.equals(blocked)) return false;
        Boolean eligible = jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1 FROM reconciliation_captures c
                    LEFT JOIN synthetic_source_bindings b ON b.owner_id = c.owner_id AND b.source_id = c.source_id
                    LEFT JOIN synthetic_capture_provenance p ON p.owner_id = c.owner_id AND p.capture_id = c.id
                    WHERE c.owner_id = ? AND c.id = ? AND (
                        (b.owner_id IS NULL AND p.owner_id IS NULL) OR
                        (p.reader = 'PERSONAL' AND EXISTS (
                            SELECT 1 FROM synthetic_reviewed_bindings r
                            WHERE r.owner_id = c.owner_id AND r.source_id = c.source_id
                              AND r.item_id = p.item_id AND r.item_generation = p.item_generation))))
                """, Boolean.class, owner, captureId);
        if (!Boolean.TRUE.equals(eligible)) return false;
        return jdbc.update("INSERT INTO reconciliation_links (id, owner_id, capture_id, manual_transaction_id) "
                + "SELECT ?, ?, id, ? FROM reconciliation_captures WHERE owner_id = ? AND id = ? "
                + "ON CONFLICT (owner_id, capture_id) WHERE unlinked_at IS NULL DO NOTHING",
                linkId, owner, manualId, owner, captureId) == 1;
    }

    public record ActiveLink(UUID id, UUID manualId) {
        @Override public String toString() { return "ActiveLink[redacted]"; }
    }

    public Optional<ActiveLink> activeLink(String owner, UUID captureId) {
        return jdbc.query("SELECT id, manual_transaction_id FROM reconciliation_links "
                + "WHERE owner_id = ? AND capture_id = ? AND unlinked_at IS NULL",
                (rs, row) -> new ActiveLink(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class)), owner, captureId)
                .stream().findFirst();
    }

    @Transactional
    public boolean unlink(String owner, UUID captureId) {
        var observed = activeLink(owner, captureId);
        return observed.isPresent() && unlinkIfUnchanged(owner, captureId, observed.get());
    }

    @Transactional
    public boolean unlinkIfUnchanged(String owner, UUID captureId, ActiveLink observed) {
        if (observed == null) return false;
        var manual = jdbc.query("SELECT id FROM manual_transactions WHERE owner_id = ? AND id = ? FOR UPDATE",
                (rs, row) -> rs.getObject(1, UUID.class), owner, observed.manualId());
        if (manual.isEmpty() || !lockSource(owner, captureId)) return false;
        // A replacement can point to the very same manual transaction.
        return jdbc.update("UPDATE reconciliation_links SET unlinked_at = GREATEST(linked_at, clock_timestamp()) "
                + "WHERE owner_id = ? AND capture_id = ? AND id = ? AND manual_transaction_id = ? AND unlinked_at IS NULL",
                owner, captureId, observed.id(), observed.manualId()) == 1;
    }

    // A first binding can be created while we wait, even for a capture without provenance.
    // The next statement must see that commit, so require a fresh snapshot per statement.
    private boolean lockSource(String owner, UUID captureId) {
        return !jdbc.query("SELECT s.id FROM reconciliation_sources s JOIN reconciliation_captures c "
                + "ON c.owner_id = s.owner_id AND c.source_id = s.id WHERE c.owner_id = ? AND c.id = ? "
                + "AND current_setting('transaction_isolation') = 'read committed' FOR UPDATE OF s",
                (rs, row) -> rs.getObject(1, UUID.class), owner, captureId).isEmpty();
    }
}
