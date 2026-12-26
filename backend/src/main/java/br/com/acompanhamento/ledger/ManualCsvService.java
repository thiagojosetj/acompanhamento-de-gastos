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
    private static String cardKey(String id) {
        var match = CARD_ID.matcher(id);
        return match.matches() ? match.group(1) : null;
    }

    private record Match(UUID transactionId, boolean conflict, boolean possibleDuplicate, boolean matchesCurrent) {
        @Override public String toString() { return "Match[redacted]"; }
    }

    @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public List<Preview> preview(String owner, List<ManualCsv.Row> rows) {
        if (rows.isEmpty()) return List.of();
        List<ManualCsv.Row> input = List.copyOf(rows);
        UUID accountId = batchAccount(input);
        requireAccount(owner, accountId, false);
        var matches = lookup(owner, input, false);
        var result = new ArrayList<Preview>(input.size());
        for (int i = 0; i < input.size(); i++) {
            var row = input.get(i);
            var match = matches.get(i);
            String state = match.conflict() ? "CONFLICT" : match.transactionId() == null ? "NEW" : "REPEATED";
            result.add(new Preview(row.id(), row.date().toString(), row.description(), row.amountMinor(), row.kind().name(),
                    state, "NEW".equals(state) && match.possibleDuplicate(), accountId,
                    "REPEATED".equals(state) ? match.matchesCurrent() : null));
        }
        return List.copyOf(result);
    }

    // Only the number of placeholders depends on the batch. All data are bound.
    // Lock the matching transactions before the outer join so new lines need no row lock.
    private List<Match> lookup(String owner, List<ManualCsv.Row> input, boolean lock) {
        String values = String.join(", ", Collections.nCopies(input.size(), "(?::integer, ?::text, ?::date, ?::bigint, ?::text, ?::text)"));
        List<Object> parameters = new ArrayList<>();
        for (int ordinal = 0; ordinal < input.size(); ordinal++) {
            ManualCsv.Row row = input.get(ordinal);
            Collections.addAll(parameters, ordinal, row.id(), row.date(), row.amountMinor(), row.kind().name(), cardKey(row.id()));
        }
        Collections.addAll(parameters, owner, owner, owner);
        String sql = """
                WITH input_rows(ordinal, external_id, occurred_on, amount_minor, kind, card_key) AS (VALUES %s),
                legacy AS (SELECT card_key FROM input_rows WHERE external_id = card_key),
                qualified AS (SELECT DISTINCT card_key FROM input_rows WHERE external_id <> card_key),
                ambiguous AS (
                    SELECT card_key FROM legacy JOIN qualified USING (card_key)
                    UNION
                    SELECT q.card_key FROM qualified q
                    JOIN manual_csv_rows h ON h.owner_id = ? AND h.external_id = q.card_key
                    UNION
                    SELECT card_key FROM legacy JOIN (
                        -- Validate the 33-character issuer suffix only once per historical ID.
                        SELECT DISTINCT left(h.external_id, -33) AS card_key
                        FROM manual_csv_rows h
                        WHERE h.owner_id = ? AND EXISTS (SELECT 1 FROM legacy)
                            AND starts_with(right(h.external_id, 33), '_')
                            AND translate(right(h.external_id, 32), '0123456789abcdef', '') = ''
                    ) AS history USING (card_key)
                ),
                recorded AS (
                    SELECT c.external_id, t.id AS transaction_id, t.deleted_at, t.original_occurred_on,
                           t.original_description, t.original_amount_minor, t.original_kind,
                           t.occurred_on = t.original_occurred_on AND t.description = t.original_description
                               AND t.amount_minor = t.original_amount_minor AND t.kind = t.original_kind AS matches_current
                    FROM input_rows i
                    JOIN manual_csv_rows c ON c.owner_id = ? AND c.external_id = i.external_id
                    JOIN manual_transactions t ON t.owner_id = c.owner_id AND t.id = c.transaction_id
                    %s
                ),
                matched AS (
                    SELECT i.*, r.transaction_id, r.deleted_at, r.original_occurred_on, r.original_description,
                           r.original_amount_minor, r.original_kind, r.matches_current, a.card_key IS NOT NULL AS ambiguous_card
                    FROM input_rows i
                    LEFT JOIN recorded r ON r.external_id = i.external_id
                    LEFT JOIN ambiguous a ON a.card_key = i.card_key
                )
                """.formatted(values, lock ? "ORDER BY t.id FOR UPDATE OF t" : "");
        if (lock) {
            sql += "SELECT m.*, false AS possible_duplicate FROM matched m ORDER BY m.ordinal";
        } else {
            parameters.add(owner);
            sql += DUPLICATE_WARNINGS;
        }
        return jdbc.query(sql, (rs, index) -> {
            ManualCsv.Row row = input.get(rs.getInt("ordinal"));
            UUID id = rs.getObject("transaction_id", UUID.class);
            boolean conflict = rs.getBoolean("ambiguous_card") || id != null && (
                    rs.getTimestamp("deleted_at") != null
                    || !row.date().equals(rs.getObject("original_occurred_on", LocalDate.class))
                    || !row.description().equals(rs.getString("original_description"))
                    || row.amountMinor() != rs.getLong("original_amount_minor")
                    || !row.kind().name().equals(rs.getString("original_kind")));
            return new Match(id, conflict, rs.getBoolean("possible_duplicate"), rs.getBoolean("matches_current"));
        }, parameters.toArray());
    }

    private static final String DUPLICATE_WARNINGS = """
            , new_keys AS (
                SELECT occurred_on, amount_minor, kind, count(*) > 1 AS repeated_in_batch
                FROM matched WHERE transaction_id IS NULL AND NOT ambiguous_card
                GROUP BY occurred_on, amount_minor, kind
            ),
            possible AS (
                SELECT k.*, k.repeated_in_batch OR t.occurred_on IS NOT NULL AS possible_duplicate
                FROM new_keys k
                LEFT JOIN (
                    SELECT DISTINCT occurred_on, amount_minor, kind FROM manual_transactions
                    WHERE owner_id = ? AND deleted_at IS NULL AND occurred_on IN (SELECT occurred_on FROM new_keys)
                ) t USING (occurred_on, amount_minor, kind)
            )
            SELECT m.*, COALESCE(p.possible_duplicate, false) AS possible_duplicate
            FROM matched m
            LEFT JOIN possible p USING (occurred_on, amount_minor, kind)
            ORDER BY m.ordinal
            """;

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
        List<ManualCsv.Row> input = List.copyOf(rows);
        if (input.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        UUID accountId = batchAccount(input);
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
        var matches = lookup(owner, input, true);
        var pending = new ArrayList<LedgerRepository.ImportRow>();
        UUID first = null;
        for (int i = 0; i < input.size(); i++) {
            var match = matches.get(i);
            if (match.conflict()) throw new ResponseStatusException(HttpStatus.CONFLICT);
            UUID id = match.transactionId();
            if (id == null) {
                id = UUID.randomUUID();
                pending.add(new LedgerRepository.ImportRow(id, UUID.randomUUID(), input.get(i)));
            }
            if (i == 0) first = id;
        }
        if (!pending.isEmpty()) ledger.insertImports(owner, operation, pending);
        jdbc.update("INSERT INTO ledger_operations (owner_id, id, status, action, payload, transaction_id) VALUES (?, ?, 'APPLIED', 'IMPORT', jsonb_build_object('sha256', ?::text), ?)", owner, operation, digest, first);
    }
}
