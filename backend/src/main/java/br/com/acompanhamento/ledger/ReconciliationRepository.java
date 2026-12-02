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
        return jdbc.update("INSERT INTO reconciliation_links (id, owner_id, capture_id, manual_transaction_id) "
                + "SELECT ?, ?, id, ? FROM reconciliation_captures WHERE owner_id = ? AND id = ? "
                + "ON CONFLICT (owner_id, capture_id) WHERE unlinked_at IS NULL DO NOTHING",
                linkId, owner, manualId, owner, captureId) == 1;
    }

    @Transactional
    public boolean unlink(String owner, UUID captureId) {
        return jdbc.update("UPDATE reconciliation_links SET unlinked_at = GREATEST(linked_at, clock_timestamp()) "
                + "WHERE owner_id = ? AND capture_id = ? AND unlinked_at IS NULL", owner, captureId) == 1;
    }
}
