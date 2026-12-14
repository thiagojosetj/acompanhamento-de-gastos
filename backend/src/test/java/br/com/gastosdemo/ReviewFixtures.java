package br.com.gastosdemo;

import java.time.LocalDate;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/** Synthetic records for a fresh, migrated review schema. The caller owns the transaction. */
final class ReviewFixtures {
    private static final String OWNER = "demo";
    private static final LocalDate FIRST = LocalDate.of(2026, 12, 1);

    private ReviewFixtures() { }

    static void seed(JdbcTemplate jdbc) {
        UUID first = id("31"), second = id("32"), replacement = id("43");
        jdbc.update("INSERT INTO reconciliation_sources (owner_id, id) VALUES (?, ?), (?, ?)",
                OWNER, first, OWNER, second);

        // The legacy capture predates the binding and must never acquire inferred provenance.
        jdbc.update("""
                INSERT INTO reconciliation_captures (owner_id, id, source_id, captured_at)
                VALUES (?, ?, ?, TIMESTAMPTZ '2026-10-01 12:00:00+00')
                """, OWNER, id("18"), second);
        jdbc.update("""
                INSERT INTO synthetic_source_bindings (owner_id, source_id, item_id)
                VALUES (?, ?, ?), (?, ?, ?)
                """, OWNER, first, id("41"), OWNER, second, id("42"));

        // Keep the original generation on this capture. V33 records the subsequent item change.
        capture(jdbc, second, "16", 18_750L, FIRST.minusDays(1), "CONFIRMED", "PERSONAL");
        jdbc.update("UPDATE synthetic_source_bindings SET item_id = ? WHERE owner_id = ? AND source_id = ?",
                replacement, OWNER, second);
        jdbc.update("""
                INSERT INTO synthetic_binding_reviews (owner_id, source_id, item_generation, item_id)
                VALUES (?, ?, 2, ?)
                """, OWNER, second, replacement);

        capture(jdbc, first, "11", 4_275L, FIRST, "CONFIRMED", "PERSONAL");
        capture(jdbc, second, "12", 125_000L, FIRST.plusDays(1), "CONFIRMED", "PERSONAL");
        capture(jdbc, first, "13", -3_650L, FIRST.plusDays(2), "PENDING", "PERSONAL");
        UUID disputed = capture(jdbc, second, "14", 7_980L, FIRST.plusDays(3), "CONFIRMED", "PERSONAL");
        jdbc.update("""
                INSERT INTO reconciliation_conflicts (owner_id, id, capture_id, incoming_amount_minor,
                    incoming_currency, incoming_occurred_on, incoming_state, review_state)
                VALUES (?, ?, ?, 8100, 'BRL', ?, 'CONFIRMED', 'OPEN')
                """, OWNER, id("51"), disputed, FIRST.plusDays(3));
        capture(jdbc, first, "15", null, FIRST.plusDays(4), "PENDING", "PERSONAL");
        capture(jdbc, second, "17", 9_999L, null, "UNKNOWN", "SANDBOX");

        manual(jdbc, "21", FIRST, 4_275, "EXPENSE");
        manual(jdbc, "22", FIRST.plusDays(1), 125_000, "INCOME");
        manual(jdbc, "23", FIRST.plusDays(2), 25_000, "OWN_TRANSFER");
        manual(jdbc, "24", FIRST.plusDays(3), 7_980, "CARD_PURCHASE");
        manual(jdbc, "25", FIRST.plusDays(4), 18_750, "INVOICE_PAYMENT");
    }

    private static UUID capture(JdbcTemplate jdbc, UUID source, String prefix, Long amountMinor,
                                LocalDate date, String state, String reader) {
        UUID capture = id(prefix);
        jdbc.update("""
                INSERT INTO reconciliation_captures (owner_id, id, source_id, amount_minor, currency,
                    occurred_on, capture_state)
                VALUES (?, ?, ?, ?, 'BRL', ?, ?)
                """, OWNER, capture, source, amountMinor, date, state);
        int inserted = jdbc.update("""
                INSERT INTO synthetic_capture_provenance (owner_id, capture_id, source_id, item_id, item_generation, reader)
                SELECT owner_id, ?, source_id, item_id, item_generation, ?
                FROM synthetic_source_bindings WHERE owner_id = ? AND source_id = ?
                """, capture, reader, OWNER, source);
        if (inserted != 1) throw new IllegalStateException("Missing review binding");
        return capture;
    }

    private static void manual(JdbcTemplate jdbc, String prefix, LocalDate date, long amountMinor, String kind) {
        jdbc.update("""
                INSERT INTO manual_transactions (owner_id, id, occurred_on, description, amount_minor, kind)
                VALUES (?, ?, ?, ?, ?, ?)
                """, OWNER, id(prefix), date, UUID.randomUUID().toString(), amountMinor, kind);
    }

    // Only the leading byte is fixed, so cursor order is reproducible across disposable schemas.
    private static UUID id(String prefix) {
        return UUID.fromString(prefix + UUID.randomUUID().toString().substring(2));
    }
}
