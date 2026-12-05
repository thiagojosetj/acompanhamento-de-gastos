package br.com.acompanhamento.ledger;

import java.security.Principal;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class LedgerAssignmentService {
    private final JdbcTemplate jdbc;
    private final CategoryController categories;
    private final AccountController accounts;
    public LedgerAssignmentService(JdbcTemplate jdbc, CategoryController categories, AccountController accounts) {
        this.jdbc = jdbc; this.categories = categories; this.accounts = accounts;
    }

    @Transactional
    public ResponseEntity<Void> apply(UUID id, String action, UUID target, long revision, UUID value, Principal principal) {
        String owner = principal.getName(); LedgerOperationController.lock(jdbc, owner, id);
        LedgerOperationController.rejectOtherReservations(jdbc, owner, id, "none");
        var existing = jdbc.query("SELECT status, action, transaction_id, payload = jsonb_build_object('action', ?::text, 'target', ?::text, 'revision', ?::bigint, 'value', ?::text) FROM ledger_operations WHERE owner_id = ? AND id = ?",
                (rs, row) -> "APPLIED".equals(rs.getString(1)) && action.equals(rs.getString(2)) && target.equals(rs.getObject(3, UUID.class)) && rs.getBoolean(4),
                action, target.toString(), revision, value == null ? null : value.toString(), owner, id);
        if (!existing.isEmpty()) { if (!existing.get(0)) throw new ResponseStatusException(HttpStatus.CONFLICT); return ResponseEntity.noContent().build(); }
        Boolean legacy = jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM manual_transactions WHERE owner_id = ? AND request_id = ?)", Boolean.class, owner, id);
        if (Boolean.TRUE.equals(legacy)) throw new ResponseStatusException(HttpStatus.CONFLICT);
        if ("CATEGORY".equals(action)) categories.assign(target, new CategoryController.Assignment(value, revision), principal);
        else accounts.assign(target, new AccountController.Assignment(value, revision), principal);
        jdbc.update("INSERT INTO ledger_operations (owner_id, id, status, action, transaction_id, payload) VALUES (?, ?, 'APPLIED', ?, ?, jsonb_build_object('action', ?::text, 'target', ?::text, 'revision', ?::bigint, 'value', ?::text))",
                owner, id, action, target, action, target.toString(), revision, value == null ? null : value.toString());
        return ResponseEntity.noContent().build();
    }
}
