package br.com.acompanhamento.ledger;

import java.security.Principal;
import java.sql.Date;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/recurrences")
public class RecurrenceController {
    private final JdbcTemplate jdbc;

    public RecurrenceController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping
    public View list(@RequestParam String month, Principal principal) {
        YearMonth period = parseMonth(month);
        List<Rule> rules = jdbc.query("SELECT id, request_id, name, kind, amount_minor, day_of_month, start_month, end_month, active, revision "
                        + "FROM monthly_recurrences WHERE owner_id = ? ORDER BY name, id",
                (rs, row) -> {
                    YearMonth start = YearMonth.from(rs.getDate("start_month").toLocalDate());
                    Date endDate = rs.getDate("end_month");
                    YearMonth end = endDate == null ? null : YearMonth.from(endDate.toLocalDate());
                    boolean active = rs.getBoolean("active");
                    int day = rs.getInt("day_of_month");
                    LocalDate occurrence = active && !period.isBefore(start) && (end == null || !period.isAfter(end))
                            ? period.atDay(Math.min(day, period.lengthOfMonth())) : null;
                    return new Rule(rs.getObject("id", UUID.class), rs.getString("name"), rs.getString("kind"),
                            rs.getLong("amount_minor"), day, start.toString(), end == null ? null : end.toString(),
                            active, rs.getLong("revision"), occurrence, rs.getObject("request_id", UUID.class));
                }, principal.getName());
        return new View(month, "BRL", rules);
    }

    @PostMapping
    @Transactional
    public ResponseEntity<Created> create(@RequestBody RuleInput input, @RequestHeader("Idempotency-Key") UUID requestId,
            Principal principal) {
        Parsed rule = validate(input, false);
        UUID id = UUID.randomUUID();
        String owner = principal.getName();
        jdbc.update("INSERT INTO monthly_recurrences (id, owner_id, request_id, original_payload, name, kind, amount_minor, day_of_month, start_month, end_month) "
                + "VALUES (?, ?, ?, jsonb_build_object('name', ?::text, 'kind', ?::text, 'amount', ?::bigint, 'day', ?::bigint, 'start', ?::text, 'end', ?::text), ?, ?, ?, ?, ?, ?) "
                + "ON CONFLICT (owner_id, request_id) DO NOTHING",
                id, owner, requestId, rule.name(), rule.kind(), rule.amount(), rule.day(), rule.start().toString(),
                rule.end() == null ? null : rule.end().toString(), rule.name(), rule.kind(), rule.amount(), rule.day(),
                Date.valueOf(rule.start().atDay(1)), rule.end() == null ? null : Date.valueOf(rule.end().atDay(1)));
        UUID result = jdbc.queryForObject("SELECT id, original_payload = jsonb_build_object('name', ?::text, 'kind', ?::text, 'amount', ?::bigint, 'day', ?::bigint, 'start', ?::text, 'end', ?::text) AS same "
                        + "FROM monthly_recurrences WHERE owner_id = ? AND request_id = ?",
                (rs, row) -> {
                    if (!rs.getBoolean("same")) throw new ResponseStatusException(HttpStatus.CONFLICT);
                    return rs.getObject("id", UUID.class);
                }, rule.name(), rule.kind(), rule.amount(), rule.day(), rule.start().toString(),
                rule.end() == null ? null : rule.end().toString(), owner, requestId);
        return ResponseEntity.status(HttpStatus.CREATED).body(new Created(result));
    }

    @PutMapping("/{id}")
    public ResponseEntity<Void> update(@PathVariable UUID id, @RequestBody RuleInput input, Principal principal) {
        Parsed rule = validate(input, true);
        int updated = jdbc.update("UPDATE monthly_recurrences SET name = ?, kind = ?, amount_minor = ?, day_of_month = ?, "
                        + "start_month = ?, end_month = ?, active = ?, revision = revision + 1 WHERE owner_id = ? AND id = ? AND revision = ?",
                rule.name(), rule.kind(), rule.amount(), rule.day(), Date.valueOf(rule.start().atDay(1)),
                rule.end() == null ? null : Date.valueOf(rule.end().atDay(1)), input.active(), principal.getName(), id, input.revision());
        if (updated == 0) {
            Long count = jdbc.queryForObject("SELECT count(*) FROM monthly_recurrences WHERE owner_id = ? AND id = ?", Long.class, principal.getName(), id);
            throw new ResponseStatusException(count == 0 ? HttpStatus.NOT_FOUND : HttpStatus.CONFLICT);
        }
        return ResponseEntity.noContent().build();
    }

    private Parsed validate(RuleInput input, boolean editing) {
        if (input == null || input.name() == null || input.name().isBlank() || input.name().strip().length() > 120
                || !("EXPENSE".equals(input.kind()) || "INCOME".equals(input.kind())) || input.amountMinor() == null
                || input.amountMinor() < 1 || input.amountMinor() > 99999999999L || input.day() == null || input.day() < 1 || input.day() > 31
                || (editing && (input.active() == null || input.revision() == null || input.revision() < 0 || input.revision() == Long.MAX_VALUE))
                || (!editing && (Boolean.FALSE.equals(input.active()) || input.revision() != null))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        YearMonth start = parseMonth(input.startMonth());
        YearMonth end = input.endMonth() == null ? null : parseMonth(input.endMonth());
        if (end != null && end.isBefore(start)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        return new Parsed(input.name().strip(), input.kind(), input.amountMinor(), input.day(), start, end);
    }

    private YearMonth parseMonth(String value) {
        try {
            YearMonth period = YearMonth.parse(value);
            if (period.getYear() < 1 || period.getYear() > 9998 || !period.toString().equals(value)) throw new IllegalArgumentException();
            return period;
        } catch (DateTimeException | IllegalArgumentException | NullPointerException error) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
    }

    private record Parsed(String name, String kind, long amount, long day, YearMonth start, YearMonth end) { }
    public record Rule(UUID id, String name, String kind, long amountMinor, int day, String startMonth, String endMonth,
            boolean active, long revision, LocalDate forecastDate, UUID requestId) { }
    public record View(String month, String currency, List<Rule> rules) { }
    public record Created(UUID id) { }
    public record RuleInput(String name, String kind,
            @com.fasterxml.jackson.databind.annotation.JsonDeserialize(using = AccountController.StrictLongDeserializer.class) Long amountMinor,
            @com.fasterxml.jackson.databind.annotation.JsonDeserialize(using = AccountController.StrictLongDeserializer.class) Long day,
            String startMonth, @com.fasterxml.jackson.annotation.JsonProperty(value = "endMonth", required = true) String endMonth, Boolean active,
            @com.fasterxml.jackson.databind.annotation.JsonDeserialize(using = AccountController.StrictLongDeserializer.class) Long revision) { }
}
