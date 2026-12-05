package br.com.acompanhamento.ledger;

import java.security.Principal;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class GoalOperationService {
    private final JdbcTemplate jdbc;
    public GoalOperationService(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    public record Input(String action, UUID goalId, Long revision, String name, long targetMinor, LocalDate deadline, Long progressMinor, LocalDate progressDate, boolean archived) {
        @Override public String toString() { return "Input[redacted]"; }
    }
    @Transactional
    public void apply(UUID operation, Input input, Principal principal) {
        String owner = principal.getName();
        LedgerOperationController.lock(jdbc, owner, operation);
        LedgerOperationController.rejectOtherReservations(jdbc, owner, operation, "none");
        String payload = "jsonb_build_object('goalId', ?::text, 'revision', ?::bigint, 'name', ?::text, 'targetMinor', ?::bigint, 'deadline', ?::text, 'progressMinor', ?::bigint, 'progressDate', ?::text, 'archived', ?::boolean)";
        Object[] args = {text(input.goalId()), input.revision(), input.name(), input.targetMinor(), text(input.deadline()), input.progressMinor(), text(input.progressDate()), input.archived(), owner, operation};
        var previous = jdbc.query("SELECT status, action, payload = " + payload + " FROM ledger_operations WHERE owner_id = ? AND id = ?", (rs, n) -> "APPLIED".equals(rs.getString(1)) && input.action().equals(rs.getString(2)) && rs.getBoolean(3), args);
        if (!previous.isEmpty()) { if (!previous.get(0)) throw new ResponseStatusException(HttpStatus.CONFLICT); return; }
        if (Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM manual_transactions WHERE owner_id = ? AND request_id = ?)", Boolean.class, owner, operation))) throw new ResponseStatusException(HttpStatus.CONFLICT);
        UUID goal = input.goalId() == null ? operation : input.goalId();
        if ("GOAL_CREATE".equals(input.action())) {
            jdbc.update("INSERT INTO manual_goals (owner_id,id,name,target_minor,deadline,progress_minor,progress_date,archived) VALUES (?,?,?,?,?,?,?,?)", owner, goal, input.name(), input.targetMinor(), input.deadline(), input.progressMinor(), input.progressDate(), input.archived());
        } else {
            int updated = jdbc.update("UPDATE manual_goals SET name=?, target_minor=?, deadline=?, progress_minor=?, progress_date=?, archived=?, revision=revision+1 WHERE owner_id=? AND id=? AND revision=?", input.name(), input.targetMinor(), input.deadline(), input.progressMinor(), input.progressDate(), input.archived(), owner, goal, input.revision());
            if (updated != 1) throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        jdbc.update("INSERT INTO manual_goal_history (owner_id,goal_id,revision,name,target_minor,deadline,progress_minor,progress_date,archived) SELECT owner_id,id,revision,name,target_minor,deadline,progress_minor,progress_date,archived FROM manual_goals WHERE owner_id=? AND id=?", owner, goal);
        jdbc.update("INSERT INTO ledger_operations (owner_id,id,status,action,transaction_id,payload) VALUES (?,?,'APPLIED',?,NULL," + payload + ")", owner, operation, input.action(), text(input.goalId()), input.revision(), input.name(), input.targetMinor(), text(input.deadline()), input.progressMinor(), text(input.progressDate()), input.archived());
    }
    private static String text(Object v) { return v == null ? null : v.toString(); }
}
