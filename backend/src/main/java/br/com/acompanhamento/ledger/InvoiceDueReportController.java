package br.com.acompanhamento.ledger;

import java.security.Principal;
import java.sql.Date;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/manual-invoice-due")
public class InvoiceDueReportController {
    private final JdbcTemplate jdbc;
    public InvoiceDueReportController(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @GetMapping
    public View list(@RequestParam String month, Principal principal) {
        YearMonth period;
        try {
            period = YearMonth.parse(month);
            if (period.getYear() < 1 || period.getYear() > 9998 || !period.toString().equals(month)) throw new IllegalArgumentException();
        } catch (DateTimeException | IllegalArgumentException | NullPointerException error) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST); }
        List<Invoice> invoices = jdbc.query("SELECT i.id, c.name, i.period_start, i.period_end, i.due_date, i.total_minor "
                        + "FROM manual_invoices i JOIN manual_cards c ON c.owner_id = i.owner_id AND c.id = i.card_id "
                        + "WHERE i.owner_id = ? AND i.due_date >= ? AND i.due_date < ? ORDER BY i.due_date, c.name, i.id",
                (rs, row) -> new Invoice(rs.getObject(1, UUID.class), rs.getString(2), rs.getDate(3).toLocalDate(), rs.getDate(4).toLocalDate(), rs.getDate(5).toLocalDate(), rs.getObject(6, Long.class)),
                principal.getName(), Date.valueOf(period.atDay(1)), Date.valueOf(period.plusMonths(1).atDay(1)));
        return new View(month, "BRL", invoices);
    }

    record Invoice(UUID id, String cardName, LocalDate periodStart, LocalDate periodEnd, LocalDate dueDate, Long totalMinor) { }
    record View(String month, String currency, List<Invoice> invoices) { }
}
