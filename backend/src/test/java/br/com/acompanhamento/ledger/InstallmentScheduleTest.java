package br.com.acompanhamento.ledger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class InstallmentScheduleTest {
    @Test
    void acceptsTheLastDayButRejectsUnsupportedYearsBeforeProjectingTheLastMonth() {
        var lastDay = LocalDate.of(9998, 12, 31);
        assertEquals(new InstallmentSchedule.Part(1, 1L, lastDay), InstallmentSchedule.calculate(1, 1, lastDay).getFirst());
        assertThrows(IllegalArgumentException.class, () -> InstallmentSchedule.calculate(2, 2, LocalDate.MAX));
        assertThrows(IllegalArgumentException.class, () -> InstallmentSchedule.calculate(1, 1, LocalDate.of(0, 1, 1)));
        assertThrows(IllegalArgumentException.class, () -> InstallmentSchedule.calculate(1, 1, LocalDate.of(9999, 1, 1)));
        assertThrows(IllegalArgumentException.class, () -> InstallmentSchedule.calculate(120, 120, LocalDate.of(9989, 2, 1)));
    }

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
        assertThrows(IllegalArgumentException.class, () -> InstallmentSchedule.calculate(100_000_000_000L, 1, LocalDate.of(2026, 1, 1)));
        assertThrows(IllegalArgumentException.class, () -> InstallmentSchedule.calculate(1, 0, LocalDate.of(2026, 1, 1)));
        assertThrows(IllegalArgumentException.class, () -> InstallmentSchedule.calculate(121, 121, LocalDate.of(2026, 1, 1)));
        assertThrows(IllegalArgumentException.class, () -> InstallmentSchedule.calculate(100, 3, LocalDate.of(9998, 12, 31)));
    }
}
