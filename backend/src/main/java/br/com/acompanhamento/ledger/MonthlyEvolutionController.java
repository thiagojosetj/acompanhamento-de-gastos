package br.com.acompanhamento.ledger;

import java.security.Principal;
import java.time.DateTimeException;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class MonthlyEvolutionController {
    private final MonthlyEvolutionService service;
    public MonthlyEvolutionController(MonthlyEvolutionService service) { this.service = service; }
    @GetMapping("/api/evolution")
    public MonthlyEvolutionService.Report report(@RequestParam String start, @RequestParam String end, Principal principal) {
        YearMonth first = parse(start), last = parse(end);
        long months = ChronoUnit.MONTHS.between(first, last);
        if (months < 0 || months > 11) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        return service.report(principal.getName(), first, last);
    }
    private static YearMonth parse(String value) {
        try {
            YearMonth month = YearMonth.parse(value);
            if (month.getYear() < 1 || month.getYear() > 9998 || !month.toString().equals(value)) throw new IllegalArgumentException();
            return month;
        } catch (DateTimeException | IllegalArgumentException error) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST); }
    }
}
