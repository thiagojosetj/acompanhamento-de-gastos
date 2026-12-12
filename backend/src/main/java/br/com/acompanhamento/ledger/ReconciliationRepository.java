package br.com.acompanhamento.ledger;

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
        lockSyntheticSource(owner, captureId);
        Boolean blocked = jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM synthetic_capture_provenance p "
                + "WHERE p.owner_id = ? AND p.capture_id = ? AND (EXISTS (SELECT 1 FROM synthetic_capture_rejections r "
                + "WHERE r.owner_id = p.owner_id AND r.capture_id = p.capture_id) OR EXISTS "
                + "(SELECT 1 FROM reconciliation_conflicts c WHERE c.owner_id = p.owner_id AND c.capture_id = p.capture_id "
                + "AND c.review_state = 'OPEN')))", Boolean.class, owner, captureId);
        if (Boolean.TRUE.equals(blocked)) return false;
        return jdbc.update("INSERT INTO reconciliation_links (id, owner_id, capture_id, manual_transaction_id) "
                + "SELECT ?, ?, id, ? FROM reconciliation_captures WHERE owner_id = ? AND id = ? "
                + "ON CONFLICT (owner_id, capture_id) WHERE unlinked_at IS NULL DO NOTHING",
                linkId, owner, manualId, owner, captureId) == 1;
    }

    @Transactional
    public boolean unlink(String owner, UUID captureId) {
        var manuals = jdbc.query("SELECT manual_transaction_id FROM reconciliation_links "
                + "WHERE owner_id = ? AND capture_id = ? AND unlinked_at IS NULL",
                (rs, row) -> rs.getObject(1, UUID.class), owner, captureId);
        if (manuals.size() != 1) return false;
        var manual = jdbc.query("SELECT id FROM manual_transactions WHERE owner_id = ? AND id = ? FOR UPDATE",
                (rs, row) -> rs.getObject(1, UUID.class), owner, manuals.getFirst());
        if (manual.isEmpty()) return false;
        lockSyntheticSource(owner, captureId);
        return jdbc.update("UPDATE reconciliation_links SET unlinked_at = GREATEST(linked_at, clock_timestamp()) "
                + "WHERE owner_id = ? AND capture_id = ? AND manual_transaction_id = ? AND unlinked_at IS NULL",
                owner, captureId, manuals.getFirst()) == 1;
    }

    private void lockSyntheticSource(String owner, UUID captureId) {
        jdbc.query("SELECT s.id FROM reconciliation_sources s JOIN reconciliation_captures c "
                + "ON c.owner_id = s.owner_id AND c.source_id = s.id JOIN synthetic_capture_provenance p "
                + "ON p.owner_id = c.owner_id AND p.capture_id = c.id WHERE c.owner_id = ? AND c.id = ? FOR UPDATE OF s",
                (rs, row) -> rs.getObject(1, UUID.class), owner, captureId);
    }
}
