package br.com.acompanhamento.ledger;

import java.security.Principal;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/installment-links")
public class InstallmentLinkController {
    private final JdbcTemplate jdbc;
    public InstallmentLinkController(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @GetMapping("/{id}")
    public Receipt receipt(@PathVariable UUID id, Principal principal) {
        var results = jdbc.query("SELECT unlinked_at IS NULL FROM installment_links WHERE id = ? AND owner_id = ?",
                (rs, row) -> new Receipt(rs.getBoolean(1), false), id, principal.getName());
        if (results.isEmpty()) {
            Boolean canceled = jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM installment_link_cancellations WHERE id = ? AND owner_id = ?)", Boolean.class, id, principal.getName());
            if (Boolean.TRUE.equals(canceled)) return new Receipt(false, true);
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        return results.get(0);
    }

    @PutMapping("/{id}/cancel")
    @Transactional
    public ResponseEntity<Void> cancel(@PathVariable UUID id, Principal principal) {
        lockOperation(id);
        Boolean exists = jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM installment_links WHERE id = ?)", Boolean.class, id);
        if (Boolean.TRUE.equals(exists)) throw new ResponseStatusException(HttpStatus.CONFLICT);
        jdbc.update("INSERT INTO installment_link_cancellations (id, owner_id) VALUES (?, ?) ON CONFLICT (id) DO NOTHING", id, principal.getName());
        Boolean own = jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM installment_link_cancellations WHERE id = ? AND owner_id = ?)", Boolean.class, id, principal.getName());
        if (!Boolean.TRUE.equals(own)) throw new ResponseStatusException(HttpStatus.CONFLICT);
        return ResponseEntity.noContent().build();
    }

    private void lockOperation(UUID id) {
        jdbc.queryForObject("SELECT pg_advisory_xact_lock(hashtextextended(?, 0)) IS NULL", Boolean.class, id.toString());
    }

    @PutMapping("/{id}")
    @Transactional
    public ResponseEntity<Void> link(@PathVariable UUID id, @RequestBody Input input, Principal principal) {
        if (input == null || input.planId() == null || input.transactionId() == null || input.partNumber() == null
                || input.partNumber() < 1 || input.partNumber() > 120 || input.transactionRevision() == null || input.transactionRevision() < 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        String owner = principal.getName();
        lockOperation(id);
        Boolean canceled = jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM installment_link_cancellations WHERE id = ?)", Boolean.class, id);
        if (Boolean.TRUE.equals(canceled)) throw new ResponseStatusException(HttpStatus.CONFLICT);
        var existing = jdbc.query("SELECT owner_id, plan_id, part_number, manual_transaction_id, transaction_revision, unlinked_at FROM installment_links WHERE id = ?",
                (rs, row) -> owner.equals(rs.getString(1)) && input.planId().equals(rs.getObject(2, UUID.class))
                        && input.partNumber() == rs.getLong(3) && input.transactionId().equals(rs.getObject(4, UUID.class))
                        && input.transactionRevision() == rs.getLong(5) && rs.getTimestamp(6) == null, id);
        if (!existing.isEmpty()) {
            if (!existing.get(0)) throw new ResponseStatusException(HttpStatus.CONFLICT);
            return ResponseEntity.noContent().build();
        }
        var transactions = jdbc.query("SELECT amount_minor, kind, revision FROM manual_transactions WHERE owner_id = ? AND id = ? AND deleted_at IS NULL FOR UPDATE",
                (rs, row) -> new TransactionView(rs.getLong(1), rs.getString(2), rs.getLong(3)), owner, input.transactionId());
        if (transactions.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        var plans = jdbc.query("SELECT total_minor, part_count, first_date FROM installment_plans WHERE owner_id = ? AND id = ? FOR UPDATE",
                (rs, row) -> InstallmentSchedule.calculate(rs.getLong(1), rs.getInt(2), rs.getDate(3).toLocalDate()), owner, input.planId());
        if (plans.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        if (input.partNumber() > plans.get(0).size()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        TransactionView transaction = transactions.get(0);
        if (!"CARD_PURCHASE".equals(transaction.kind()) || transaction.revision() != input.transactionRevision()
                || transaction.amount() != plans.get(0).get(input.partNumber().intValue() - 1).amountMinor()) throw new ResponseStatusException(HttpStatus.CONFLICT);
        try {
            jdbc.update("INSERT INTO installment_links (id, owner_id, plan_id, part_number, manual_transaction_id, transaction_revision) VALUES (?, ?, ?, ?, ?, ?) ON CONFLICT (id) DO NOTHING",
                    id, owner, input.planId(), input.partNumber(), input.transactionId(), input.transactionRevision());
        } catch (DataIntegrityViolationException error) { throw new ResponseStatusException(HttpStatus.CONFLICT); }
        Boolean same = jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM installment_links WHERE id = ? AND owner_id = ? AND plan_id = ? AND part_number = ? AND manual_transaction_id = ? AND transaction_revision = ? AND unlinked_at IS NULL)", Boolean.class,
                id, owner, input.planId(), input.partNumber(), input.transactionId(), input.transactionRevision());
        if (!Boolean.TRUE.equals(same)) throw new ResponseStatusException(HttpStatus.CONFLICT);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{id}")
    @Transactional
    public ResponseEntity<Void> unlink(@PathVariable UUID id, Principal principal) {
        String owner = principal.getName();
        var transactions = jdbc.query("SELECT manual_transaction_id FROM installment_links WHERE id = ? AND owner_id = ?", (rs, row) -> rs.getObject(1, UUID.class), id, owner);
        if (transactions.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        jdbc.query("SELECT id FROM manual_transactions WHERE owner_id = ? AND id = ? FOR UPDATE", (rs, row) -> rs.getObject(1, UUID.class), owner, transactions.get(0));
        jdbc.update("UPDATE installment_links SET unlinked_at = GREATEST(linked_at, clock_timestamp()) WHERE id = ? AND owner_id = ? AND unlinked_at IS NULL", id, owner);
        return ResponseEntity.noContent().build();
    }

    record TransactionView(long amount, String kind, long revision) { }
    record Receipt(boolean active, boolean canceled) { }
    public record Input(UUID planId,
            @com.fasterxml.jackson.databind.annotation.JsonDeserialize(using = AccountController.StrictLongDeserializer.class) Long partNumber,
            UUID transactionId,
            @com.fasterxml.jackson.databind.annotation.JsonDeserialize(using = AccountController.StrictLongDeserializer.class) Long transactionRevision) { }
}
