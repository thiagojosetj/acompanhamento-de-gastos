package br.com.acompanhamento.ledger;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

final class InstallmentSchedule {
    private InstallmentSchedule() { }

    static List<Part> calculate(long total, int count, LocalDate firstDate) {
        if (total < 1 || total > 99999999999L || count < 1 || count > 120 || firstDate == null
                || firstDate.getYear() < 1 || firstDate.getYear() > 9998
                || YearMonth.from(firstDate).plusMonths(count - 1L).getYear() > 9998) {
            throw new IllegalArgumentException("Invalid installment schedule");
        }
        var result = new ArrayList<Part>();
        YearMonth firstMonth = YearMonth.from(firstDate);
        for (int index = 0; index < count; index++) {
            YearMonth month = firstMonth.plusMonths(index);
            result.add(new Part(index + 1, total / count + (index < total % count ? 1 : 0),
                    month.atDay(Math.min(firstDate.getDayOfMonth(), month.lengthOfMonth()))));
        }
        return List.copyOf(result);
    }

    record Part(int number, long amountMinor, LocalDate referenceDate) { }
}
