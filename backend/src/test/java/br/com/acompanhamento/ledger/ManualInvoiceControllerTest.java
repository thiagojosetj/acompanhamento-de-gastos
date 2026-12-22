package br.com.acompanhamento.ledger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.security.Principal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.web.server.ResponseStatusException;

class ManualInvoiceControllerTest {
    private static final UUID ID = UUID.fromString("10000000-0000-4000-8000-000000000001");
    private static final UUID CARD = UUID.fromString("10000000-0000-4000-8000-000000000002");
    private static final UUID INVOICE = UUID.fromString("10000000-0000-4000-8000-000000000003");
    private static final UUID TRANSACTION = UUID.fromString("10000000-0000-4000-8000-000000000004");
    private static final UUID TOKEN = UUID.fromString("10000000-0000-4000-8000-000000000005");
    private static final Principal OWNER = () -> "synthetic-owner";
    private static final LocalDate DATE = LocalDate.of(2026, 6, 1);
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final PlatformTransactionManager manager = mock(PlatformTransactionManager.class);
    private final ManualInvoiceController controller = new ManualInvoiceController(jdbc, manager);

    private void allowOperation() {
        when(jdbc.queryForList(startsWith("SELECT pg_advisory_xact_lock"), eq(ID.toString()), eq(1L)))
                .thenReturn(List.of(Map.of()));
        when(jdbc.queryForObject(startsWith("SELECT EXISTS (SELECT 1 FROM manual_finance_cancellations"),
                eq(Boolean.class), eq(ID), eq(ID), eq(ID), eq(ID))).thenReturn(false);
    }

    @Test
    void cardAcceptsStrippedNameOfExactly120CharactersAndElevenDigits() {
        allowOperation();
        String name = "C".repeat(109) + "01234567890";
        when(jdbc.queryForObject(startsWith("SELECT EXISTS (SELECT 1 FROM manual_cards WHERE id"),
                eq(Boolean.class), eq(ID), eq(OWNER.getName()), eq(name))).thenReturn(true);
        assertEquals(HttpStatus.NO_CONTENT, controller.card(ID,
                new ManualInvoiceController.CardInput(" " + name + " \t"), OWNER).getStatusCode());
        verify(jdbc).update(startsWith("INSERT INTO manual_cards"), eq(ID), eq(OWNER.getName()), eq(name));
    }

    @Test
    void rejectsNameJustOverLengthOrWithExactlyTwelveDigits() {
        for (String name : List.of("C".repeat(121), "Teste 0000-0000-0000")) {
            var error = assertThrows(ResponseStatusException.class, () -> controller.card(ID,
                    new ManualInvoiceController.CardInput(name), OWNER));
            assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
        }
        verifyNoInteractions(jdbc);
    }

    @Test
    void invoicePermitsInclusiveDateAndAmountBoundaries() {
        allowOperation();
        LocalDate first = LocalDate.of(1, 1, 1), last = LocalDate.of(9998, 12, 31);
        when(jdbc.query(startsWith("SELECT id FROM manual_cards"), org.mockito.ArgumentMatchers.<RowMapper<UUID>>any(),
                eq(OWNER.getName()), eq(CARD))).thenReturn(List.of(CARD));
        when(jdbc.queryForObject(startsWith("SELECT EXISTS (SELECT 1 FROM manual_invoices WHERE owner_id"),
                eq(Boolean.class), eq(OWNER.getName()), eq(CARD), eq(ID), eq(last), eq(first))).thenReturn(false);
        for (Long total : new Long[]{0L, 99999999999L, null}) {
            when(jdbc.queryForObject(startsWith("SELECT EXISTS (SELECT 1 FROM manual_invoices WHERE id"),
                    eq(Boolean.class), eq(ID), eq(OWNER.getName()), eq(CARD), eq(first), eq(last), eq(last), eq(total)))
                    .thenReturn(true);
            var input = new ManualInvoiceController.InvoiceInput(CARD, first, last, last, total);
            assertEquals(HttpStatus.NO_CONTENT, controller.invoice(ID, input, OWNER).getStatusCode());
            verify(jdbc).update(startsWith("INSERT INTO manual_invoices"), eq(ID), eq(OWNER.getName()), eq(CARD),
                    eq(first), eq(last), eq(last), eq(total));
        }
    }

    @Test
    void invoiceRejectsInvalidDatesAndAmountsBeforeStorage() {
        for (LocalDate bad : new LocalDate[]{null, LocalDate.of(0, 12, 31), LocalDate.of(9999, 1, 1)}) {
            rejectInvoice(new ManualInvoiceController.InvoiceInput(CARD, bad, DATE, DATE, 0L));
            rejectInvoice(new ManualInvoiceController.InvoiceInput(CARD, DATE, bad, DATE, 0L));
            rejectInvoice(new ManualInvoiceController.InvoiceInput(CARD, DATE, DATE, bad, 0L));
        }
        rejectInvoice(new ManualInvoiceController.InvoiceInput(CARD, DATE, DATE, DATE, -1L));
        rejectInvoice(new ManualInvoiceController.InvoiceInput(CARD, DATE, DATE, DATE, 100000000000L));
        verifyNoInteractions(jdbc);
    }

    private void rejectInvoice(ManualInvoiceController.InvoiceInput input) {
        var error = assertThrows(ResponseStatusException.class, () -> controller.invoice(ID, input, OWNER));
        assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void occupiedLinkIdAcceptsMatchingReceiptButRejectsMismatchedRevision(boolean payment) throws SQLException {
        allowOperation();
        var input = new ManualInvoiceController.ItemInput(INVOICE, TRANSACTION, 0L);
        ResultSet row = mock(ResultSet.class);
        when(row.getString(1)).thenReturn(OWNER.getName());
        when(row.getObject(2, UUID.class)).thenReturn(INVOICE);
        when(row.getObject(3, UUID.class)).thenReturn(TRANSACTION);
        when(row.getLong(4)).thenReturn(0L);
        when(jdbc.query(startsWith("SELECT owner_id, invoice_id, transaction_id, transaction_revision, unlinked_at FROM " + table(payment)),
                org.mockito.ArgumentMatchers.<RowMapper<Boolean>>any(), eq(ID)))
                .thenAnswer(call -> List.of(call.<RowMapper<Boolean>>getArgument(1).mapRow(row, 0)));

        assertEquals(HttpStatus.NO_CONTENT, (payment ? controller.payment(ID, input, OWNER)
                : controller.item(ID, input, OWNER)).getStatusCode());
        when(row.getLong(4)).thenReturn(1L);
        var error = assertThrows(ResponseStatusException.class, () -> {
            if (payment) controller.payment(ID, input, OWNER);
            else controller.item(ID, input, OWNER);
        });
        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void unlinkLocksTheTransactionReturnedByTheLinkLookup(boolean payment) throws SQLException {
        ResultSet row = mock(ResultSet.class);
        when(row.getObject(1, UUID.class)).thenReturn(TRANSACTION);
        when(jdbc.query(startsWith("SELECT transaction_id FROM " + table(payment)),
                org.mockito.ArgumentMatchers.<RowMapper<UUID>>any(), eq(ID), eq(OWNER.getName())))
                .thenAnswer(call -> java.util.Collections.singletonList(call.<RowMapper<UUID>>getArgument(1).mapRow(row, 0)));

        assertEquals(HttpStatus.NO_CONTENT, (payment ? controller.removePayment(ID, OWNER)
                : controller.removeItem(ID, OWNER)).getStatusCode());
        verify(jdbc).query(argThat((String sql) -> sql != null && sql.startsWith("SELECT id FROM manual_transactions")
                        && sql.contains("FOR UPDATE")),
                org.mockito.ArgumentMatchers.<RowMapper<UUID>>any(), eq(TRANSACTION), eq(OWNER.getName()));
        verify(jdbc).update(startsWith("UPDATE " + table(payment)), eq(ID), eq(OWNER.getName()));
    }

    private static String table(boolean payment) {
        return payment ? "manual_invoice_payments" : "manual_invoice_items";
    }

    @Test
    void snapshotIncludesTheMappedPurchaseOnItsInvoice() throws SQLException {
        when(manager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        when(jdbc.queryForObject(startsWith("SELECT token FROM installment_owner_tokens"), eq(UUID.class),
                eq(OWNER.getName()))).thenReturn(TOKEN);
        ResultSet card = mock(ResultSet.class);
        when(card.getObject(1, UUID.class)).thenReturn(CARD);
        when(card.getString(2)).thenReturn("Cartão fictício");
        when(jdbc.query(startsWith("SELECT id, name FROM manual_cards"), org.mockito.ArgumentMatchers.<RowMapper<ManualInvoiceController.Card>>any(),
                eq(OWNER.getName()))).thenAnswer(call -> java.util.Collections.singletonList(
                        call.<RowMapper<ManualInvoiceController.Card>>getArgument(1).mapRow(card, 0)));
        ResultSet purchase = mock(ResultSet.class);
        when(purchase.getObject(1, UUID.class)).thenReturn(ID);
        when(purchase.getObject(2, UUID.class)).thenReturn(INVOICE);
        when(purchase.getObject(3, UUID.class)).thenReturn(TRANSACTION);
        when(purchase.getString(4)).thenReturn("Compra fictícia");
        when(purchase.getObject(5, LocalDate.class)).thenReturn(DATE);
        when(purchase.getLong(6)).thenReturn(123L);
        when(jdbc.query(contains("FROM manual_invoice_items x"), org.mockito.ArgumentMatchers.<RowMapper<ManualInvoiceController.Item>>any(),
                eq(OWNER.getName()))).thenAnswer(call -> java.util.Collections.singletonList(
                        call.<RowMapper<ManualInvoiceController.Item>>getArgument(1).mapRow(purchase, 0)));

        ResultSet invoice = mock(ResultSet.class);
        when(invoice.getObject(1, UUID.class)).thenReturn(INVOICE);
        when(invoice.getObject(2, UUID.class)).thenReturn(CARD);
        when(invoice.getString(3)).thenReturn("Cartão fictício");
        when(invoice.getObject(4, LocalDate.class)).thenReturn(DATE);
        when(invoice.getObject(5, LocalDate.class)).thenReturn(DATE.plusDays(29));
        when(invoice.getObject(6, LocalDate.class)).thenReturn(DATE.plusDays(35));
        when(invoice.getObject(7, Long.class)).thenReturn(123L);
        when(jdbc.query(contains("FROM manual_invoices i JOIN"), org.mockito.ArgumentMatchers.<RowMapper<ManualInvoiceController.Invoice>>any(),
                eq(OWNER.getName()))).thenAnswer(call -> List.of(call.<RowMapper<ManualInvoiceController.Invoice>>getArgument(1).mapRow(invoice, 0)));

        var expectedPurchase = new ManualInvoiceController.Item(ID, INVOICE, TRANSACTION, "Compra fictícia", DATE, 123L);
        var expectedInvoice = new ManualInvoiceController.Invoice(INVOICE, CARD, "Cartão fictício", DATE,
                DATE.plusDays(29), DATE.plusDays(35), 123L, List.of(expectedPurchase), List.of());
        var expectedCard = new ManualInvoiceController.Card(CARD, "Cartão fictício");
        assertEquals(new ManualInvoiceController.View("BRL", TOKEN, List.of(expectedCard), List.of(expectedInvoice)), controller.list(OWNER));
    }
}
