package br.com.acompanhamento.ledger;

import br.com.acompanhamento.domain.MonthlyTotals;
import br.com.acompanhamento.domain.Transaction;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class MonthlyEvolutionService {
    private static final Currency BRL = Currency.getInstance("BRL");
    private final LedgerRepository repository;
    public MonthlyEvolutionService(LedgerRepository repository) { this.repository = repository; }
    public record Month(String month, boolean hasRecords, String expensesMinor, String incomeMinor) { @Override public String toString() { return "Month[redacted]"; } }
    public record Report(String start, String end, String currency, List<Month> months) { @Override public String toString() { return "Report[redacted]"; } }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Report report(String owner, YearMonth start, YearMonth end) {
        List<Month> months = new ArrayList<>();
        try {
            for (YearMonth period = start; !period.isAfter(end); period = period.plusMonths(1)) {
                var entries = repository.findMonth(owner, period);
                var refunds = repository.findRefunds(owner, period).stream().filter(refund -> !refund.voided()).toList();
                boolean hasRecords = !entries.isEmpty() || !refunds.isEmpty();
                if (!hasRecords) { months.add(new Month(period.toString(), false, null, null)); continue; }
                var transactions = entries.stream().map(entry -> new Transaction(entry.date(), entry.amountMinor(), BRL, entry.kind(), Transaction.Status.CONFIRMED)).toList();
                MonthlyTotals totals = MonthlyTotals.calculateWithRefunds(period, BRL, transactions, refunds.stream().map(LedgerRepository.Refund::amountMinor).toList());
                months.add(new Month(period.toString(), true, Long.toString(totals.expensesMinor()), Long.toString(totals.incomeMinor())));
            }
        } catch (ArithmeticException error) { throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY); }
        return new Report(start.toString(), end.toString(), "BRL", List.copyOf(months));
    }
}
