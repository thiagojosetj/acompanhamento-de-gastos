package br.com.acompanhamento.ledger;

import br.com.acompanhamento.domain.Transaction;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.stereotype.Repository;

@Repository
public class LedgerRepository {
    private final JdbcTemplate jdbc;

    public LedgerRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @org.springframework.transaction.annotation.Transactional
    public UUID insert(UUID id, UUID requestId, String owner, LocalDate date, String description,
            long amountMinor, Transaction.Kind kind) {
        return insert(id, requestId, owner, date, description, amountMinor, kind, null);
    }

    @org.springframework.transaction.annotation.Transactional
    public UUID insert(UUID id, UUID requestId, String owner, LocalDate date, String description,
            long amountMinor, Transaction.Kind kind, UUID accountId) {
        // Individual creates and imported rows use the same request identity lock.
        LedgerOperationController.lock(jdbc, owner, requestId);
        LedgerOperationController.rejectOtherReservations(jdbc, owner, requestId, "none");
        Boolean unavailable = jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM ledger_operations WHERE owner_id = ? AND id = ? "
                + "AND (status <> 'APPLIED' OR action IS DISTINCT FROM 'CREATE'))", Boolean.class, owner, requestId);
        if (Boolean.TRUE.equals(unavailable)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        jdbc.update("INSERT INTO manual_transactions (id, request_id, owner_id, occurred_on, description, amount_minor, kind, "
                + "original_occurred_on, original_description, original_amount_minor, original_kind, account_id) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT (owner_id, request_id) WHERE request_id IS NOT NULL DO NOTHING",
                id, requestId, owner, date, description, amountMinor, kind.name(),
                date, description, amountMinor, kind.name(), accountId);
        return jdbc.queryForObject("SELECT id, original_occurred_on, original_description, original_amount_minor, original_kind, deleted_at FROM manual_transactions "
                + "WHERE owner_id = ? AND request_id = ?", (rs, row) -> {
                    if (rs.getTimestamp("deleted_at") != null || !date.equals(rs.getObject("original_occurred_on", LocalDate.class))
                            || !description.equals(rs.getString("original_description")) || amountMinor != rs.getLong("original_amount_minor")
                            || !kind.name().equals(rs.getString("original_kind"))) {
                        throw new ResponseStatusException(HttpStatus.CONFLICT);
                    }
                    return rs.getObject("id", UUID.class);
                }, owner, requestId);
    }

    public List<Entry> findMonth(String owner, YearMonth month) {
        return jdbc.query("SELECT t.id, t.occurred_on, t.description, t.amount_minor, t.kind, t.revision, t.category_id, t.account_id, "
                + "c.name AS category_name, c.parent_id, p.name AS parent_name FROM manual_transactions t "
                + "LEFT JOIN manual_categories c ON c.owner_id = t.owner_id AND c.id = t.category_id "
                + "LEFT JOIN manual_categories p ON p.owner_id = c.owner_id AND p.id = c.parent_id "
                + "WHERE t.owner_id = ? AND t.occurred_on >= ? AND t.occurred_on < ? AND t.deleted_at IS NULL ORDER BY t.occurred_on DESC, t.id",
                (rs, row) -> new Entry(rs.getObject("id", UUID.class), rs.getObject("occurred_on", LocalDate.class),
                        rs.getString("description"), rs.getLong("amount_minor"), Transaction.Kind.valueOf(rs.getString("kind")), Transaction.Status.CONFIRMED, rs.getLong("revision"), rs.getObject("category_id", UUID.class), rs.getObject("account_id", UUID.class),
                        rs.getString("category_name"), rs.getObject("parent_id", UUID.class), rs.getString("parent_name")),
                owner, month.atDay(1), month.plusMonths(1).atDay(1));
    }

    /** Grouped amounts stay numeric until the domain checks the long range. */
    public record EvolutionAmount(YearMonth month, String kind, java.math.BigDecimal amount) {
        @Override public String toString() { return "EvolutionAmount[redacted]"; }
    }

    public List<EvolutionAmount> findEvolutionAmounts(String owner, LocalDate start, LocalDate endExclusive) {
        return jdbc.query("""
                SELECT date_trunc('month', occurred_on::timestamp)::date AS month, kind, sum(amount_minor) AS amount
                FROM manual_transactions
                WHERE owner_id = ? AND occurred_on >= ? AND occurred_on < ? AND deleted_at IS NULL
                GROUP BY 1, 2
                UNION ALL
                SELECT date_trunc('month', occurred_on::timestamp)::date AS month, 'REFUND' AS kind, sum(amount_minor) AS amount
                FROM manual_refunds
                WHERE owner_id = ? AND occurred_on >= ? AND occurred_on < ? AND voided_at IS NULL
                GROUP BY 1
                """, (rs, row) -> new EvolutionAmount(YearMonth.from(rs.getObject("month", LocalDate.class)),
                        rs.getString("kind"), rs.getBigDecimal("amount")),
                owner, start, endExclusive, owner, start, endExclusive);
    }

    public List<Budget> findBudgets(String owner, YearMonth month) {
        return jdbc.query("SELECT c.id, c.name, c.parent_id, p.name AS parent_name, b.amount_minor, b.revision "
                + "FROM manual_categories c LEFT JOIN manual_categories p ON p.owner_id = c.owner_id AND p.id = c.parent_id "
                + "LEFT JOIN monthly_category_budgets b ON b.owner_id = c.owner_id AND b.category_id = c.id AND b.budget_month = ? "
                + "WHERE c.owner_id = ? ORDER BY c.name, c.id",
                (rs, row) -> new Budget(rs.getObject("id", UUID.class), rs.getString("name"), rs.getObject("parent_id", UUID.class),
                        rs.getString("parent_name"), rs.getObject("amount_minor", Long.class), rs.getObject("revision", Long.class)),
                month.atDay(1), owner);
    }

    public List<Refund> findRefunds(String owner, YearMonth month) {
        return jdbc.query("SELECT r.id, r.original_id, r.occurred_on, r.original_description, r.amount_minor, r.category_id, "
                + "c.name, c.parent_id, p.name, r.voided_at IS NOT NULL, r.original_date, r.original_amount_minor, r.original_kind, t.account_id "
                + "FROM manual_refunds r JOIN manual_transactions t ON t.owner_id = r.owner_id AND t.id = r.original_id "
                + "LEFT JOIN manual_categories c ON c.owner_id = r.owner_id AND c.id = r.category_id "
                + "LEFT JOIN manual_categories p ON p.owner_id = c.owner_id AND p.id = c.parent_id "
                + "WHERE r.owner_id = ? AND r.occurred_on >= ? AND r.occurred_on < ? ORDER BY r.occurred_on DESC, r.id",
                (rs, row) -> new Refund(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getObject(3, LocalDate.class),
                        rs.getString(4), rs.getLong(5), rs.getObject(6, UUID.class), rs.getString(7), rs.getObject(8, UUID.class),
                        rs.getString(9), rs.getBoolean(10), rs.getObject(11, LocalDate.class), rs.getLong(12), rs.getString(13),
                        rs.getObject("account_id", UUID.class)),
                owner, month.atDay(1), month.plusMonths(1).atDay(1));
    }

    public Map<UUID, AccountLabel> findAccountLabels(String owner) {
        Map<UUID, AccountLabel> labels = new HashMap<>();
        jdbc.query("SELECT id, name, kind FROM manual_accounts WHERE owner_id = ?", rs -> {
            labels.put(rs.getObject("id", UUID.class), new AccountLabel(rs.getString("name"), rs.getString("kind")));
        }, owner);
        return labels;
    }

    @org.springframework.transaction.annotation.Transactional
    public boolean delete(UUID id, String owner) {
        LedgerWriteIsolation.requireFreshStatements(jdbc);
        var locked = jdbc.query("SELECT id FROM manual_transactions WHERE id = ? AND owner_id = ? AND deleted_at IS NULL FOR UPDATE", (rs, row) -> rs.getObject(1, UUID.class), id, owner);
        if (locked.isEmpty()) return false;
        // Lock synthetic sources in a stable order before unlink triggers update decision history.
        jdbc.query("SELECT s.id FROM reconciliation_sources s WHERE s.owner_id = ? AND EXISTS "
                + "(SELECT 1 FROM reconciliation_captures c JOIN synthetic_capture_provenance p "
                + "ON p.owner_id = c.owner_id AND p.capture_id = c.id JOIN reconciliation_links l "
                + "ON l.owner_id = c.owner_id AND l.capture_id = c.id WHERE c.owner_id = s.owner_id "
                + "AND c.source_id = s.id AND l.manual_transaction_id = ? AND l.unlinked_at IS NULL) "
                + "ORDER BY s.id FOR UPDATE OF s", (rs, row) -> rs.getObject(1, UUID.class), owner, id);
        if (Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM manual_refunds WHERE owner_id = ? AND original_id = ? AND voided_at IS NULL)", Boolean.class, owner, id))) throw new ResponseStatusException(HttpStatus.CONFLICT);
        if (Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM transfer_members WHERE owner_id = ? AND transaction_id = ? AND unlinked_at IS NULL)", Boolean.class, owner, id))) throw new ResponseStatusException(HttpStatus.CONFLICT);
        boolean linkedInstallment = Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM installment_links WHERE owner_id = ? AND manual_transaction_id = ? AND unlinked_at IS NULL) OR EXISTS (SELECT 1 FROM manual_invoice_items WHERE owner_id = ? AND transaction_id = ? AND unlinked_at IS NULL) OR EXISTS (SELECT 1 FROM manual_invoice_payments WHERE owner_id = ? AND transaction_id = ? AND unlinked_at IS NULL)", Boolean.class, owner, id, owner, id, owner, id));
        if (linkedInstallment) throw new ResponseStatusException(HttpStatus.CONFLICT);
        int updated = jdbc.update("UPDATE manual_transactions SET deleted_at = CURRENT_TIMESTAMP WHERE id = ? AND owner_id = ? AND deleted_at IS NULL", id, owner);
        if (updated == 0) return false;
        jdbc.update("UPDATE reconciliation_links SET unlinked_at = GREATEST(linked_at, clock_timestamp()) "
                + "WHERE owner_id = ? AND manual_transaction_id = ? AND unlinked_at IS NULL", owner, id);
        return true;
    }

    @org.springframework.transaction.annotation.Transactional
    public boolean update(UUID id, String owner, long revision, LocalDate date, String description,
            long amountMinor, Transaction.Kind kind) {
        LedgerWriteIsolation.requireFreshStatements(jdbc);
        List<Long> revisions = jdbc.query("SELECT revision FROM manual_transactions "
                + "WHERE id = ? AND owner_id = ? AND deleted_at IS NULL FOR UPDATE",
                (rs, row) -> rs.getLong("revision"), id, owner);
        if (revisions.isEmpty()) return false;
        if (Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM manual_refunds WHERE owner_id = ? AND original_id = ? AND voided_at IS NULL)", Boolean.class, owner, id))) throw new ResponseStatusException(HttpStatus.CONFLICT);
        if (Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM transfer_members WHERE owner_id = ? AND transaction_id = ? AND unlinked_at IS NULL)", Boolean.class, owner, id))) throw new ResponseStatusException(HttpStatus.CONFLICT);
        boolean linked = Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM reconciliation_links "
                + "WHERE owner_id = ? AND manual_transaction_id = ? AND unlinked_at IS NULL) OR EXISTS (SELECT 1 FROM installment_links WHERE owner_id = ? AND manual_transaction_id = ? AND unlinked_at IS NULL) OR EXISTS (SELECT 1 FROM manual_invoice_items WHERE owner_id = ? AND transaction_id = ? AND unlinked_at IS NULL) OR EXISTS (SELECT 1 FROM manual_invoice_payments WHERE owner_id = ? AND transaction_id = ? AND unlinked_at IS NULL)", Boolean.class, owner, id, owner, id, owner, id, owner, id));
        if (revisions.get(0) != revision || linked || revision == Long.MAX_VALUE) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        jdbc.update("UPDATE manual_transactions SET occurred_on = ?, description = ?, amount_minor = ?, kind = ?, revision = revision + 1 "
                + "WHERE id = ? AND owner_id = ?", date, description, amountMinor, kind.name(), id, owner);
        return true;
    }

    record ImportRow(UUID id, UUID requestId, ManualCsv.Row row) {
        @Override public String toString() { return "ImportRow[redacted]"; }
    }

    /** Called under the import lock, in the same transaction as the receipt. */
    @org.springframework.transaction.annotation.Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    void insertImports(String owner, UUID operation, List<ImportRow> pending) {
        var requests = pending.stream().map(ImportRow::requestId).toList();
        if (requests.contains(operation) || new java.util.HashSet<>(requests).size() != requests.size()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        LedgerWriteIsolation.lockRequests(jdbc, owner, requests);
        // A separate statement sees reservations committed while the locks were being acquired.
        rejectReservedImports(owner, requests);

        var parameters = new ArrayList<Object>();
        for (var item : pending) {
            var row = item.row();
            Collections.addAll(parameters, item.id(), item.requestId(), row.id(), row.date(), row.description(),
                    row.amountMinor(), row.kind().name(), row.accountId());
        }
        parameters.add(owner);
        String values = String.join(", ", Collections.nCopies(pending.size(),
                "(?::uuid, ?::uuid, ?::text, ?::date, ?::text, ?::bigint, ?::text, ?::uuid)"));
        int written = jdbc.update("""
                WITH input_rows(id, request_id, external_id, occurred_on, description, amount_minor, kind, account_id)
                    AS (VALUES %s),
                created AS (
                    INSERT INTO manual_transactions (id, request_id, owner_id, occurred_on, description, amount_minor,
                            kind, original_occurred_on, original_description, original_amount_minor, original_kind, account_id)
                    SELECT id, request_id, ?, occurred_on, description, amount_minor, kind,
                           occurred_on, description, amount_minor, kind, account_id
                    FROM input_rows
                    RETURNING id, owner_id
                )
                INSERT INTO manual_csv_rows (owner_id, external_id, transaction_id)
                SELECT c.owner_id, i.external_id, c.id FROM created c JOIN input_rows i USING (id)
                """.formatted(values), parameters.toArray());
        if (written != pending.size()) throw new ResponseStatusException(HttpStatus.CONFLICT);
    }

    private void rejectReservedImports(String owner, List<UUID> requests) {
        String values = String.join(", ", Collections.nCopies(requests.size(), "(?::uuid)"));
        var parameters = new ArrayList<Object>(requests);
        Collections.addAll(parameters, owner, owner, owner, owner);
        Boolean reserved = jdbc.queryForObject("""
                WITH proposed(id) AS (VALUES %s)
                SELECT EXISTS (SELECT 1 FROM proposed p JOIN category_operation_reservations r ON r.operation_id = p.id WHERE r.owner_id = ?)
                    OR EXISTS (SELECT 1 FROM proposed p JOIN budget_operation_reservations r ON r.operation_id = p.id WHERE r.owner_id = ?)
                    OR EXISTS (SELECT 1 FROM proposed p JOIN ledger_operations o ON o.id = p.id WHERE o.owner_id = ?)
                    OR EXISTS (SELECT 1 FROM proposed p JOIN manual_transactions t ON t.request_id = p.id WHERE t.owner_id = ?)
                """.formatted(values), Boolean.class, parameters.toArray());
        if (!Boolean.FALSE.equals(reserved)) throw new ResponseStatusException(HttpStatus.CONFLICT);
    }

    public record Entry(UUID id, LocalDate date, String description, long amountMinor, Transaction.Kind kind, Transaction.Status status, long revision, UUID categoryId, UUID accountId,
            String categoryName, UUID parentCategoryId, String parentCategoryName) {
        @Override public String toString() { return "Entry[redacted]"; }
    }
    public record Budget(UUID categoryId, String categoryName, UUID parentId, String parentName, Long amountMinor, Long revision) {
        @Override public String toString() { return "Budget[redacted]"; }
    }
    public record AccountLabel(String name, String kind) {
        @Override public String toString() { return "AccountLabel[redacted]"; }
    }
    public record Refund(UUID id, UUID originalId, LocalDate date, String originalDescription, long amountMinor, UUID categoryId,
            String categoryName, UUID parentCategoryId, String parentCategoryName, boolean voided, LocalDate originalDate,
            long originalAmountMinor, String originalKind, @com.fasterxml.jackson.annotation.JsonIgnore UUID accountId) {
        @Override public String toString() { return "Refund[redacted]"; }
    }
}
