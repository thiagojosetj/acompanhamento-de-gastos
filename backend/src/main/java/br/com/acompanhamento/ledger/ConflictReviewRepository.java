package br.com.acompanhamento.ledger;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Internal review operations; the owner must come from a trusted authenticated principal. */
@Repository
public class ConflictReviewRepository {
    private final JdbcTemplate jdbc;
    public ConflictReviewRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    public enum Action { ACKNOWLEDGE, REOPEN }
    public record Conflict(UUID id, UUID captureId, Long incomingAmountMinor, String currency,
                           LocalDate occurredOn, IdempotentCaptureRepository.State state, long revision) {
        @Override public String toString() { return "Conflict[redacted]"; }
    }

    public List<Conflict> findOpen(String owner) { return find(owner, "OPEN"); }

    public List<Conflict> findAcknowledged(String owner) { return find(owner, "ACKNOWLEDGED"); }

    private List<Conflict> find(String owner, String state) {
        if (owner == null || owner.isBlank()) throw new IllegalArgumentException("Invalid owner");
        return jdbc.query("SELECT id, capture_id, incoming_amount_minor, incoming_currency, incoming_occurred_on, incoming_state, revision "
                + "FROM reconciliation_conflicts WHERE owner_id = ? AND review_state = ? ORDER BY detected_at, id",
                (rs, row) -> new Conflict(rs.getObject("id", UUID.class), rs.getObject("capture_id", UUID.class),
                        rs.getObject("incoming_amount_minor", Long.class), rs.getString("incoming_currency"),
                        rs.getObject("incoming_occurred_on", LocalDate.class),
                        IdempotentCaptureRepository.State.valueOf(rs.getString("incoming_state")), rs.getLong("revision")), owner, state);
    }

    public record Review(Action action, long revision, java.time.Instant decidedAt) {
        @Override public String toString() { return "Review[redacted]"; }
    }

    public List<Review> history(String owner, UUID conflictId) {
        if (owner == null || owner.isBlank() || conflictId == null) throw new IllegalArgumentException("Invalid review request");
        return jdbc.query("SELECT action, revision, decided_at FROM reconciliation_conflict_reviews "
                + "WHERE owner_id = ? AND conflict_id = ? ORDER BY revision",
                (rs, row) -> new Review(Action.valueOf(rs.getString("action")), rs.getLong("revision"),
                        rs.getTimestamp("decided_at").toInstant()), owner, conflictId);
    }

    @Transactional
    public boolean decide(String owner, UUID conflictId, long revision, Action action, UUID eventId) {
        if (owner == null || owner.isBlank() || conflictId == null || revision < 0 || action == null || eventId == null) {
            throw new IllegalArgumentException("Invalid review request");
        }
        String from = action == Action.ACKNOWLEDGE ? "OPEN" : "ACKNOWLEDGED";
        String to = action == Action.ACKNOWLEDGE ? "ACKNOWLEDGED" : "OPEN";
        var updated = jdbc.query("UPDATE reconciliation_conflicts SET review_state = ?, revision = revision + 1 "
                + "WHERE owner_id = ? AND id = ? AND review_state = ? AND revision = ? RETURNING revision",
                (rs, row) -> rs.getLong(1), to, owner, conflictId, from, revision);
        if (updated.isEmpty()) return false;
        jdbc.update("INSERT INTO reconciliation_conflict_reviews (id, owner_id, conflict_id, revision, action) VALUES (?, ?, ?, ?, ?)",
                eventId, owner, conflictId, updated.getFirst(), action.name());
        return true;
    }
}
