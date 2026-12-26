package br.com.acompanhamento.ledger;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

/** A transaction-wide snapshot can miss a write committed before we acquired its lock. */
final class LedgerWriteIsolation {
    private static final long REQUEST_NAMESPACE = 2;
    private static final String CURRENT = "current_setting('transaction_isolation') = 'read committed'";

    private LedgerWriteIsolation() { }

    static void requireFreshStatements(JdbcTemplate jdbc) {
        if (!Boolean.TRUE.equals(jdbc.queryForObject("SELECT " + CURRENT, Boolean.class))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
    }

    static void lockRequests(JdbcTemplate jdbc, String owner, List<UUID> requests) {
        if (requests.size() == 1) {
            lock(jdbc, owner + ":" + requests.getFirst(), REQUEST_NAMESPACE);
            return;
        }
        String values = String.join(", ", Collections.nCopies(requests.size(), "(?::text)"));
        var parameters = new ArrayList<Object>();
        parameters.add(REQUEST_NAMESPACE);
        requests.stream().sorted().forEach(id -> parameters.add(owner + ":" + id));
        String sql = "SELECT pg_advisory_xact_lock(hashtextextended(v.key, ?)) FROM (VALUES " + values
                + ") AS v(key) WHERE " + CURRENT;
        if (jdbc.queryForList(sql, parameters.toArray()).size() != requests.size()) {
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
