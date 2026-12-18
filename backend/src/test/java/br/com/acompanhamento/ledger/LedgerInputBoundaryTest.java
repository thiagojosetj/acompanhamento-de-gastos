package br.com.acompanhamento.ledger;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.security.Principal;
import java.time.LocalDate;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

class LedgerInputBoundaryTest {
    private static final UUID ID = UUID.fromString("10000000-0000-4000-8000-000000000001");
    private static final Principal OWNER = () -> "synthetic-owner";
    private final RecordingJdbc jdbc = new RecordingJdbc();
    private final CategoryController categories = new CategoryController(jdbc);
    private final AccountController accounts = new AccountController(jdbc);

    @Test
    void categoryAcceptsEightyCharactersAfterStrippingWhitespace() {
        String name = "C".repeat(80);
        var input = new CategoryController.CategoryName("  " + name + "\t", null);
        assertEquals(HttpStatus.NO_CONTENT, categories.rename(ID, input, OWNER).getStatusCode());
        assertArrayEquals(new Object[] {name, ID, OWNER.getName()}, jdbc.written);
    }

    @Test
    void missingCategoryDoesNotReportSuccess() {
        jdbc.affectedRows = 0;
        var input = new CategoryController.CategoryName(" Compras ", null);
        var failure = assertThrows(ResponseStatusException.class, () -> categories.rename(ID, input, OWNER));
        assertEquals(HttpStatus.NOT_FOUND, failure.getStatusCode());
        assertArrayEquals(new Object[] {"Compras", ID, OWNER.getName()}, jdbc.written);
    }

    @Test
    void accountAcceptsEightyCharactersAfterStrippingWhitespace() {
        String name = "A".repeat(80);
        var input = new AccountController.AccountInput(" " + name + "  ", "WALLET");
        assertEquals(HttpStatus.NO_CONTENT, accounts.edit(ID, input, OWNER).getStatusCode());
        assertArrayEquals(new Object[] {name, "WALLET", ID, OWNER.getName()}, jdbc.written);
    }

    static Stream<String> invalidNames() {
        return Stream.of(null, "", " \t\u2003", "X".repeat(81));
    }

    @ParameterizedTest
    @MethodSource("invalidNames")
    void invalidCategoryNameIsRejectedBeforeWriting(String name) {
        var input = new CategoryController.CategoryName(name, null);
        var failure = assertThrows(ResponseStatusException.class, () -> categories.rename(ID, input, OWNER));
        assertEquals(HttpStatus.BAD_REQUEST, failure.getStatusCode());
        assertNull(jdbc.written);
    }

    @ParameterizedTest
    @MethodSource("invalidNames")
    void invalidAccountNameIsRejectedBeforeWriting(String name) {
        var input = new AccountController.AccountInput(name, "ACCOUNT");
        var failure = assertThrows(ResponseStatusException.class, () -> accounts.edit(ID, input, OWNER));
        assertEquals(HttpStatus.BAD_REQUEST, failure.getStatusCode());
        assertNull(jdbc.written);
    }

    @ParameterizedTest
    @CsvSource({"-99999999999,2026-01-01", "99999999999,2026-01-01", "0,0001-01-01", "0,9998-12-31"})
    void inclusiveBalanceLimitsReachStorageUnchanged(long amount, LocalDate date) {
        var input = new AccountController.BalanceInput(amount, date, 0L);
        assertEquals(HttpStatus.NO_CONTENT, accounts.updateBalance(ID, input, OWNER).getStatusCode());
        assertArrayEquals(new Object[] {amount, date, ID, OWNER.getName(), 0L}, jdbc.written);
    }

    @ParameterizedTest
    @CsvSource({"-100000000000,2026-01-01", "100000000000,2026-01-01", "0,0000-12-31", "0,9999-01-01"})
    void balanceJustOutsideEachLimitIsRejectedBeforeWriting(long amount, LocalDate date) {
        var input = new AccountController.BalanceInput(amount, date, 0L);
        var failure = assertThrows(ResponseStatusException.class, () -> accounts.updateBalance(ID, input, OWNER));
        assertEquals(HttpStatus.BAD_REQUEST, failure.getStatusCode());
        assertNull(jdbc.written);
    }

    private static final class RecordingJdbc extends JdbcTemplate {
        private int affectedRows = 1;
        private Object[] written;

        @Override
        public int update(String sql, Object... args) {
            written = args;
            return affectedRows;
        }
    }
}
