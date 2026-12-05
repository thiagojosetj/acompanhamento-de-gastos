package br.com.acompanhamento.ledger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class InstallmentScheduleTest {
    @Test
    void dividesRemainderExactlyAndKeepsOriginalDayAcrossShortMonths() {
        var parts = InstallmentSchedule.calculate(100L, 3, LocalDate.of(2024, 1, 31));
        assertEquals(java.util.List.of(34L, 33L, 33L), parts.stream().map(InstallmentSchedule.Part::amountMinor).toList());
        assertEquals(java.util.List.of(LocalDate.of(2024, 1, 31), LocalDate.of(2024, 2, 29), LocalDate.of(2024, 3, 31)), parts.stream().map(InstallmentSchedule.Part::referenceDate).toList());
        assertEquals(100L, parts.stream().mapToLong(InstallmentSchedule.Part::amountMinor).sum());
    }

    @Test
    void permitsZeroPartsButRejectsInvalidAndOutOfRangeSchedules() {
        assertEquals(java.util.List.of(1L, 1L, 0L), InstallmentSchedule.calculate(2, 3, LocalDate.of(2026, 12, 30)).stream().map(InstallmentSchedule.Part::amountMinor).toList());
        assertThrows(IllegalArgumentException.class, () -> InstallmentSchedule.calculate(0, 3, LocalDate.of(2026, 1, 1)));
        assertThrows(IllegalArgumentException.class, () -> InstallmentSchedule.calculate(100, 3, LocalDate.of(9998, 12, 31)));
    }
}
