package br.com.acompanhamento.ledger;

import java.security.Principal;
import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/installment-plans")
public class InstallmentController {
    private final JdbcTemplate jdbc;

    public InstallmentController(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @GetMapping
    public View list(Principal principal) {
        jdbc.update("INSERT INTO installment_owner_tokens (owner_id, token) VALUES (?, ?) ON CONFLICT (owner_id) DO NOTHING", principal.getName(), UUID.randomUUID());
        UUID ownerToken = jdbc.queryForObject("SELECT token FROM installment_owner_tokens WHERE owner_id = ?", UUID.class, principal.getName());
        var plans = jdbc.query("SELECT id, request_id, name, total_minor, part_count, first_date, active, revision FROM installment_plans WHERE owner_id = ? ORDER BY name, id",
                (rs, row) -> {
                    long total = rs.getLong("total_minor");
                    int count = rs.getInt("part_count");
                    LocalDate first = rs.getDate("first_date").toLocalDate();
                    return new Plan(rs.getObject("id", UUID.class), rs.getObject("request_id", UUID.class), rs.getString("name"),
                            total, count, first, rs.getBoolean("active"), rs.getLong("revision"), InstallmentSchedule.calculate(total, count, first));
                }, principal.getName());
        return new View("BRL", ownerToken, plans);
    }

    @PostMapping
    @Transactional
    public ResponseEntity<Created> create(@RequestBody Input input, @RequestHeader("Idempotency-Key") UUID requestId, Principal principal) {
        Parsed plan = validate(input);
        String owner = principal.getName();
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO installment_plans (id, owner_id, request_id, original_payload, name, total_minor, part_count, first_date) "
                + "VALUES (?, ?, ?, jsonb_build_object('name', ?::text, 'total', ?::bigint, 'count', ?::bigint, 'first', ?::text), ?, ?, ?, ?) ON CONFLICT (owner_id, request_id) DO NOTHING",
                id, owner, requestId, plan.name(), plan.total(), plan.count(), plan.first().toString(), plan.name(), plan.total(), plan.count(), Date.valueOf(plan.first()));
        UUID existing = jdbc.queryForObject("SELECT id, original_payload = jsonb_build_object('name', ?::text, 'total', ?::bigint, 'count', ?::bigint, 'first', ?::text) AS same FROM installment_plans WHERE owner_id = ? AND request_id = ?",
                (rs, row) -> {
                    if (!rs.getBoolean("same")) throw new ResponseStatusException(HttpStatus.CONFLICT);
                    return rs.getObject("id", UUID.class);
                }, plan.name(), plan.total(), plan.count(), plan.first().toString(), owner, requestId);
        return ResponseEntity.status(HttpStatus.CREATED).body(new Created(existing));
    }

    private Parsed validate(Input input) {
        if (input == null || input.name() == null || input.name().isBlank() || input.name().strip().length() > 120
                || input.totalMinor() == null || input.count() == null || input.count() < 1 || input.count() > 120 || input.firstDate() == null
                || input.active() != null || input.revision() != null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        try {
            InstallmentSchedule.calculate(input.totalMinor(), input.count().intValue(), input.firstDate());
        } catch (IllegalArgumentException ex) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST); }
        return new Parsed(input.name().strip(), input.totalMinor(), input.count().intValue(), input.firstDate());
    }

    record Parsed(String name, long total, int count, LocalDate first) { }
    public record Input(String name,
            @com.fasterxml.jackson.databind.annotation.JsonDeserialize(using = AccountController.StrictLongDeserializer.class) Long totalMinor,
            @com.fasterxml.jackson.databind.annotation.JsonDeserialize(using = AccountController.StrictLongDeserializer.class) Long count,
            LocalDate firstDate, Boolean active,
            @com.fasterxml.jackson.databind.annotation.JsonDeserialize(using = AccountController.StrictLongDeserializer.class) Long revision) { }
    record Plan(UUID id, UUID requestId, String name, long totalMinor, int count, LocalDate firstDate, boolean active, long revision, List<InstallmentSchedule.Part> parts) { }
    record View(String currency, UUID ownerToken, List<Plan> plans) { }
    record Created(UUID id) { }
}
