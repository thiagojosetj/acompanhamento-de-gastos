package br.com.acompanhamento.ledger;

import java.security.Principal;
import java.sql.Date;
import java.time.DateTimeException;
import java.time.YearMonth;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/budgets")
public class BudgetController {
    private final JdbcTemplate jdbc;

    public BudgetController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @PutMapping("/{month}/{categoryId}")
    public ResponseEntity<Void> save(@PathVariable String month, @PathVariable UUID categoryId,
            @RequestBody BudgetInput input, Principal principal) {
        YearMonth period = parseMonth(month);
        if (input == null || (input.amountMinor() != null && (input.amountMinor() < 0 || input.amountMinor() > 99999999999L))
                || (input.revision() != null && (input.revision() < 0 || input.revision() == Long.MAX_VALUE))
                || (input.revision() == null && input.amountMinor() == null)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        String owner = principal.getName();
        Date date = Date.valueOf(period.atDay(1));
        try {
            int updated;
            if (input.revision() == null) {
                updated = jdbc.update("INSERT INTO monthly_category_budgets (owner_id, category_id, budget_month, amount_minor) "
                        + "SELECT ?, id, ?, ? FROM manual_categories WHERE owner_id = ? AND id = ? ON CONFLICT DO NOTHING",
                        owner, date, input.amountMinor(), owner, categoryId);
            } else {
                updated = jdbc.update("UPDATE monthly_category_budgets SET amount_minor = ?, revision = revision + 1 "
                        + "WHERE owner_id = ? AND category_id = ? AND budget_month = ? AND revision = ?",
                        input.amountMinor(), owner, categoryId, date, input.revision());
            }
            if (updated == 0) {
                Long exists = jdbc.queryForObject("SELECT count(*) FROM manual_categories WHERE owner_id = ? AND id = ?", Long.class, owner, categoryId);
                throw new ResponseStatusException(exists == 0 ? HttpStatus.NOT_FOUND : HttpStatus.CONFLICT);
            }
        } catch (DataIntegrityViolationException error) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        return ResponseEntity.noContent().build();
    }

    private YearMonth parseMonth(String month) {
        try {
            YearMonth period = YearMonth.parse(month);
            if (period.getYear() < 1 || period.getYear() > 9998 || !period.toString().equals(month)) throw new IllegalArgumentException();
            return period;
        } catch (DateTimeException | IllegalArgumentException error) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
    }

    public record BudgetInput(
            @com.fasterxml.jackson.annotation.JsonProperty(value = "amountMinor", required = true)
            @com.fasterxml.jackson.databind.annotation.JsonDeserialize(using = AccountController.StrictLongDeserializer.class) Long amountMinor,
            @com.fasterxml.jackson.annotation.JsonProperty(value = "revision", required = true)
            @com.fasterxml.jackson.databind.annotation.JsonDeserialize(using = AccountController.StrictLongDeserializer.class) Long revision) { }
}
