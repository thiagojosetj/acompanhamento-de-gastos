package br.com.acompanhamento.ledger;

import java.security.Principal;
import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
public class ManualInvoiceController {
    private final JdbcTemplate jdbc;
    private final org.springframework.transaction.support.TransactionTemplate snapshot;
    public ManualInvoiceController(JdbcTemplate jdbc, org.springframework.transaction.PlatformTransactionManager manager) {
        this.jdbc = jdbc;
        this.snapshot = new org.springframework.transaction.support.TransactionTemplate(manager);
        this.snapshot.setIsolationLevel(org.springframework.transaction.TransactionDefinition.ISOLATION_REPEATABLE_READ);
        this.snapshot.setReadOnly(true);
    }

    @GetMapping("/manual-invoices")
    public View list(Principal principal) {
        String owner = principal.getName();
        jdbc.update("INSERT INTO installment_owner_tokens (owner_id, token) VALUES (?, ?) ON CONFLICT (owner_id) DO NOTHING", owner, UUID.randomUUID());
        UUID token = jdbc.queryForObject("SELECT token FROM installment_owner_tokens WHERE owner_id = ?", UUID.class, owner);
        return snapshot.execute(status -> loadSnapshot(owner, token));
    }

    private View loadSnapshot(String owner, UUID token) {
        var cards = jdbc.query("SELECT id, name FROM manual_cards WHERE owner_id = ? ORDER BY name, id", (rs, row) -> new Card(rs.getObject(1, UUID.class), rs.getString(2)), owner);
        var items = jdbc.query("SELECT x.id, x.invoice_id, x.transaction_id, t.description, t.occurred_on, t.amount_minor FROM manual_invoice_items x JOIN manual_transactions t ON t.owner_id = x.owner_id AND t.id = x.transaction_id WHERE x.owner_id = ? AND x.unlinked_at IS NULL AND t.deleted_at IS NULL",
                (rs, row) -> new Item(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getObject(3, UUID.class), rs.getString(4), rs.getDate(5).toLocalDate(), rs.getLong(6)), owner);
        var payments = jdbc.query("SELECT x.id, x.invoice_id, x.transaction_id, t.description, t.occurred_on, t.amount_minor FROM manual_invoice_payments x JOIN manual_transactions t ON t.owner_id = x.owner_id AND t.id = x.transaction_id WHERE x.owner_id = ? AND x.unlinked_at IS NULL AND t.deleted_at IS NULL",
                (rs, row) -> new Item(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getObject(3, UUID.class), rs.getString(4), rs.getDate(5).toLocalDate(), rs.getLong(6)), owner);
        var invoices = jdbc.query("SELECT i.id, i.card_id, c.name, i.period_start, i.period_end, i.due_date, i.total_minor FROM manual_invoices i JOIN manual_cards c ON c.owner_id = i.owner_id AND c.id = i.card_id WHERE i.owner_id = ? ORDER BY i.period_start, i.id",
                (rs, row) -> { UUID invoiceId = rs.getObject(1, UUID.class); return new Invoice(invoiceId, rs.getObject(2, UUID.class), rs.getString(3), rs.getDate(4).toLocalDate(), rs.getDate(5).toLocalDate(), rs.getDate(6).toLocalDate(), rs.getObject(7, Long.class), items.stream().filter(item -> item.invoiceId().equals(invoiceId)).toList(), payments.stream().filter(item -> item.invoiceId().equals(invoiceId)).toList()); }, owner);
        return new View("BRL", token, cards, invoices);
    }

    @PutMapping("/manual-cards/{id}")
    @Transactional
    public ResponseEntity<Void> card(@PathVariable UUID id, @RequestBody CardInput input, Principal principal) {
        if (input == null || input.name() == null || input.name().isBlank() || input.name().strip().length() > 120
                || input.name().replaceAll("[^0-9]", "").length() >= 12) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        ensureAvailable(id, "manual_invoices");
        String owner = principal.getName(), name = input.name().strip();
        jdbc.update("INSERT INTO manual_cards (id, owner_id, name) VALUES (?, ?, ?) ON CONFLICT (id) DO NOTHING", id, owner, name);
        Boolean same = jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM manual_cards WHERE id = ? AND owner_id = ? AND name = ?)", Boolean.class, id, owner, name);
        if (!Boolean.TRUE.equals(same)) throw new ResponseStatusException(HttpStatus.CONFLICT);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/manual-invoices/{id}")
    @Transactional
    public ResponseEntity<Void> invoice(@PathVariable UUID id, @RequestBody InvoiceInput input, Principal principal) {
        if (input == null || input.cardId() == null || !validDate(input.periodStart()) || !validDate(input.periodEnd()) || !validDate(input.dueDate())
                || input.periodEnd().isBefore(input.periodStart()) || (input.totalMinor() != null && (input.totalMinor() < 0 || input.totalMinor() > 99999999999L))) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        ensureAvailable(id, "manual_cards");
        String owner = principal.getName();
        var cards = jdbc.query("SELECT id FROM manual_cards WHERE owner_id = ? AND id = ? FOR UPDATE", (rs, row) -> rs.getObject(1, UUID.class), owner, input.cardId());
        if (cards.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        Boolean overlap = jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM manual_invoices WHERE owner_id = ? AND card_id = ? AND id <> ? AND period_start <= ? AND period_end >= ?)", Boolean.class,
                owner, input.cardId(), id, Date.valueOf(input.periodEnd()), Date.valueOf(input.periodStart()));
        if (Boolean.TRUE.equals(overlap)) throw new ResponseStatusException(HttpStatus.CONFLICT);
        try {
            jdbc.update("INSERT INTO manual_invoices (id, owner_id, card_id, period_start, period_end, due_date, total_minor) VALUES (?, ?, ?, ?, ?, ?, ?) ON CONFLICT (id) DO NOTHING",
                    id, owner, input.cardId(), Date.valueOf(input.periodStart()), Date.valueOf(input.periodEnd()), Date.valueOf(input.dueDate()), input.totalMinor());
        } catch (DataIntegrityViolationException error) { throw new ResponseStatusException(HttpStatus.CONFLICT); }
        Boolean same = jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM manual_invoices WHERE id = ? AND owner_id = ? AND card_id = ? AND period_start = ? AND period_end = ? AND due_date = ? AND total_minor IS NOT DISTINCT FROM ?::bigint)", Boolean.class,
                id, owner, input.cardId(), Date.valueOf(input.periodStart()), Date.valueOf(input.periodEnd()), Date.valueOf(input.dueDate()), input.totalMinor());
        if (!Boolean.TRUE.equals(same)) throw new ResponseStatusException(HttpStatus.CONFLICT);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/manual-finance-operations/{id}")
    public Receipt receipt(@PathVariable UUID id, Principal principal) {
        String owner = principal.getName();
        String status = jdbc.queryForObject("SELECT CASE WHEN EXISTS (SELECT 1 FROM manual_cards WHERE id = ? AND owner_id = ?) THEN 'CARD' WHEN EXISTS (SELECT 1 FROM manual_invoices WHERE id = ? AND owner_id = ?) THEN 'INVOICE' WHEN EXISTS (SELECT 1 FROM manual_invoice_items WHERE id = ? AND owner_id = ?) THEN 'ITEM' WHEN EXISTS (SELECT 1 FROM manual_invoice_payments WHERE id = ? AND owner_id = ?) THEN 'PAYMENT' WHEN EXISTS (SELECT 1 FROM manual_finance_cancellations WHERE id = ? AND owner_id = ?) THEN 'CANCELED' ELSE NULL END", String.class, id, owner, id, owner, id, owner, id, owner, id, owner);
        if (status == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return new Receipt(status);
    }

    @PutMapping("/manual-finance-operations/{id}/cancel")
    @Transactional
    public ResponseEntity<Void> cancel(@PathVariable UUID id, Principal principal) {
        lock(id);
        Boolean exists = jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM manual_cards WHERE id = ?) OR EXISTS (SELECT 1 FROM manual_invoices WHERE id = ?) OR EXISTS (SELECT 1 FROM manual_invoice_items WHERE id = ?) OR EXISTS (SELECT 1 FROM manual_invoice_payments WHERE id = ?)", Boolean.class, id, id, id, id);
        if (Boolean.TRUE.equals(exists)) throw new ResponseStatusException(HttpStatus.CONFLICT);
        jdbc.update("INSERT INTO manual_finance_cancellations (id, owner_id) VALUES (?, ?) ON CONFLICT (id) DO NOTHING", id, principal.getName());
        Boolean own = jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM manual_finance_cancellations WHERE id = ? AND owner_id = ?)", Boolean.class, id, principal.getName());
        if (!Boolean.TRUE.equals(own)) throw new ResponseStatusException(HttpStatus.CONFLICT);
        return ResponseEntity.noContent().build();
    }

    private void lock(UUID id) { jdbc.queryForObject("SELECT pg_advisory_xact_lock(hashtextextended(?, 1)) IS NULL", Boolean.class, id.toString()); }

    private void ensureAvailable(UUID id, String otherTable) {
        lock(id);
        String sql = "SELECT EXISTS (SELECT 1 FROM manual_finance_cancellations WHERE id = ?) OR EXISTS (SELECT 1 FROM " + otherTable + " WHERE id = ?) OR EXISTS (SELECT 1 FROM manual_invoice_items WHERE id = ?) OR EXISTS (SELECT 1 FROM manual_invoice_payments WHERE id = ?)";
        if (Boolean.TRUE.equals(jdbc.queryForObject(sql, Boolean.class, id, id, id, id))) throw new ResponseStatusException(HttpStatus.CONFLICT);
    }

    private boolean validDate(LocalDate date) { return date != null && date.getYear() >= 1 && date.getYear() <= 9998; }
    @PutMapping("/manual-invoice-items/{id}")
    @Transactional
    public ResponseEntity<Void> item(@PathVariable UUID id, @RequestBody ItemInput input, Principal principal) {
        if (input == null || input.invoiceId() == null || input.transactionId() == null || input.transactionRevision() == null || input.transactionRevision() < 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        lock(id);
        String owner = principal.getName();
        Boolean canceled = jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM manual_finance_cancellations WHERE id = ?) OR EXISTS (SELECT 1 FROM manual_cards WHERE id = ?) OR EXISTS (SELECT 1 FROM manual_invoices WHERE id = ?) OR EXISTS (SELECT 1 FROM manual_invoice_payments WHERE id = ?)", Boolean.class, id, id, id, id);
        if (Boolean.TRUE.equals(canceled)) throw new ResponseStatusException(HttpStatus.CONFLICT);
        var existing = jdbc.query("SELECT owner_id, invoice_id, transaction_id, transaction_revision, unlinked_at FROM manual_invoice_items WHERE id = ?",
                (rs, row) -> owner.equals(rs.getString(1)) && input.invoiceId().equals(rs.getObject(2, UUID.class)) && input.transactionId().equals(rs.getObject(3, UUID.class)) && input.transactionRevision() == rs.getLong(4) && rs.getTimestamp(5) == null, id);
        if (!existing.isEmpty()) { if (!existing.get(0)) throw new ResponseStatusException(HttpStatus.CONFLICT); return ResponseEntity.noContent().build(); }
        var transactions = jdbc.query("SELECT kind, revision FROM manual_transactions WHERE owner_id = ? AND id = ? AND deleted_at IS NULL FOR UPDATE", (rs, row) -> new Tx(rs.getString(1), rs.getLong(2)), owner, input.transactionId());
        if (transactions.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        Boolean invoice = jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM manual_invoices WHERE owner_id = ? AND id = ?)", Boolean.class, owner, input.invoiceId());
        if (!Boolean.TRUE.equals(invoice)) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        if (!"CARD_PURCHASE".equals(transactions.get(0).kind()) || transactions.get(0).revision() != input.transactionRevision()) throw new ResponseStatusException(HttpStatus.CONFLICT);
        try { jdbc.update("INSERT INTO manual_invoice_items (id, owner_id, invoice_id, transaction_id, transaction_revision) VALUES (?, ?, ?, ?, ?)", id, owner, input.invoiceId(), input.transactionId(), input.transactionRevision()); }
        catch (DataIntegrityViolationException error) { throw new ResponseStatusException(HttpStatus.CONFLICT); }
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/manual-invoice-items/{id}")
    @Transactional
    public ResponseEntity<Void> removeItem(@PathVariable UUID id, Principal principal) {
        String owner = principal.getName();
        var transactions = jdbc.query("SELECT transaction_id FROM manual_invoice_items WHERE id = ? AND owner_id = ?", (rs, row) -> rs.getObject(1, UUID.class), id, owner);
        if (transactions.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        jdbc.query("SELECT id FROM manual_transactions WHERE id = ? AND owner_id = ? FOR UPDATE", (rs, row) -> rs.getObject(1, UUID.class), transactions.get(0), owner);
        jdbc.update("UPDATE manual_invoice_items SET unlinked_at = GREATEST(linked_at, clock_timestamp()) WHERE id = ? AND owner_id = ? AND unlinked_at IS NULL", id, owner);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/manual-invoice-payments/{id}")
    @Transactional
    public ResponseEntity<Void> payment(@PathVariable UUID id, @RequestBody ItemInput input, Principal principal) {
        if (input == null || input.invoiceId() == null || input.transactionId() == null || input.transactionRevision() == null || input.transactionRevision() < 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        lock(id);
        String owner = principal.getName();
        Boolean occupied = jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM manual_finance_cancellations WHERE id = ?) OR EXISTS (SELECT 1 FROM manual_cards WHERE id = ?) OR EXISTS (SELECT 1 FROM manual_invoices WHERE id = ?) OR EXISTS (SELECT 1 FROM manual_invoice_items WHERE id = ?)", Boolean.class, id, id, id, id);
        if (Boolean.TRUE.equals(occupied)) throw new ResponseStatusException(HttpStatus.CONFLICT);
        var existing = jdbc.query("SELECT owner_id, invoice_id, transaction_id, transaction_revision, unlinked_at FROM manual_invoice_payments WHERE id = ?",
                (rs, row) -> owner.equals(rs.getString(1)) && input.invoiceId().equals(rs.getObject(2, UUID.class)) && input.transactionId().equals(rs.getObject(3, UUID.class)) && input.transactionRevision() == rs.getLong(4) && rs.getTimestamp(5) == null, id);
        if (!existing.isEmpty()) { if (!existing.get(0)) throw new ResponseStatusException(HttpStatus.CONFLICT); return ResponseEntity.noContent().build(); }
        var transactions = jdbc.query("SELECT kind, revision FROM manual_transactions WHERE owner_id = ? AND id = ? AND deleted_at IS NULL FOR UPDATE", (rs, row) -> new Tx(rs.getString(1), rs.getLong(2)), owner, input.transactionId());
        if (transactions.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        Boolean invoice = jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM manual_invoices WHERE owner_id = ? AND id = ?)", Boolean.class, owner, input.invoiceId());
        if (!Boolean.TRUE.equals(invoice)) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        if (!"INVOICE_PAYMENT".equals(transactions.get(0).kind()) || transactions.get(0).revision() != input.transactionRevision()) throw new ResponseStatusException(HttpStatus.CONFLICT);
        try { jdbc.update("INSERT INTO manual_invoice_payments (id, owner_id, invoice_id, transaction_id, transaction_revision) VALUES (?, ?, ?, ?, ?)", id, owner, input.invoiceId(), input.transactionId(), input.transactionRevision()); }
        catch (DataIntegrityViolationException error) { throw new ResponseStatusException(HttpStatus.CONFLICT); }
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/manual-invoice-payments/{id}")
    @Transactional
    public ResponseEntity<Void> removePayment(@PathVariable UUID id, Principal principal) {
        String owner = principal.getName();
        var transactions = jdbc.query("SELECT transaction_id FROM manual_invoice_payments WHERE id = ? AND owner_id = ?", (rs, row) -> rs.getObject(1, UUID.class), id, owner);
        if (transactions.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        jdbc.query("SELECT id FROM manual_transactions WHERE id = ? AND owner_id = ? FOR UPDATE", (rs, row) -> rs.getObject(1, UUID.class), transactions.get(0), owner);
        jdbc.update("UPDATE manual_invoice_payments SET unlinked_at = GREATEST(linked_at, clock_timestamp()) WHERE id = ? AND owner_id = ? AND unlinked_at IS NULL", id, owner);
        return ResponseEntity.noContent().build();
    }
    record Card(UUID id, String name) { }
    record Tx(String kind, long revision) { }
    record Item(UUID id, UUID invoiceId, UUID transactionId, String description, LocalDate date, long amountMinor) { }
    record Invoice(UUID id, UUID cardId, String cardName, LocalDate periodStart, LocalDate periodEnd, LocalDate dueDate, Long totalMinor, List<Item> items, List<Item> payments) { }
    record View(String currency, UUID ownerToken, List<Card> cards, List<Invoice> invoices) { }
    record Receipt(String status) { }
    public record CardInput(String name) { }
    public record ItemInput(UUID invoiceId, UUID transactionId,
            @com.fasterxml.jackson.databind.annotation.JsonDeserialize(using = AccountController.StrictLongDeserializer.class) Long transactionRevision) { }
    public record InvoiceInput(UUID cardId, LocalDate periodStart, LocalDate periodEnd, LocalDate dueDate,
            @com.fasterxml.jackson.annotation.JsonProperty(value = "totalMinor", required = true)
            @com.fasterxml.jackson.databind.annotation.JsonDeserialize(using = AccountController.StrictLongDeserializer.class) Long totalMinor) { }
}
