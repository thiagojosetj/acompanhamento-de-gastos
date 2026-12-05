package br.com.acompanhamento.ledger;

import java.security.Principal;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class BudgetOperationService {
    private final JdbcTemplate jdbc;
    private final BudgetController budgets;
    public BudgetOperationService(JdbcTemplate jdbc, BudgetController budgets) { this.jdbc = jdbc; this.budgets = budgets; }
    public record Input(String month, UUID categoryId, Long amountMinor, Long revision) {
        @Override public String toString() { return "Input[redacted]"; }
    }
    @Transactional
    public void reserve(UUID id, Input input, Principal principal) {
        String owner=principal.getName(); LedgerOperationController.lock(jdbc, owner, id);
        LedgerOperationController.rejectOtherReservations(jdbc, owner, id, "budget");
        LedgerOperationController.rejectLegacyRequest(jdbc, owner, id);
        var previous=jdbc.query("SELECT status,action,payload = jsonb_build_object('month', ?::text, 'categoryId', ?::text, 'amountMinor', ?::bigint, 'revision', ?::bigint) FROM ledger_operations WHERE owner_id=? AND id=?", (rs,n)->"APPLIED".equals(rs.getString(1)) && "BUDGET_SET".equals(rs.getString(2)) && rs.getBoolean(3), input.month(),input.categoryId().toString(),input.amountMinor(),input.revision(),owner,id);
        if (!previous.isEmpty()) { if (!previous.get(0)) throw new ResponseStatusException(HttpStatus.CONFLICT); return; }
        if (!Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM manual_categories WHERE owner_id=? AND id=?)",Boolean.class,owner,input.categoryId()))) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        jdbc.update("INSERT INTO budget_operation_reservations(owner_id,operation_id,budget_month,category_id,amount_minor,revision) VALUES (?,?,?::date,?,?,?) ON CONFLICT DO NOTHING",owner,id,input.month()+"-01",input.categoryId(),input.amountMinor(),input.revision());
        Boolean same=jdbc.queryForObject("SELECT budget_month=?::date AND category_id=? AND amount_minor IS NOT DISTINCT FROM ?::bigint AND revision IS NOT DISTINCT FROM ?::bigint FROM budget_operation_reservations WHERE owner_id=? AND operation_id=?",Boolean.class,input.month()+"-01",input.categoryId(),input.amountMinor(),input.revision(),owner,id);
        if (!Boolean.TRUE.equals(same)) throw new ResponseStatusException(HttpStatus.CONFLICT);
    }
    public Input reserved(UUID id, Principal principal) {
        var rows=jdbc.query("SELECT budget_month,category_id,amount_minor,revision FROM budget_operation_reservations WHERE owner_id=? AND operation_id=?", (rs,n)->new Input(rs.getDate(1).toLocalDate().toString().substring(0,7),rs.getObject(2,UUID.class),rs.getObject(3,Long.class),rs.getObject(4,Long.class)),principal.getName(),id);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return rows.get(0);
    }
    @Transactional
    public void apply(UUID id, Input input, Principal principal) {
        String owner = principal.getName();
        LedgerOperationController.lock(jdbc, owner, id);
        LedgerOperationController.rejectOtherReservations(jdbc, owner, id, "budget");
        var previous = jdbc.query("SELECT status, action, payload = jsonb_build_object('month', ?::text, 'categoryId', ?::text, 'amountMinor', ?::bigint, 'revision', ?::bigint) FROM ledger_operations WHERE owner_id=? AND id=?", (rs,n) -> "APPLIED".equals(rs.getString(1)) && "BUDGET_SET".equals(rs.getString(2)) && rs.getBoolean(3), input.month(), input.categoryId().toString(), input.amountMinor(), input.revision(), owner,id);
        if (!previous.isEmpty()) { if (!previous.get(0)) throw new ResponseStatusException(HttpStatus.CONFLICT); return; }
        if (Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM manual_transactions WHERE owner_id=? AND request_id=?)", Boolean.class, owner,id))) throw new ResponseStatusException(HttpStatus.CONFLICT);
        Boolean reserved=jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM budget_operation_reservations WHERE owner_id=? AND operation_id=? AND budget_month=?::date AND category_id=? AND amount_minor IS NOT DISTINCT FROM ?::bigint AND revision IS NOT DISTINCT FROM ?::bigint)", Boolean.class, owner,id,input.month()+"-01",input.categoryId(),input.amountMinor(),input.revision());
        if (!Boolean.TRUE.equals(reserved)) throw new ResponseStatusException(HttpStatus.CONFLICT);
        budgets.save(input.month(), input.categoryId(), new BudgetController.BudgetInput(input.amountMinor(), input.revision()), principal);
        jdbc.update("INSERT INTO ledger_operations(owner_id,id,status,action,transaction_id,payload) VALUES (?,?,'APPLIED','BUDGET_SET',NULL,jsonb_build_object('month', ?::text, 'categoryId', ?::text, 'amountMinor', ?::bigint, 'revision', ?::bigint))", owner,id,input.month(),input.categoryId().toString(),input.amountMinor(),input.revision());
        jdbc.update("DELETE FROM budget_operation_reservations WHERE owner_id=? AND operation_id=?", owner,id);
    }
}
