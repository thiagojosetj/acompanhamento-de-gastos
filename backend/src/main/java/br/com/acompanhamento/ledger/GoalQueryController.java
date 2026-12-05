package br.com.acompanhamento.ledger;

import java.security.Principal;
import java.time.LocalDate;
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
}
