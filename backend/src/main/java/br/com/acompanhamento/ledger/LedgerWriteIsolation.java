package br.com.acompanhamento.ledger;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

/** A transaction-wide snapshot can miss a write committed before we acquired its lock. */
final class LedgerWriteIsolation {
    private static final String CURRENT = "current_setting('transaction_isolation') = 'read committed'";

    private LedgerWriteIsolation() { }

    static void requireFreshStatements(JdbcTemplate jdbc) {
        if (!Boolean.TRUE.equals(jdbc.queryForObject("SELECT " + CURRENT, Boolean.class))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
    }

    static void lock(JdbcTemplate jdbc, String key, long namespace) {
        // Keep the same hash and lock lifetime, including for each imported row. An unsafe
        // snapshot filters out the only row, so no lock or extra round trip is necessary.
        if (jdbc.queryForList("SELECT pg_advisory_xact_lock(hashtextextended(?, ?)) WHERE " + CURRENT,
                key, namespace).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
    }
}
