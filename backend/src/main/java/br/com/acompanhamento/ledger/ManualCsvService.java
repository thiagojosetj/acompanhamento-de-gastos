package br.com.acompanhamento.ledger;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ManualCsvService {
    private final JdbcTemplate jdbc;
    private final LedgerRepository ledger;
    public ManualCsvService(JdbcTemplate jdbc, LedgerRepository ledger) { this.jdbc = jdbc; this.ledger = ledger; }

    @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public List<Preview> preview(String owner, List<ManualCsv.Row> rows) {
        List<Preview> result = new ArrayList<>();
        for (ManualCsv.Row row : rows) {
            var matches = jdbc.query("SELECT t.original_occurred_on, t.original_description, t.original_amount_minor, t.original_kind, t.deleted_at FROM manual_csv_rows c JOIN manual_transactions t ON t.owner_id = c.owner_id AND t.id = c.transaction_id WHERE c.owner_id = ? AND c.external_id = ?",
                    (rs, i) -> rs.getTimestamp(5) == null && row.date().equals(rs.getObject(1, LocalDate.class)) && row.description().equals(rs.getString(2)) && row.amountMinor() == rs.getLong(3) && row.kind().name().equals(rs.getString(4)), owner, row.id());
            result.add(new Preview(row.id(), row.date().toString(), row.description(), row.amountMinor(), row.kind().name(), matches.isEmpty() ? "NEW" : matches.get(0) ? "REPEATED" : "CONFLICT", false));
        }
        return result.stream().map(row -> {
            if (!"NEW".equals(row.state())) return row;
            boolean inBatch = result.stream().anyMatch(other -> other != row && "NEW".equals(other.state())
                    && row.date().equals(other.date()) && row.amountMinor() == other.amountMinor() && row.kind().equals(other.kind()));
            boolean possible = inBatch || Boolean.TRUE.equals(jdbc.queryForObject(
                    "SELECT EXISTS (SELECT 1 FROM manual_transactions WHERE owner_id = ? AND deleted_at IS NULL AND occurred_on = ? AND amount_minor = ? AND kind = ?)",
                    Boolean.class, owner, LocalDate.parse(row.date()), row.amountMinor(), row.kind()));
            return new Preview(row.id(), row.date(), row.description(), row.amountMinor(), row.kind(), row.state(), possible);
        }).toList();
    }

    public record Preview(String id, String date, String description, long amountMinor, String kind, String state,
            boolean possibleDuplicate) { }

    @Transactional
    public void apply(String owner, UUID operation, String digest, List<ManualCsv.Row> rows) {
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
        UUID first = null;
        for (ManualCsv.Row row : rows) {
            var existing = jdbc.query("SELECT t.id, t.original_occurred_on, t.original_description, t.original_amount_minor, t.original_kind, t.deleted_at FROM manual_csv_rows c JOIN manual_transactions t ON t.owner_id = c.owner_id AND t.id = c.transaction_id WHERE c.owner_id = ? AND c.external_id = ? FOR UPDATE OF t",
                    (rs, i) -> {
                        if (rs.getTimestamp(6) != null || !row.date().equals(rs.getObject(2, LocalDate.class)) || !row.description().equals(rs.getString(3)) || row.amountMinor() != rs.getLong(4) || !row.kind().name().equals(rs.getString(5))) throw new ResponseStatusException(HttpStatus.CONFLICT);
                        return rs.getObject(1, UUID.class);
                    }, owner, row.id());
            UUID id;
            if (existing.isEmpty()) {
                id = ledger.insert(UUID.randomUUID(), UUID.randomUUID(), owner, row.date(), row.description(), row.amountMinor(), row.kind());
                jdbc.update("INSERT INTO manual_csv_rows (owner_id, external_id, transaction_id) VALUES (?, ?, ?)", owner, row.id(), id);
            } else id = existing.get(0);
            if (first == null) first = id;
        }
        jdbc.update("INSERT INTO ledger_operations (owner_id, id, status, action, payload, transaction_id) VALUES (?, ?, 'APPLIED', 'IMPORT', jsonb_build_object('sha256', ?::text), ?)", owner, operation, digest, first);
    }
}
