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

    public LedgerController(LedgerRepository repository) {
        this.repository = repository;
    }

    @GetMapping
    @org.springframework.transaction.annotation.Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public Summary month(@RequestParam String month, Principal principal) {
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
        List<Transaction> transactions = entries.stream()
                .map(entry -> new Transaction(entry.date(), entry.amountMinor(), BRL, entry.kind(), Transaction.Status.CONFIRMED))
                .toList();
        MonthlyTotals totals = MonthlyTotals.calculate(period, BRL, transactions);
        Map<CategoryKey, List<Transaction>> grouped = new LinkedHashMap<>();
        for (LedgerRepository.Entry entry : entries) {
            CategoryKey key = new CategoryKey(entry.categoryId(), entry.categoryName(), entry.parentCategoryId(), entry.parentCategoryName());
            grouped.computeIfAbsent(key, ignored -> new ArrayList<>())
                    .add(new Transaction(entry.date(), entry.amountMinor(), BRL, entry.kind(), entry.status()));
        }
        List<CategoryExpense> expensesByCategory = new ArrayList<>();
        for (Map.Entry<CategoryKey, List<Transaction>> group : grouped.entrySet()) {
            long amount = MonthlyTotals.calculate(period, BRL, group.getValue()).expensesMinor();
            if (amount > 0) {
                CategoryKey key = group.getKey();
                expensesByCategory.add(new CategoryExpense(key.id(), key.name(), key.parentId(), key.parentName(), amount));
            }
        }
        List<LedgerRepository.Budget> budgets = repository.findBudgets(principal.getName(), period);
        return new Summary(month, "BRL", totals.expensesMinor(), totals.incomeMinor(), entries, expensesByCategory, budgets);
    }

    @PostMapping
    public ResponseEntity<Created> create(@RequestBody NewEntry input, @RequestHeader("Idempotency-Key") UUID requestId, Principal principal) {
        validate(input);
        UUID id = repository.insert(UUID.randomUUID(), requestId, principal.getName(), input.date(), input.description().strip(), input.amountMinor(), input.kind());
        return ResponseEntity.status(HttpStatus.CREATED).body(new Created(id));
    }

    private void validate(NewEntry input) {
        if (input.date() == null || input.date().getYear() < 1 || input.date().getYear() > 9998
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
            List<LedgerRepository.Entry> transactions, List<CategoryExpense> expensesByCategory, List<LedgerRepository.Budget> budgets) { }
}
