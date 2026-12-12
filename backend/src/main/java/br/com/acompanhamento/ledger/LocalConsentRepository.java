package br.com.acompanhamento.ledger;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Internal local gate only. The caller must authenticate the owner and establish consent. */
@Repository
public class LocalConsentRepository {
    private final JdbcTemplate jdbc;

    public LocalConsentRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public boolean activate(String owner, UUID source, long expectedRevision, Instant expiresAt) {
        if (expiresAt == null || expectedRevision < 0) return false;
        return jdbc.update("UPDATE reconciliation_sources SET local_consent_active = true, "
                + "local_consent_granted_at = statement_timestamp(), local_consent_expires_at = ?, "
                + "local_consent_revision = local_consent_revision + 1 "
                + "WHERE owner_id = ? AND id = ? AND local_consent_revision = ? AND ? > statement_timestamp()",
                Timestamp.from(expiresAt), owner, source, expectedRevision, Timestamp.from(expiresAt)) == 1;
    }

    public boolean revoke(String owner, UUID source) {
        return jdbc.update("UPDATE reconciliation_sources SET local_consent_active = false, "
                + "local_consent_revision = local_consent_revision + 1 WHERE owner_id = ? AND id = ?", owner, source) == 1;
    }

    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public boolean lockForBatch(String owner, UUID source, long expectedRevision) {
        if (owner == null || owner.isBlank() || source == null || expectedRevision < 0) return false;
        // Checks after the lock must see evidence or bindings committed by the previous writer.
        return !jdbc.query("SELECT id FROM reconciliation_sources WHERE owner_id = ? AND id = ? "
                + "AND current_setting('transaction_isolation') = 'read committed' "
                + "AND local_consent_revision = ? AND local_consent_active "
                + "AND local_consent_expires_at > clock_timestamp() FOR UPDATE",
                (rs, row) -> rs.getObject(1, UUID.class), owner, source, expectedRevision).isEmpty();
    }

    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    boolean lockForUnboundBatch(String owner, UUID source, long expectedRevision) {
        // The binding may have changed while waiting for the source. Read it in a fresh statement.
        if (!lockForBatch(owner, source, expectedRevision)) return false;
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT NOT EXISTS (SELECT 1 FROM synthetic_source_bindings "
                + "WHERE owner_id = ? AND source_id = ?)", Boolean.class, owner, source));
    }

    @Transactional
    public boolean saveCapture(String owner, UUID source, long expectedRevision, UUID capture) {
        var allowed = jdbc.query("SELECT id FROM reconciliation_sources WHERE owner_id = ? AND id = ? "
                + "AND local_consent_revision = ? AND local_consent_active "
                + "AND local_consent_expires_at > clock_timestamp() FOR UPDATE",
                (rs, row) -> rs.getObject(1, UUID.class), owner, source, expectedRevision);
        if (allowed.isEmpty()) return false;
        return jdbc.update("INSERT INTO reconciliation_captures (id, owner_id, source_id) "
                + "SELECT ?, owner_id, id FROM reconciliation_sources WHERE owner_id = ? AND id = ? "
                + "AND local_consent_revision = ? AND local_consent_active AND local_consent_expires_at > clock_timestamp()",
                capture, owner, source, expectedRevision) == 1;
    }
}
