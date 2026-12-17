package br.com.acompanhamento.ledger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import br.com.acompanhamento.domain.Transaction;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AccountExpenseTest {
    @Test
    void monthlyObjectsRedactDiagnosticsWithoutChangingTheirJson() throws Exception {
        var account = UUID.randomUUID();
        var category = UUID.randomUUID();
        var owner = UUID.randomUUID();
        var date = LocalDate.of(2026, 2, 1);
        var label = new LedgerRepository.AccountLabel("Conta de exemplo", "ACCOUNT");
        var entry = new LedgerRepository.Entry(UUID.randomUUID(), date, "Compra de exemplo", 543,
                Transaction.Kind.EXPENSE, Transaction.Status.CONFIRMED, 0, category, account, "Feira", null, null);
        var refund = new LedgerRepository.Refund(UUID.randomUUID(), entry.id(), date.plusDays(1), entry.description(), 23,
                category, "Feira", null, null, false, date, entry.amountMinor(), "EXPENSE", account);
        var group = new LedgerController.AccountExpense(account, label.name(), label.kind(), 520);
        var categoryGroup = new LedgerController.CategoryExpense(category, "Feira", null, null, 520);
        var budget = new LedgerRepository.Budget(category, "Feira", null, null, 1000L, 0L);
        var summary = new LedgerController.Summary("2026-02", "BRL", 520, 0, List.of(entry), List.of(refund),
                List.of(categoryGroup), List.of(group), List.of(budget), owner);

        var mapper = new ObjectMapper().findAndRegisterModules();
        var json = mapper.readTree(mapper.writeValueAsBytes(summary));
        assertEquals(owner.toString(), json.get("ownerToken").asText());
        assertEquals(entry.description(), json.at("/transactions/0/description").asText());
        assertEquals(23, json.at("/refunds/0/amountMinor").asInt());
        org.junit.jupiter.api.Assertions.assertFalse(json.at("/refunds/0").has("accountId"));
        assertEquals("Feira", json.at("/expensesByCategory/0/categoryName").asText());
        assertEquals(label.name(), json.at("/expensesByAccount/0/accountName").asText());
        assertEquals(1000, json.at("/budgets/0/amountMinor").asInt());
        assertEquals(520, json.get("expensesMinor").asInt());

        org.junit.jupiter.api.Assertions.assertAll(
                () -> assertEquals("AccountLabel[redacted]", label.toString()),
                () -> assertEquals("AccountExpense[redacted]", group.toString()),
                () -> assertEquals("Refund[redacted]", refund.toString()),
                () -> assertEquals("CategoryExpense[redacted]", categoryGroup.toString()),
                () -> assertEquals("Budget[redacted]", budget.toString()),
                () -> assertEquals("Entry[redacted]", entry.toString()),
                () -> assertEquals("Summary[redacted]", summary.toString()));
    }

    @Test
    void writesExactJsonCentsAboveTheSafeIntegerLimit() throws Exception {
        var entries = Collections.nCopies(90_073, expense(null, 99_999_999_999L, Transaction.Status.CONFIRMED));
        var report = LedgerController.accountExpenses(entries, List.of(), Map.of());
        var mapper = new ObjectMapper();
        var amount = mapper.readTree(mapper.writeValueAsBytes(report)).get(0).get("amountMinor");
        org.junit.jupiter.api.Assertions.assertTrue(amount.isIntegralNumber());
        assertEquals(9_007_299_999_909_927L, amount.longValue());
    }

    @Test
    void ignoresUnconfirmedEventsAndRejectsOverflowOrMissingLabels() {
        var absent = UUID.randomUUID();
        var pending = expense(absent, 35, Transaction.Status.PENDING);
        var projected = expense(absent, 20, Transaction.Status.PROJECTED);
        assertEquals(List.of(), LedgerController.accountExpenses(List.of(pending, projected), List.of(), Map.of()));
        var known = expense(absent, 1, Transaction.Status.CONFIRMED);
        assertThrows(NullPointerException.class, () -> LedgerController.accountExpenses(List.of(known), List.of(), Map.of()));
        var large = expense(absent, Long.MAX_VALUE, Transaction.Status.CONFIRMED);
        assertThrows(ArithmeticException.class, () -> LedgerController.accountExpenses(List.of(large, known), List.of(), Map.of()));
    }

    private static LedgerRepository.Entry expense(UUID account, long amount, Transaction.Status status) {
        return new LedgerRepository.Entry(UUID.randomUUID(), LocalDate.of(2026, 1, 1), "synthetic", amount,
                Transaction.Kind.EXPENSE, status, 0, null, account, null, null, null);
    }
}
