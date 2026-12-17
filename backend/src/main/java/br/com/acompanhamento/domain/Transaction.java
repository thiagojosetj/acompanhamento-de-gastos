package br.com.acompanhamento.domain;

import java.time.LocalDate;
import java.util.Currency;
import java.util.Objects;

/** A single supplied financial event, with an unsigned amount in minor currency units. */
public record Transaction(LocalDate date, long amountMinor, Currency currency, Kind kind, Status status) {
    public Transaction {
        Objects.requireNonNull(date, "date");
        Objects.requireNonNull(currency, "currency");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(status, "status");
        if (amountMinor <= 0) {
            throw new IllegalArgumentException("amountMinor must be positive");
        }
    }

    @Override
    public String toString() {
        return "Transaction[redacted]";
    }

    public enum Kind {
        EXPENSE, CARD_PURCHASE, INCOME, OWN_TRANSFER, INVOICE_PAYMENT, INVESTMENT_MOVEMENT;

        public boolean isExpense() {
            return this == EXPENSE || this == CARD_PURCHASE;
        }
    }

    public enum Status {
        CONFIRMED, PENDING, PROJECTED
    }
}
