package br.com.acompanhamento.ledger;

import br.com.acompanhamento.domain.Transaction;
import java.sql.Date;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class LedgerRepository {
    private final JdbcTemplate jdbc;

    public LedgerRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public UUID insert(UUID id, UUID requestId, String owner, LocalDate date, String description,
            long amountMinor, Transaction.Kind kind) {
        jdbc.update("INSERT INTO manual_transactions (id, request_id, owner_id, occurred_on, description, amount_minor, kind) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?) ON CONFLICT (owner_id, request_id) WHERE request_id IS NOT NULL DO NOTHING",
                id, requestId, owner, Date.valueOf(date), description, amountMinor, kind.name());
        return jdbc.queryForObject("SELECT id, occurred_on, description, amount_minor, kind, deleted_at FROM manual_transactions "
                + "WHERE owner_id = ? AND request_id = ?", (rs, row) -> {
                    if (rs.getTimestamp("deleted_at") != null || !date.equals(rs.getDate("occurred_on").toLocalDate())
                            || !description.equals(rs.getString("description")) || amountMinor != rs.getLong("amount_minor")
                            || !kind.name().equals(rs.getString("kind"))) {
                        throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT);
                    }
                    return rs.getObject("id", UUID.class);
                }, owner, requestId);
    }

    public List<Entry> findMonth(String owner, YearMonth month) {
        return jdbc.query("SELECT id, occurred_on, description, amount_minor, kind FROM manual_transactions "
                + "WHERE owner_id = ? AND occurred_on >= ? AND occurred_on < ? AND deleted_at IS NULL ORDER BY occurred_on DESC, id",
                (rs, row) -> new Entry(rs.getObject("id", UUID.class), rs.getDate("occurred_on").toLocalDate(),
                        rs.getString("description"), rs.getLong("amount_minor"), Transaction.Kind.valueOf(rs.getString("kind")), Transaction.Status.CONFIRMED),
                owner, Date.valueOf(month.atDay(1)), Date.valueOf(month.plusMonths(1).atDay(1)));
    }

    @org.springframework.transaction.annotation.Transactional
    public boolean delete(UUID id, String owner) {
        int updated = jdbc.update("UPDATE manual_transactions SET deleted_at = CURRENT_TIMESTAMP WHERE id = ? AND owner_id = ? AND deleted_at IS NULL", id, owner);
        if (updated == 0) return false;
        jdbc.update("UPDATE reconciliation_links SET unlinked_at = GREATEST(linked_at, clock_timestamp()) "
                + "WHERE owner_id = ? AND manual_transaction_id = ? AND unlinked_at IS NULL", owner, id);
        return true;
    }

    public record Entry(UUID id, LocalDate date, String description, long amountMinor, Transaction.Kind kind, Transaction.Status status) { }
}
