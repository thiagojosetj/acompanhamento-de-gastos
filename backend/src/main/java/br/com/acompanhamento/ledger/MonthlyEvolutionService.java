package br.com.acompanhamento.ledger;

import br.com.acompanhamento.domain.Transaction;
import java.math.BigInteger;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class MonthlyEvolutionService {
    private final LedgerRepository repository;
    public MonthlyEvolutionService(LedgerRepository repository) { this.repository = repository; }
    public record Month(String month, boolean hasRecords, String expensesMinor, String incomeMinor) { @Override public String toString() { return "Month[redacted]"; } }
    public record Report(String start, String end, String currency, List<Month> months) { @Override public String toString() { return "Report[redacted]"; } }

    private static final class Amounts {
        long expenses;
        long income;
        BigInteger refunds = BigInteger.ZERO;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Report report(String owner, YearMonth start, YearMonth end) {
        List<Month> months = new ArrayList<>();
        try {
            Map<YearMonth, Amounts> totals = new HashMap<>();
            for (var group : repository.findEvolutionAmounts(owner, start.atDay(1), end.plusMonths(1).atDay(1))) {
                var amounts = totals.computeIfAbsent(group.month(), ignored -> new Amounts());
                if ("REFUND".equals(group.kind())) {
                    amounts.refunds = amounts.refunds.add(group.amount().toBigIntegerExact());
                } else {
                    var kind = Transaction.Kind.valueOf(group.kind());
                    if (kind.isExpense()) amounts.expenses = Math.addExact(amounts.expenses, group.amount().longValueExact());
                    else if (kind == Transaction.Kind.INCOME) amounts.income = Math.addExact(amounts.income, group.amount().longValueExact());
                }
            }
            for (YearMonth period = start; !period.isAfter(end); period = period.plusMonths(1)) {
                var amounts = totals.get(period);
                if (amounts == null) { months.add(new Month(period.toString(), false, null, null)); continue; }
                // Gross expenses must fit in a long before applying refunds, as in MonthlyTotals.
                long net = BigInteger.valueOf(amounts.expenses).subtract(amounts.refunds).longValueExact();
                months.add(new Month(period.toString(), true, Long.toString(net), Long.toString(amounts.income)));
            }
        } catch (ArithmeticException error) { throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY); }
        return new Report(start.toString(), end.toString(), "BRL", List.copyOf(months));
    }
}
