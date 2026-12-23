package br.com.acompanhamento.integration.pluggy;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** Compares provider-derived identifiers with the owner's existing manual CSV imports. */
@Service
public class PassportImportHistory {
    private final JdbcTemplate jdbc;

    public PassportImportHistory(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public enum State { NEW, IMPORTED, CHECK, UNKNOWN }

    public Map<String, State> compare(String owner, List<PassportClient.Account> accounts) {
        var movements = new HashMap<String, Candidate>();
        for (var account : accounts) {
            for (var movement : account.movements()) {
                movements.put(movement.id(), new Candidate(account.card(), movement));
            }
        }
        if (movements.isEmpty()) return Map.of();

        // A single statement sees all of this source's rows at the same PostgreSQL snapshot.
        String placeholders = String.join(", ", Collections.nCopies(movements.size(), "?"));
        List<Object> parameters = new ArrayList<>();
        parameters.add(owner);
        parameters.addAll(movements.keySet());
        String sql = """
                SELECT c.external_id, t.deleted_at, t.original_occurred_on, t.original_description,
                       t.original_amount_minor, t.original_kind,
                       (t.occurred_on = t.original_occurred_on
                        AND t.description = t.original_description
                        AND t.amount_minor = t.original_amount_minor
                        AND t.kind = t.original_kind) AS unchanged
                FROM manual_csv_rows c
                JOIN manual_transactions t ON t.owner_id = c.owner_id AND t.id = c.transaction_id
                WHERE c.owner_id = ? AND c.external_id IN (%s)
                """.formatted(placeholders);
        var result = new HashMap<String, State>();
        movements.keySet().forEach(id -> result.put(id, State.NEW));
        jdbc.query(sql, rs -> {
            String id = rs.getString("external_id");
            Candidate candidate = movements.get(id);
            PassportClient.Movement movement = candidate.movement();
            boolean identical = rs.getTimestamp("deleted_at") == null && rs.getBoolean("unchanged")
                    && LocalDate.parse(movement.date()).equals(rs.getObject("original_occurred_on", LocalDate.class))
                    && movement.description().equals(rs.getString("original_description"))
                    && Math.abs(Long.parseLong(movement.amountMinor())) == rs.getLong("original_amount_minor")
                    && compatible(candidate.card(), movement.type(), rs.getString("original_kind"));
            result.put(id, identical ? State.IMPORTED : State.CHECK);
        }, parameters.toArray());
        return Map.copyOf(result);
    }

    static boolean compatible(boolean card, String type, String kind) {
        if (card) return "DEBIT".equals(type) && "CARD_PURCHASE".equals(kind);
        return switch (type) {
            case "DEBIT" -> "EXPENSE".equals(kind) || "INVOICE_PAYMENT".equals(kind);
            case "CREDIT" -> "INCOME".equals(kind);
            default -> false;
        };
    }

    private record Candidate(boolean card, PassportClient.Movement movement) {
        @Override public String toString() { return "Candidate[redacted]"; }
    }
}
