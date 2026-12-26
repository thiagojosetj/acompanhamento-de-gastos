package br.com.acompanhamento.ledger;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ManualCsvService {
    private static final Pattern CARD_ID = Pattern.compile("(ofx_card_[0-9a-f]{32})(_[0-9a-f]{32})?");
    private final JdbcTemplate jdbc;
    private final LedgerRepository ledger;
    public ManualCsvService(JdbcTemplate jdbc, LedgerRepository ledger) { this.jdbc = jdbc; this.ledger = ledger; }

    // A legacy ID has no issuer. Two different explicit issuers must never match each other.
    // Only a strictly validated hex ID can contribute to the bound PostgreSQL expression.
    private static String otherCardVersion(String id) {
        var match = CARD_ID.matcher(id);
        if (!match.matches()) return null;
        return "^" + match.group(1) + (match.group(2) == null ? "_[0-9a-f]{32}$" : "$");
    }

    @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public List<Preview> preview(String owner, List<ManualCsv.Row> rows) {
        if (rows.isEmpty()) return List.of();
        List<ManualCsv.Row> input = List.copyOf(rows);
        UUID accountId = batchAccount(input);
        requireAccount(owner, accountId, false);
        // Only the number of placeholders depends on the batch. Every value is a bound parameter.
        String values = String.join(", ", Collections.nCopies(input.size(), "(?::integer, ?::text, ?::date, ?::bigint, ?::text, ?::text)"));
        List<Object> parameters = new ArrayList<>();
        for (int ordinal = 0; ordinal < input.size(); ordinal++) {
            ManualCsv.Row row = input.get(ordinal);
            Collections.addAll(parameters, ordinal, row.id(), row.date(), row.amountMinor(), row.kind().name(), otherCardVersion(row.id()));
        }
        Collections.addAll(parameters, owner, owner, owner);
        String sql = """
                WITH input_rows(ordinal, external_id, occurred_on, amount_minor, kind, other_version) AS (VALUES %s),
                matched AS (
                    SELECT i.*, t.id AS transaction_id, t.deleted_at, t.original_occurred_on,
                           i.other_version IS NOT NULL AND (
                               EXISTS (SELECT 1 FROM input_rows b WHERE b.external_id ~ i.other_version)
                               OR EXISTS (SELECT 1 FROM manual_csv_rows h WHERE h.owner_id = ? AND h.external_id ~ i.other_version)
                           ) AS ambiguous_card,
                           t.original_description, t.original_amount_minor, t.original_kind,
                           t.occurred_on = t.original_occurred_on AND t.description = t.original_description
                               AND t.amount_minor = t.original_amount_minor AND t.kind = t.original_kind AS matches_current
                    FROM input_rows i
                    LEFT JOIN manual_csv_rows c ON c.owner_id = ? AND c.external_id = i.external_id
                    LEFT JOIN manual_transactions t ON t.owner_id = c.owner_id AND t.id = c.transaction_id
                ),
                new_keys AS (
                    SELECT occurred_on, amount_minor, kind, count(*) > 1 AS repeated_in_batch
                    FROM matched WHERE transaction_id IS NULL AND NOT ambiguous_card
                    GROUP BY occurred_on, amount_minor, kind
                ),
                possible AS (
                    SELECT k.*, k.repeated_in_batch OR EXISTS (
                        SELECT 1 FROM manual_transactions t
                        WHERE t.owner_id = ? AND t.deleted_at IS NULL AND t.occurred_on = k.occurred_on
                            AND t.amount_minor = k.amount_minor AND t.kind = k.kind
                    ) AS possible_duplicate
                    FROM new_keys k
                )
                SELECT m.ordinal, m.transaction_id, m.deleted_at, m.original_occurred_on, m.ambiguous_card,
                       m.original_description, m.original_amount_minor, m.original_kind, m.matches_current,
                       m.transaction_id IS NULL AND COALESCE(p.possible_duplicate, false) AS possible_duplicate
                FROM matched m
                LEFT JOIN possible p USING (occurred_on, amount_minor, kind)
                ORDER BY m.ordinal
                """.formatted(values);
        return List.copyOf(jdbc.query(sql, (rs, index) -> {
            ManualCsv.Row row = input.get(rs.getInt("ordinal"));
            boolean ambiguous = rs.getBoolean("ambiguous_card");
            boolean isNew = !ambiguous && rs.getObject("transaction_id", UUID.class) == null;
            boolean repeated = !ambiguous && !isNew && rs.getTimestamp("deleted_at") == null
                    && row.date().equals(rs.getObject("original_occurred_on", LocalDate.class))
                    && row.description().equals(rs.getString("original_description"))
                    && row.amountMinor() == rs.getLong("original_amount_minor")
                    && row.kind().name().equals(rs.getString("original_kind"));
            String state = isNew ? "NEW" : repeated ? "REPEATED" : "CONFLICT";
            return new Preview(row.id(), row.date().toString(), row.description(), row.amountMinor(), row.kind().name(),
                    state, isNew && rs.getBoolean("possible_duplicate"), accountId, repeated ? rs.getBoolean("matches_current") : null);
        }, parameters.toArray()));
    }

    public record Preview(String id, String date, String description, long amountMinor, String kind, String state,
            boolean possibleDuplicate, @JsonInclude(JsonInclude.Include.NON_NULL) UUID accountId,
            @JsonInclude(JsonInclude.Include.NON_NULL) Boolean matchesCurrent) { }

    private static UUID batchAccount(List<ManualCsv.Row> rows) {
        UUID account = rows.isEmpty() ? null : rows.getFirst().accountId();
        if (rows.stream().anyMatch(row -> !Objects.equals(account, row.accountId()))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        return account;
    }

    private void requireAccount(String owner, UUID accountId, boolean lock) {
        if (accountId == null) return;
        String sql = "SELECT id FROM manual_accounts WHERE owner_id = ? AND id = ?" + (lock ? " FOR KEY SHARE" : "");
        if (jdbc.query(sql, (rs, index) -> rs.getObject("id", UUID.class), owner, accountId).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }

    @Transactional
    public void apply(String owner, UUID operation, String digest, List<ManualCsv.Row> rows) {
        UUID accountId = batchAccount(rows);
        LedgerOperationController.lock(jdbc, owner, operation);
        LedgerOperationController.rejectOtherReservations(jdbc, owner, operation, "none");
        var previous = jdbc.query("SELECT status, action, payload->>'sha256' FROM ledger_operations WHERE owner_id = ? AND id = ?",
                (rs, i) -> new String[] {rs.getString(1), rs.getString(2), rs.getString(3)}, owner, operation);
        if (!previous.isEmpty()) {
            String[] receipt = previous.get(0);
            if (!"APPLIED".equals(receipt[0]) || !"IMPORT".equals(receipt[1]) || !digest.equals(receipt[2])) throw new ResponseStatusException(HttpStatus.CONFLICT);
            return;
        }
        Boolean legacy = jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM manual_transactions WHERE owner_id = ? AND request_id = ?)", Boolean.class, owner, operation);
        if (Boolean.TRUE.equals(legacy)) throw new ResponseStatusException(HttpStatus.CONFLICT);
        jdbc.queryForObject("SELECT pg_advisory_xact_lock(hashtextextended(?, 23)) IS NULL", Boolean.class, owner);
        requireAccount(owner, accountId, true);
        UUID first = null;
        for (ManualCsv.Row row : rows) {
            // Recheck under the owner lock, including earlier rows of this transaction.
            var existing = jdbc.query("""
                    SELECT t.id, t.original_occurred_on, t.original_description, t.original_amount_minor,
                           t.original_kind, t.deleted_at, c.external_id
                    FROM manual_csv_rows c
                    JOIN manual_transactions t ON t.owner_id = c.owner_id AND t.id = c.transaction_id
                    WHERE c.owner_id = ? AND (c.external_id = ? OR c.external_id ~ ?::text)
                    FOR UPDATE OF t
                    """,
                    (rs, i) -> {
                        if (!row.id().equals(rs.getString("external_id"))) throw new ResponseStatusException(HttpStatus.CONFLICT);
                        if (rs.getTimestamp(6) != null || !row.date().equals(rs.getObject(2, LocalDate.class)) || !row.description().equals(rs.getString(3)) || row.amountMinor() != rs.getLong(4) || !row.kind().name().equals(rs.getString(5))) throw new ResponseStatusException(HttpStatus.CONFLICT);
                        return rs.getObject(1, UUID.class);
                    }, owner, row.id(), otherCardVersion(row.id()));
            UUID id;
            if (existing.isEmpty()) {
                UUID newId = UUID.randomUUID();
                id = ledger.insert(newId, UUID.randomUUID(), owner, row.date(), row.description(), row.amountMinor(), row.kind(), accountId);
                if (accountId != null && !id.equals(newId)) throw new ResponseStatusException(HttpStatus.CONFLICT);
                jdbc.update("INSERT INTO manual_csv_rows (owner_id, external_id, transaction_id) VALUES (?, ?, ?)", owner, row.id(), id);
            } else id = existing.get(0);
            if (first == null) first = id;
        }
        jdbc.update("INSERT INTO ledger_operations (owner_id, id, status, action, payload, transaction_id) VALUES (?, ?, 'APPLIED', 'IMPORT', jsonb_build_object('sha256', ?::text), ?)", owner, operation, digest, first);
    }
}
