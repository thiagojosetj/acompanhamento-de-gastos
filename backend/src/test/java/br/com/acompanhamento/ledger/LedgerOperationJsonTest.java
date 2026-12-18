package br.com.acompanhamento.ledger;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.security.Principal;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.server.ResponseStatusException;

class LedgerOperationJsonTest {
    private static final Principal OWNER = () -> "synthetic-owner";
    private static final UUID ITEM = UUID.fromString("10000000-0000-4000-8000-000000000001");
    private static final UUID OPERATION = UUID.fromString("20000000-0000-4000-8000-000000000002");

    private static ObjectNode account(String name) {
        return JsonNodeFactory.instance.objectNode().put("action", "ACCOUNT_CREATE")
                .put("kind", "ACCOUNT").put("name", name);
    }

    private static MockHttpServletRequest request(int size, int declared) {
        String json = account("Poupança").toString();
        byte[] body = (json + " ".repeat(size - json.getBytes(UTF_8).length)).getBytes(UTF_8);
        assertEquals(size, body.length);
        var request = new MockHttpServletRequest() {
            @Override public int getContentLength() { return declared; }
            @Override public long getContentLengthLong() { return declared; }
        };
        request.setContent(body);
        return request;
    }

    @ParameterizedTest
    @ValueSource(ints = {4096, -1})
    void acceptsExactly4096Utf8BytesWithOrWithoutDeclaredLength(int declared) {
        var service = mock(AccountOperationService.class);
        var controller = new AccountOperationController(service);
        var response = controller.apply(OPERATION, request(4096, declared), OWNER);
        assertEquals(HttpStatus.NO_CONTENT, response.getStatusCode());
        var expected = new AccountOperationService.Input("ACCOUNT_CREATE", null, null, null,
                "Poupança", "ACCOUNT", null, null);
        verify(service).apply(OPERATION, expected, OWNER);
    }

    @ParameterizedTest
    @CsvSource({"4096,4097", "4097,4097", "4097,-1", "4097,4096"})
    void rejectsExcessDeclaredOrReceivedBytesBeforeApplying(int size, int declared) {
        var service = mock(AccountOperationService.class);
        var controller = new AccountOperationController(service);
        var request = request(size, declared);
        var failure = assertThrows(ResponseStatusException.class, () -> controller.apply(OPERATION, request, OWNER));
        assertEquals(HttpStatus.PAYLOAD_TOO_LARGE, failure.getStatusCode());
        verifyNoInteractions(service);
    }

    private static byte[] balance(long amount, LocalDate date) {
        return JsonNodeFactory.instance.objectNode().put("action", "ACCOUNT_BALANCE")
                .put("accountId", ITEM.toString()).put("revision", 7)
                .put("amountMinor", amount).put("date", date.toString()).toString().getBytes(UTF_8);
    }

    @ParameterizedTest
    @CsvSource({"-99999999999,2026-01-01", "99999999999,2026-01-01", "0,0001-01-01", "0,9998-12-31"})
    void balanceKeepsExactLimitsAndRevision(long amount, LocalDate date) {
        var expected = new AccountOperationService.Input("ACCOUNT_BALANCE", ITEM, 7L, null, null, null, amount, date);
        assertEquals(expected, AccountOperationController.parse(balance(amount, date)));
    }

    @ParameterizedTest
    @CsvSource({"-100000000000,2026-01-01", "100000000000,2026-01-01", "0,0000-12-31", "0,9999-01-01"})
    void rejectsBalanceOutsideEachLimit(long amount, LocalDate date) {
        var failure = assertThrows(ResponseStatusException.class,
                () -> AccountOperationController.parse(balance(amount, date)));
        assertEquals(HttpStatus.BAD_REQUEST, failure.getStatusCode());
    }

    private static ObjectNode deletion() {
        return JsonNodeFactory.instance.objectNode().put("action", "CATEGORY_DELETE")
                .put("categoryId", ITEM.toString()).put("revision", 7)
                .putNull("name").putNull("parentId");
    }

    private static CategoryOperationService.Input parseCategory(ObjectNode body) {
        return CategoryOperationController.parse(body.toString().getBytes(UTF_8));
    }

    @Test
    void categoryDeletionKeepsNonzeroRevisionAndExplicitNulls() {
        var expected = new CategoryOperationService.Input("CATEGORY_DELETE", ITEM, 7L, null, null);
        assertEquals(expected, parseCategory(deletion()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"categoryId", "revision", "name", "parentId"})
    void categoryDeletionRequiresIdAndRevisionAndForbidsNameAndParent(String field) {
        ObjectNode body = deletion();
        switch (field) {
            case "categoryId", "revision" -> body.putNull(field);
            case "name" -> body.put(field, "Compras");
            case "parentId" -> body.put(field, OPERATION.toString());
            default -> throw new IllegalArgumentException(field);
        }
        var failure = assertThrows(ResponseStatusException.class, () -> parseCategory(body));
        assertEquals(HttpStatus.BAD_REQUEST, failure.getStatusCode());
    }

    @Test
    void readsTheReservationForThisOperationAndOwner() {
        var service = mock(CategoryOperationService.class);
        var expected = new CategoryOperationService.Input("CATEGORY_DELETE", ITEM, 7L, null, null);
        when(service.reserved(OPERATION, OWNER)).thenReturn(expected);
        assertEquals(expected, new CategoryOperationController(service).reserved(OPERATION, OWNER));
    }

    @Test
    void namesAcceptEightyCharactersAfterTrimming() {
        String name = "A".repeat(80);
        byte[] create = account(" " + name + " ").toString().getBytes(UTF_8);
        var rename = deletion().put("action", "CATEGORY_RENAME").put("name", " " + name + " ");
        assertEquals(name, AccountOperationController.parse(create).name());
        assertEquals(name, parseCategory(rename).name());
    }

    @Test
    void namesRejectEightyOneCharacters() {
        String name = "A".repeat(81);
        byte[] create = account(name).toString().getBytes(UTF_8);
        var rename = deletion().put("action", "CATEGORY_RENAME").put("name", name);
        var accountError = assertThrows(ResponseStatusException.class, () -> AccountOperationController.parse(create));
        var categoryError = assertThrows(ResponseStatusException.class, () -> parseCategory(rename));
        assertEquals(HttpStatus.BAD_REQUEST, accountError.getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST, categoryError.getStatusCode());
    }
}
