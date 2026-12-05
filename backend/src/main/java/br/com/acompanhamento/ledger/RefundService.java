package br.com.acompanhamento.ledger;

import java.security.Principal;
import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class RefundService {
    private final JdbcTemplate jdbc;
    public RefundService(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    public record Input(String action, UUID originalId, Long revision, LocalDate date, Long amountMinor, UUID refundId) {
        @Override public String toString() { return "Input[redacted]"; }
    }
    private record Original(LocalDate date, long amount, String kind, long revision, UUID category, String description) { @Override public String toString() { return "Original[redacted]"; } }
    public record Candidate(UUID id, String date, String description, String kind, long amountMinor, long refundedMinor, long revision) { @Override public String toString() { return "Candidate[redacted]"; } }
    public record Page(List<Candidate> candidates, boolean more) { }

    @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public Page candidates(String owner, int offset) {
        List<Candidate> rows = jdbc.query("SELECT t.id, t.occurred_on, t.description, t.kind, t.amount_minor, COALESCE(r.amount, 0), t.revision FROM manual_transactions t LEFT JOIN LATERAL (SELECT SUM(amount_minor) AS amount FROM manual_refunds r WHERE r.owner_id = t.owner_id AND r.original_id = t.id AND r.voided_at IS NULL) r ON TRUE WHERE t.owner_id = ? AND t.deleted_at IS NULL AND t.kind IN ('EXPENSE','CARD_PURCHASE') AND COALESCE(r.amount,0) < t.amount_minor ORDER BY t.occurred_on DESC, t.id LIMIT 201 OFFSET ?", (rs, n) -> new Candidate(rs.getObject(1, UUID.class), rs.getDate(2).toString(), rs.getString(3), rs.getString(4), rs.getLong(5), rs.getLong(6), rs.getLong(7)), owner, offset);
        return new Page(rows.subList(0, Math.min(200, rows.size())), rows.size() > 200);
    }
    @Transactional
    public void apply(UUID operation, Input input, Principal principal) {
        String owner = principal.getName(); LedgerOperationController.lock(jdbc, owner, operation);
        LedgerOperationController.rejectOtherReservations(jdbc, owner, operation, "none");
        var prior = jdbc.query("SELECT status, action, payload = jsonb_build_object('original', ?::text, 'revision', ?::bigint, 'date', ?::text, 'amount', ?::bigint, 'refund', ?::text) FROM ledger_operations WHERE owner_id = ? AND id = ?", (rs, n) -> "APPLIED".equals(rs.getString(1)) && input.action().equals(rs.getString(2)) && rs.getBoolean(3), text(input.originalId()), input.revision(), text(input.date()), input.amountMinor(), text(input.refundId()), owner, operation);
        if (!prior.isEmpty()) { if (!prior.get(0)) throw new ResponseStatusException(HttpStatus.CONFLICT); return; }
        if (Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM manual_transactions WHERE owner_id = ? AND request_id = ?)", Boolean.class, owner, operation))) throw new ResponseStatusException(HttpStatus.CONFLICT);
        UUID originalId = input.originalId();
        if ("REFUND_DELETE".equals(input.action())) {
            var ids = jdbc.query("SELECT original_id FROM manual_refunds WHERE owner_id = ? AND id = ?", (rs, n) -> rs.getObject(1, UUID.class), owner, input.refundId());
            if (ids.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
            originalId = ids.get(0);
        }
        var originals = jdbc.query("SELECT occurred_on, amount_minor, kind, revision, category_id, description FROM manual_transactions WHERE owner_id = ? AND id = ? AND deleted_at IS NULL FOR UPDATE", (rs, n) -> new Original(rs.getDate(1).toLocalDate(), rs.getLong(2), rs.getString(3), rs.getLong(4), rs.getObject(5, UUID.class), rs.getString(6)), owner, originalId);
        if (originals.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        Original original = originals.get(0);
        if ("REFUND_CREATE".equals(input.action())) {
            if (!List.of("EXPENSE", "CARD_PURCHASE").contains(original.kind()) || original.revision() != input.revision() || input.date().isBefore(original.date())) throw new ResponseStatusException(HttpStatus.CONFLICT);
            long already = jdbc.queryForObject("SELECT COALESCE(SUM(amount_minor),0) FROM manual_refunds WHERE owner_id = ? AND original_id = ? AND voided_at IS NULL", java.math.BigDecimal.class, owner, originalId).longValueExact();
            if (input.amountMinor() > original.amount() - already) throw new ResponseStatusException(HttpStatus.CONFLICT);
            jdbc.update("INSERT INTO manual_refunds (owner_id, id, original_id, occurred_on, amount_minor, category_id, original_date, original_description, original_amount_minor, original_kind) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", owner, operation, originalId, Date.valueOf(input.date()), input.amountMinor(), original.category(), Date.valueOf(original.date()), original.description(), original.amount(), original.kind());
        } else {
            if (jdbc.update("UPDATE manual_refunds SET voided_at = GREATEST(created_at, clock_timestamp()) WHERE owner_id = ? AND id = ? AND voided_at IS NULL", owner, input.refundId()) != 1) throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        jdbc.update("INSERT INTO ledger_operations (owner_id, id, status, action, transaction_id, payload) VALUES (?, ?, 'APPLIED', ?, ?, jsonb_build_object('original', ?::text, 'revision', ?::bigint, 'date', ?::text, 'amount', ?::bigint, 'refund', ?::text))", owner, operation, input.action(), originalId, text(input.originalId()), input.revision(), text(input.date()), input.amountMinor(), text(input.refundId()));
    }
    private static String text(Object value) { return value == null ? null : value.toString(); }
}
