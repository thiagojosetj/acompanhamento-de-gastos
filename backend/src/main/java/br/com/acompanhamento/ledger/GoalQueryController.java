package br.com.acompanhamento.ledger;

import java.security.Principal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/goals")
public class GoalQueryController {
    private final JdbcTemplate jdbc;
    public GoalQueryController(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    public record Goal(UUID id, String name, String targetMinor, LocalDate deadline, String progressMinor, LocalDate progressDate, boolean archived, String revision, String currency) { }
    @GetMapping
    public List<Goal> list(Principal principal) {
        return jdbc.query("SELECT id,name,target_minor,deadline,progress_minor,progress_date,archived,revision FROM manual_goals WHERE owner_id = ? ORDER BY archived,name,id", (rs,n) -> new Goal(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getObject(4, LocalDate.class), rs.getString(5), rs.getObject(6, LocalDate.class), rs.getBoolean(7), rs.getString(8), "BRL"), principal.getName());
    }
    public record HistoryItem(String revision, String name, String targetMinor, LocalDate deadline, String progressMinor, LocalDate progressDate, boolean archived, String recordedAt, String currency) { }
    public record HistoryPage(List<HistoryItem> items, String nextBefore) { }
    @GetMapping("/{id}/history")
    public HistoryPage history(@PathVariable UUID id, @RequestParam(required=false) String before, Principal principal) {
        Long cursor = null;
        if (before != null) {
            if (!before.matches("0|[1-9][0-9]{0,18}")) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
            try { cursor = Long.parseLong(before); } catch (NumberFormatException e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST); }
        }
        String owner = principal.getName();
        if (!Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM manual_goals WHERE owner_id=? AND id=?)", Boolean.class, owner, id))) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        var rows = jdbc.query("SELECT revision,name,target_minor,deadline,progress_minor,progress_date,archived,recorded_at FROM manual_goal_history WHERE owner_id=? AND goal_id=? AND (?::bigint IS NULL OR revision < ?::bigint) ORDER BY revision DESC LIMIT 21", (rs,n) -> new HistoryItem(rs.getString(1), rs.getString(2), rs.getString(3), rs.getObject(4,LocalDate.class), rs.getString(5), rs.getObject(6,LocalDate.class), rs.getBoolean(7), rs.getObject(8,OffsetDateTime.class).toInstant().toString(), "BRL"), owner, id, cursor, cursor);
        boolean more = rows.size() > 20;
        List<HistoryItem> items = List.copyOf(rows.subList(0, Math.min(20, rows.size())));
        return new HistoryPage(items, more ? items.get(items.size()-1).revision() : null);
    }
}
