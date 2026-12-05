package br.com.acompanhamento.ledger;

import br.com.acompanhamento.domain.MonthlyTotals;
import br.com.acompanhamento.domain.Transaction;
import java.security.Principal;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Currency;
import java.util.List;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/transactions")
public class LedgerController {
    private static final Currency BRL = Currency.getInstance("BRL");
    private final LedgerRepository repository;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;
    private final org.springframework.transaction.support.TransactionTemplate snapshot;

    public LedgerController(LedgerRepository repository, org.springframework.jdbc.core.JdbcTemplate jdbc, org.springframework.transaction.PlatformTransactionManager manager) {
        this.repository = repository;
        this.jdbc = jdbc;
        this.snapshot = new org.springframework.transaction.support.TransactionTemplate(manager);
        this.snapshot.setIsolationLevel(org.springframework.transaction.TransactionDefinition.ISOLATION_REPEATABLE_READ);
        this.snapshot.setReadOnly(true);
    }

    @GetMapping
    public Summary month(@RequestParam String month, Principal principal) {
        String owner = principal.getName();
        jdbc.update("INSERT INTO installment_owner_tokens (owner_id, token) VALUES (?, ?) ON CONFLICT (owner_id) DO NOTHING", owner, UUID.randomUUID());
        UUID ownerToken = jdbc.queryForObject("SELECT token FROM installment_owner_tokens WHERE owner_id = ?", UUID.class, owner);
        return snapshot.execute(status -> monthSnapshot(month, principal, ownerToken));
    }

    private Summary monthSnapshot(String month, Principal principal, UUID ownerToken) {
        final YearMonth period;
        try {
            period = YearMonth.parse(month);
            if (period.getYear() < 1 || period.getYear() > 9998 || !period.toString().equals(month)) {
                throw new IllegalArgumentException();
            }
        } catch (DateTimeException | IllegalArgumentException error) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        List<LedgerRepository.Entry> entries = repository.findMonth(principal.getName(), period);
        List<LedgerRepository.Refund> refunds = repository.findRefunds(principal.getName(), period);
        List<Transaction> transactions = entries.stream()
                .map(entry -> new Transaction(entry.date(), entry.amountMinor(), BRL, entry.kind(), Transaction.Status.CONFIRMED))
                .toList();
        MonthlyTotals totals = MonthlyTotals.calculateWithRefunds(period, BRL, transactions, refunds.stream().filter(refund -> !refund.voided()).map(LedgerRepository.Refund::amountMinor).toList());
        Map<CategoryKey, List<Transaction>> grouped = new LinkedHashMap<>();
        Map<CategoryKey, List<Long>> refundsByCategory = new LinkedHashMap<>();
        for (LedgerRepository.Entry entry : entries) {
            CategoryKey key = new CategoryKey(entry.categoryId(), entry.categoryName(), entry.parentCategoryId(), entry.parentCategoryName());
            grouped.computeIfAbsent(key, ignored -> new ArrayList<>())
                    .add(new Transaction(entry.date(), entry.amountMinor(), BRL, entry.kind(), entry.status()));
        }
        for (LedgerRepository.Refund refund : refunds) {
            if (refund.voided()) continue;
            CategoryKey key = new CategoryKey(refund.categoryId(), refund.categoryName(), refund.parentCategoryId(), refund.parentCategoryName());
            grouped.computeIfAbsent(key, ignored -> new ArrayList<>());
            refundsByCategory.computeIfAbsent(key, ignored -> new ArrayList<>()).add(refund.amountMinor());
        }
        List<CategoryExpense> expensesByCategory = new ArrayList<>();
        for (Map.Entry<CategoryKey, List<Transaction>> group : grouped.entrySet()) {
            long amount = MonthlyTotals.calculateWithRefunds(period, BRL, group.getValue(), refundsByCategory.getOrDefault(group.getKey(), List.of())).expensesMinor();
            if (amount != 0) {
                CategoryKey key = group.getKey();
                expensesByCategory.add(new CategoryExpense(key.id(), key.name(), key.parentId(), key.parentName(), amount));
            }
        }
        List<LedgerRepository.Budget> budgets = repository.findBudgets(principal.getName(), period);
        return new Summary(month, "BRL", totals.expensesMinor(), totals.incomeMinor(), entries, refunds, expensesByCategory, budgets, ownerToken);
    }

    @PostMapping
    @org.springframework.transaction.annotation.Transactional
    public ResponseEntity<Created> create(@RequestBody NewEntry input, @RequestHeader("Idempotency-Key") UUID requestId, Principal principal) {
        validate(input);
        String owner = principal.getName();
        LedgerOperationController.lock(jdbc, owner, requestId);
        LedgerOperationController.rejectOtherReservations(jdbc, owner, requestId, "none");
        var previous = jdbc.query("SELECT status, action FROM ledger_operations WHERE owner_id = ? AND id = ?", (rs, row) -> rs.getString(1) + ":" + rs.getString(2), owner, requestId);
        if (!previous.isEmpty() && !"APPLIED:CREATE".equals(previous.get(0))) throw new ResponseStatusException(HttpStatus.CONFLICT);
        UUID id = repository.insert(UUID.randomUUID(), requestId, owner, input.date(), input.description().strip(), input.amountMinor(), input.kind());
        jdbc.update("INSERT INTO ledger_operations (owner_id, id, status, action, payload, transaction_id) VALUES (?, ?, 'APPLIED', 'CREATE', jsonb_build_object('date', ?::text, 'description', ?::text, 'amount', ?::bigint, 'kind', ?::text), ?) ON CONFLICT (owner_id, id) DO NOTHING",
                owner, requestId, input.date().toString(), input.description().strip(), input.amountMinor(), input.kind().name(), id);
        return ResponseEntity.status(HttpStatus.CREATED).body(new Created(id));
    }

    private void validate(NewEntry input) {
        if (input == null || input.date() == null || input.date().getYear() < 1 || input.date().getYear() > 9998
                || input.description() == null || input.description().isBlank()
                || input.description().strip().length() > 120 || input.amountMinor() == null
                || input.amountMinor() < 1 || input.amountMinor() > 99999999999L || input.kind() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
    }

    @PutMapping("/{id}")
    public ResponseEntity<Void> edit(@PathVariable UUID id, @RequestBody EditEntry input, Principal principal) {
        validate(new NewEntry(input.date(), input.description(), input.amountMinor(), input.kind()));
        if (input.revision() == null || input.revision() < 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        if (!repository.update(id, principal.getName(), input.revision(), input.date(), input.description().strip(), input.amountMinor(), input.kind())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable UUID id, Principal principal) {
        if (!repository.delete(id, principal.getName())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        return ResponseEntity.noContent().build();
    }

    public record NewEntry(LocalDate date, String description,
            @com.fasterxml.jackson.databind.annotation.JsonDeserialize(using = AccountController.StrictLongDeserializer.class) Long amountMinor,
            Transaction.Kind kind) { }
    public record EditEntry(LocalDate date, String description,
            @com.fasterxml.jackson.databind.annotation.JsonDeserialize(using = AccountController.StrictLongDeserializer.class) Long amountMinor,
            Transaction.Kind kind,
            @com.fasterxml.jackson.databind.annotation.JsonDeserialize(using = AccountController.StrictLongDeserializer.class) Long revision) { }
    public record Created(UUID id) { }
    private record CategoryKey(UUID id, String name, UUID parentId, String parentName) { }
    public record CategoryExpense(UUID categoryId, String categoryName, UUID parentId, String parentName, long amountMinor) { }
    public record Summary(String month, String currency, long expensesMinor, long incomeMinor,
            List<LedgerRepository.Entry> transactions, List<LedgerRepository.Refund> refunds, List<CategoryExpense> expensesByCategory, List<LedgerRepository.Budget> budgets, UUID ownerToken) { }
}
