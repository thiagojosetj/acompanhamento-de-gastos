package br.com.acompanhamento.ledger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class MonthlyEvolutionServiceTest {
    @Test void rejectsLongOverflowInsteadOfWrapping() {
        LedgerRepository repository = mock(LedgerRepository.class);
        YearMonth month = YearMonth.of(2026, 1);
        var expenses = new LedgerRepository.EvolutionAmount(month, "EXPENSE", BigDecimal.valueOf(Long.MAX_VALUE));
        var card = new LedgerRepository.EvolutionAmount(month, "CARD_PURCHASE", BigDecimal.ONE);
        var refund = new LedgerRepository.EvolutionAmount(month, "REFUND", BigDecimal.ONE);
        when(repository.findEvolutionAmounts("owner", month.atDay(1), month.plusMonths(1).atDay(1)))
                .thenReturn(List.of(refund, expenses, card));
        var error = assertThrows(ResponseStatusException.class, () -> new MonthlyEvolutionService(repository).report("owner", month, month));
        assertEquals(422, error.getStatusCode().value());
    }

    @Test void checksIncomeAndNetLimitsWithoutTruncatingTheRefundSum() {
        var repository = mock(LedgerRepository.class);
        var month = YearMonth.of(2026, 1);
        var service = new MonthlyEvolutionService(repository);
        var over = BigDecimal.valueOf(Long.MAX_VALUE).add(BigDecimal.ONE);
        when(repository.findEvolutionAmounts("owner", month.atDay(1), month.plusMonths(1).atDay(1)))
                .thenReturn(List.of(new LedgerRepository.EvolutionAmount(month, "INCOME", over)))
                .thenReturn(List.of(new LedgerRepository.EvolutionAmount(month, "REFUND", over)))
                .thenReturn(List.of(new LedgerRepository.EvolutionAmount(month, "REFUND", over.add(BigDecimal.ONE))));
        assertEquals(422, assertThrows(ResponseStatusException.class, () -> service.report("owner", month, month)).getStatusCode().value());
        assertEquals(Long.toString(Long.MIN_VALUE), service.report("owner", month, month).months().get(0).expensesMinor());
        assertEquals(422, assertThrows(ResponseStatusException.class, () -> service.report("owner", month, month)).getStatusCode().value());
    }

    @Test void permitsNegativeNetAndIgnoresUncountedKindsWithoutLosingPresence() {
        LedgerRepository repository = mock(LedgerRepository.class);
        YearMonth month = YearMonth.of(2026, 1);
        when(repository.findEvolutionAmounts("owner", month.atDay(1), month.plusMonths(3).atDay(1)))
                .thenReturn(List.of(new LedgerRepository.EvolutionAmount(month, "REFUND", BigDecimal.TEN),
                        new LedgerRepository.EvolutionAmount(month.plusMonths(1), "OWN_TRANSFER", new BigDecimal("999999999999999999999"))));
        var months = new MonthlyEvolutionService(repository).report("owner", month, month.plusMonths(2)).months();
        assertEquals("-10", months.get(0).expensesMinor());
        assertEquals(true, months.get(1).hasRecords());
        assertEquals("0", months.get(1).expensesMinor());
        assertEquals(false, months.get(2).hasRecords());
    }
}
