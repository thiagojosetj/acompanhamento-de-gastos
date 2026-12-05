package br.com.acompanhamento.ledger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

import br.com.acompanhamento.domain.Transaction;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class MonthlyEvolutionServiceTest {
    @Test void rejectsLongOverflowInsteadOfWrapping() {
        LedgerRepository repository = mock(LedgerRepository.class);
        YearMonth month = YearMonth.of(2026, 1);
        var first = new LedgerRepository.Entry(UUID.randomUUID(), LocalDate.of(2026, 1, 1), "synthetic", Long.MAX_VALUE, Transaction.Kind.EXPENSE, Transaction.Status.CONFIRMED, 0, null, null, null, null, null);
        var second = new LedgerRepository.Entry(UUID.randomUUID(), LocalDate.of(2026, 1, 2), "synthetic", 1, Transaction.Kind.EXPENSE, Transaction.Status.CONFIRMED, 0, null, null, null, null, null);
        when(repository.findMonth("owner", month)).thenReturn(List.of(first, second));
        when(repository.findRefunds("owner", month)).thenReturn(List.of());
        var error = assertThrows(ResponseStatusException.class, () -> new MonthlyEvolutionService(repository).report("owner", month, month));
        assertEquals(422, error.getStatusCode().value());
    }
}
