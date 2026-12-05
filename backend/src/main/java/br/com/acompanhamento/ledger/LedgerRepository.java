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
        jdbc.update("INSERT INTO manual_transactions (id, request_id, owner_id, occurred_on, description, amount_minor, kind, "
                + "original_occurred_on, original_description, original_amount_minor, original_kind) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT (owner_id, request_id) WHERE request_id IS NOT NULL DO NOTHING",
                id, requestId, owner, Date.valueOf(date), description, amountMinor, kind.name(),
                Date.valueOf(date), description, amountMinor, kind.name());
        return jdbc.queryForObject("SELECT id, original_occurred_on, original_description, original_amount_minor, original_kind, deleted_at FROM manual_transactions "
                + "WHERE owner_id = ? AND request_id = ?", (rs, row) -> {
                    if (rs.getTimestamp("deleted_at") != null || !date.equals(rs.getDate("original_occurred_on").toLocalDate())
                            || !description.equals(rs.getString("original_description")) || amountMinor != rs.getLong("original_amount_minor")
                            || !kind.name().equals(rs.getString("original_kind"))) {
                        throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT);
                    }
                    return rs.getObject("id", UUID.class);
                }, owner, requestId);
    }

    public List<Entry> findMonth(String owner, YearMonth month) {
        return jdbc.query("SELECT id, occurred_on, description, amount_minor, kind, revision, category_id, account_id FROM manual_transactions "
                + "WHERE owner_id = ? AND occurred_on >= ? AND occurred_on < ? AND deleted_at IS NULL ORDER BY occurred_on DESC, id",
                (rs, row) -> new Entry(rs.getObject("id", UUID.class), rs.getDate("occurred_on").toLocalDate(),
                        rs.getString("description"), rs.getLong("amount_minor"), Transaction.Kind.valueOf(rs.getString("kind")), Transaction.Status.CONFIRMED, rs.getLong("revision"), rs.getObject("category_id", UUID.class), rs.getObject("account_id", UUID.class)),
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

    @org.springframework.transaction.annotation.Transactional
    public boolean update(UUID id, String owner, long revision, LocalDate date, String description,
            long amountMinor, Transaction.Kind kind) {
        List<Long> revisions = jdbc.query("SELECT revision FROM manual_transactions "
                + "WHERE id = ? AND owner_id = ? AND deleted_at IS NULL FOR UPDATE",
                (rs, row) -> rs.getLong("revision"), id, owner);
        if (revisions.isEmpty()) return false;
        boolean linked = Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM reconciliation_links "
                + "WHERE owner_id = ? AND manual_transaction_id = ? AND unlinked_at IS NULL)", Boolean.class, owner, id));
        if (revisions.get(0) != revision || linked || revision == Long.MAX_VALUE) {
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT);
        }
        jdbc.update("UPDATE manual_transactions SET occurred_on = ?, description = ?, amount_minor = ?, kind = ?, revision = revision + 1 "
                + "WHERE id = ? AND owner_id = ?", Date.valueOf(date), description, amountMinor, kind.name(), id, owner);
        return true;
    }

    public record Entry(UUID id, LocalDate date, String description, long amountMinor, Transaction.Kind kind, Transaction.Status status, long revision, UUID categoryId, UUID accountId) { }
}
