package br.com.acompanhamento.ledger;

import java.security.Principal;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AccountOperationService {
    private final JdbcTemplate jdbc;
    public AccountOperationService(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    public record Input(String action, UUID accountId, Long revision, Long balanceRevision, String name, String kind, Long amountMinor, LocalDate date) {
        @Override public String toString() { return "Input[redacted]"; }
    }
    private record Versions(long metadata, long balance) { }

    @Transactional
    public void apply(UUID id, Input input, Principal principal) {
        String owner = principal.getName();
        LedgerOperationController.lock(jdbc, owner, id);
        LedgerOperationController.rejectOtherReservations(jdbc, owner, id, "none");
        var existing = jdbc.query("SELECT status, action, payload = jsonb_build_object('accountId', ?::text, 'revision', ?::bigint, 'balanceRevision', ?::bigint, 'name', ?::text, 'kind', ?::text, 'amountMinor', ?::bigint, 'date', ?::text) FROM ledger_operations WHERE owner_id = ? AND id = ?",
                (rs, row) -> "APPLIED".equals(rs.getString(1)) && input.action().equals(rs.getString(2)) && rs.getBoolean(3), text(input.accountId()), input.revision(), input.balanceRevision(), input.name(), input.kind(), input.amountMinor(), text(input.date()), owner, id);
        if (!existing.isEmpty()) { if (!existing.get(0)) throw new ResponseStatusException(HttpStatus.CONFLICT); return; }
        if (Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM manual_transactions WHERE owner_id = ? AND request_id = ?)", Boolean.class, owner, id))) throw new ResponseStatusException(HttpStatus.CONFLICT);
        try {
            if ("ACCOUNT_CREATE".equals(input.action())) jdbc.update("INSERT INTO manual_accounts (id, owner_id, name, kind) VALUES (?, ?, ?, ?)", id, owner, input.name(), input.kind());
            else {
                var rows = jdbc.query("SELECT metadata_revision, balance_revision FROM manual_accounts WHERE owner_id = ? AND id = ? FOR UPDATE", (rs, row) -> new Versions(rs.getLong(1), rs.getLong(2)), owner, input.accountId());
                if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
                Versions current = rows.get(0);
                switch (input.action()) {
                    case "ACCOUNT_EDIT" -> {
                        if (current.metadata() != input.revision()) throw new ResponseStatusException(HttpStatus.CONFLICT);
                        jdbc.update("UPDATE manual_accounts SET name = ?, kind = ?, metadata_revision = metadata_revision + 1 WHERE owner_id = ? AND id = ?", input.name(), input.kind(), owner, input.accountId());
                    }
                    case "ACCOUNT_DELETE" -> {
                        if (current.metadata() != input.revision() || current.balance() != input.balanceRevision()) throw new ResponseStatusException(HttpStatus.CONFLICT);
                        jdbc.update("DELETE FROM manual_accounts WHERE owner_id = ? AND id = ?", owner, input.accountId());
                    }
                    case "ACCOUNT_BALANCE" -> {
                        if (current.balance() != input.revision()) throw new ResponseStatusException(HttpStatus.CONFLICT);
                        jdbc.update("UPDATE manual_accounts SET balance_minor = ?, balance_date = ?, balance_revision = balance_revision + 1 WHERE owner_id = ? AND id = ?", input.amountMinor(), input.date() == null ? null : java.sql.Date.valueOf(input.date()), owner, input.accountId());
                    }
                    default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
                }
            }
        } catch (DataIntegrityViolationException error) { throw new ResponseStatusException(HttpStatus.CONFLICT); }
        jdbc.update("INSERT INTO ledger_operations (owner_id, id, status, action, transaction_id, payload) VALUES (?, ?, 'APPLIED', ?, NULL, jsonb_build_object('accountId', ?::text, 'revision', ?::bigint, 'balanceRevision', ?::bigint, 'name', ?::text, 'kind', ?::text, 'amountMinor', ?::bigint, 'date', ?::text))", owner, id, input.action(), text(input.accountId()), input.revision(), input.balanceRevision(), input.name(), input.kind(), input.amountMinor(), text(input.date()));
    }
    private static String text(Object value) { return value == null ? null : value.toString(); }
}
