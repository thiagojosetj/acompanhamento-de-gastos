package br.com.acompanhamento.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Currency;
import java.util.List;
import org.junit.jupiter.api.Test;

class MonthlyTotalsTest {
    private static final Currency BRL = Currency.getInstance("BRL");
    private static final YearMonth MONTH = YearMonth.of(2026, 12);

    @Test
    void separatesConfirmedExpenseAndIncomeWithoutCountingTransfersOrInvoicePayment() {
        var entries = List.of(
                tx(1, 1250, Transaction.Kind.EXPENSE, Transaction.Status.CONFIRMED),
                tx(2, 4000, Transaction.Kind.CARD_PURCHASE, Transaction.Status.CONFIRMED),
                tx(3, 10000, Transaction.Kind.INCOME, Transaction.Status.CONFIRMED),
                tx(4, 2000, Transaction.Kind.OWN_TRANSFER, Transaction.Status.CONFIRMED),
                tx(5, 4000, Transaction.Kind.INVOICE_PAYMENT, Transaction.Status.CONFIRMED),
                tx(6, 7000, Transaction.Kind.INVESTMENT_MOVEMENT, Transaction.Status.CONFIRMED));
        assertEquals(new MonthlyTotals(MONTH, BRL, 5250, 10000), MonthlyTotals.calculate(MONTH, BRL, entries));
    }

    @Test
    void ignoresUnconfirmedAndOtherMonthsIncludingYearBoundary() {
        var entries = List.of(
                tx(1, 800, Transaction.Kind.EXPENSE, Transaction.Status.PENDING),
                tx(2, 500, Transaction.Kind.INCOME, Transaction.Status.PROJECTED),
                new Transaction(LocalDate.of(2027, 1, 1), 1000, BRL, Transaction.Kind.EXPENSE, Transaction.Status.CONFIRMED),
                new Transaction(LocalDate.of(2026, 11, 30), 2000, BRL, Transaction.Kind.INCOME, Transaction.Status.CONFIRMED),
                tx(31, 23, Transaction.Kind.EXPENSE, Transaction.Status.CONFIRMED));
        assertEquals(new MonthlyTotals(MONTH, BRL, 23, 0), MonthlyTotals.calculate(MONTH, BRL, entries));
    }

    @Test
    void rejectsOtherCurrencyInRequestedMonthInsteadOfConvertingOrSkipping() {
        var usd = new Transaction(LocalDate.of(2026, 12, 1), 50, Currency.getInstance("USD"), Transaction.Kind.EXPENSE, Transaction.Status.CONFIRMED);
        assertThrows(IllegalArgumentException.class, () -> MonthlyTotals.calculate(MONTH, BRL, List.of(usd)));
    }

    @Test
    void rejectsNonPositiveAmountsAndMissingFields() {
        assertThrows(IllegalArgumentException.class, () -> tx(1, 0, Transaction.Kind.EXPENSE, Transaction.Status.CONFIRMED));
        assertThrows(IllegalArgumentException.class, () -> tx(1, -1, Transaction.Kind.EXPENSE, Transaction.Status.CONFIRMED));
        assertThrows(NullPointerException.class, () -> new Transaction(null, 1, BRL, Transaction.Kind.EXPENSE, Transaction.Status.CONFIRMED));
        assertThrows(NullPointerException.class, () -> new Transaction(LocalDate.of(2026, 12, 1), 1, null, Transaction.Kind.EXPENSE, Transaction.Status.CONFIRMED));
        assertThrows(NullPointerException.class, () -> new Transaction(LocalDate.of(2026, 12, 1), 1, BRL, null, Transaction.Status.CONFIRMED));
        assertThrows(NullPointerException.class, () -> new Transaction(LocalDate.of(2026, 12, 1), 1, BRL, Transaction.Kind.EXPENSE, null));
    }

    @Test
    void rejectsOverflowRatherThanReturningAnIncorrectTotal() {
        var entries = List.of(tx(1, Long.MAX_VALUE, Transaction.Kind.EXPENSE, Transaction.Status.CONFIRMED), tx(2, 1, Transaction.Kind.EXPENSE, Transaction.Status.CONFIRMED));
        assertThrows(ArithmeticException.class, () -> MonthlyTotals.calculate(MONTH, BRL, entries));
    }

    @Test
    void emptyInputHasNoSuppliedExpensesOrIncome() {
        assertEquals(new MonthlyTotals(MONTH, BRL, 0, 0), MonthlyTotals.calculate(MONTH, BRL, List.of()));
    }

    @Test
    void rejectsMissingCalculationInputs() {
        assertThrows(NullPointerException.class, () -> MonthlyTotals.calculate(null, BRL, List.of()));
        assertThrows(NullPointerException.class, () -> MonthlyTotals.calculate(MONTH, null, List.of()));
        assertThrows(NullPointerException.class, () -> MonthlyTotals.calculate(MONTH, BRL, null));
        assertThrows(NullPointerException.class, () -> MonthlyTotals.calculate(MONTH, BRL, java.util.Arrays.asList((Transaction) null)));
    }

    @Test
    void rejectsInvalidTotalsAndRedactsTransactionText() {
        assertEquals(-1, new MonthlyTotals(MONTH, BRL, -1, 0).expensesMinor());
        assertThrows(IllegalArgumentException.class, () -> new MonthlyTotals(MONTH, BRL, 0, -1));
        assertThrows(NullPointerException.class, () -> new MonthlyTotals(null, BRL, 0, 0));
        assertThrows(NullPointerException.class, () -> new MonthlyTotals(MONTH, null, 0, 0));
        var entry = tx(1, 12345, Transaction.Kind.EXPENSE, Transaction.Status.CONFIRMED);
        org.junit.jupiter.api.Assertions.assertFalse(entry.toString().contains("12345"));
        org.junit.jupiter.api.Assertions.assertFalse(entry.toString().contains("2026-12-01"));
    }

    @Test
    void refundsReduceExpensesInTheirOwnMonthWithoutBecomingIncome() {
        var entries = List.of(tx(1, 100, Transaction.Kind.EXPENSE, Transaction.Status.CONFIRMED));
        assertEquals(new MonthlyTotals(MONTH, BRL, -50, 0), MonthlyTotals.calculateWithRefunds(MONTH, BRL, entries, List.of(150L)));
        assertEquals(new MonthlyTotals(MONTH, BRL, -150, 0), MonthlyTotals.calculateWithRefunds(MONTH, BRL, List.of(), List.of(150L)));
        assertThrows(IllegalArgumentException.class, () -> MonthlyTotals.calculateWithRefunds(MONTH, BRL, entries, List.of(0L)));
        assertThrows(ArithmeticException.class, () -> MonthlyTotals.calculateWithRefunds(MONTH, BRL, List.of(), List.of(Long.MAX_VALUE, 2L)));
    }

    @Test
    void rejectsIncomeOverflowAndIgnoresOtherMonthsWithOtherCurrency() {
        var entries = List.of(tx(1, Long.MAX_VALUE, Transaction.Kind.INCOME, Transaction.Status.CONFIRMED), tx(2, 1, Transaction.Kind.INCOME, Transaction.Status.CONFIRMED));
        assertThrows(ArithmeticException.class, () -> MonthlyTotals.calculate(MONTH, BRL, entries));
        var otherMonth = new Transaction(LocalDate.of(2027, 1, 1), 100, Currency.getInstance("USD"), Transaction.Kind.EXPENSE, Transaction.Status.CONFIRMED);
        assertEquals(new MonthlyTotals(MONTH, BRL, 0, 0), MonthlyTotals.calculate(MONTH, BRL, List.of(otherMonth)));
    }

    private static Transaction tx(int day, long cents, Transaction.Kind kind, Transaction.Status status) {
        return new Transaction(LocalDate.of(2026, 12, day), cents, BRL, kind, status);
    }
}
