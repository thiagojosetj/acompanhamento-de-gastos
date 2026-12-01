package br.com.acompanhamento.domain;

import java.time.YearMonth;
import java.util.Currency;
import java.util.List;
import java.util.Objects;

/** Totals for already reconciled events only; not a balance or a claim of complete coverage. */
public record MonthlyTotals(YearMonth month, Currency currency, long expensesMinor, long incomeMinor) {
    public MonthlyTotals {
        Objects.requireNonNull(month, "month");
        Objects.requireNonNull(currency, "currency");
        if (expensesMinor < 0 || incomeMinor < 0) {
            throw new IllegalArgumentException("totals must not be negative");
        }
    }

    public static MonthlyTotals calculate(YearMonth month, Currency currency, List<Transaction> transactions) {
        Objects.requireNonNull(month, "month");
        Objects.requireNonNull(currency, "currency");
        Objects.requireNonNull(transactions, "transactions");
        long expenses = 0;
        long income = 0;
        for (Transaction entry : transactions) {
            Objects.requireNonNull(entry, "transaction");
            if (!YearMonth.from(entry.date()).equals(month)) {
                continue;
            }
            if (!currency.equals(entry.currency())) {
                throw new IllegalArgumentException("transaction currency differs from requested currency");
            }
            if (entry.status() != Transaction.Status.CONFIRMED) {
                continue;
            }
            switch (entry.kind()) {
                case EXPENSE, CARD_PURCHASE -> expenses = Math.addExact(expenses, entry.amountMinor());
                case INCOME -> income = Math.addExact(income, entry.amountMinor());
                case OWN_TRANSFER, INVOICE_PAYMENT, INVESTMENT_MOVEMENT -> { }
            }
        }
        return new MonthlyTotals(month, currency, expenses, income);
    }
}
