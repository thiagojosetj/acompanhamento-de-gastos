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
