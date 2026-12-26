package br.com.acompanhamento.integration.pluggy;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class PassportClientTest {
    private static final UUID ITEM = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID BANK = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID CARD = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final UUID CONSENT = UUID.fromString("44444444-4444-4444-8444-444444444444");
    private static final Instant NOW = Instant.parse("2026-12-22T15:00:00Z");
    private static final String WINDOW = "&dateFrom=2026-11-23&dateTo=2026-12-22";
    private static final String CONSENTS_PATH = "/consents?itemId=" + ITEM;
    private static final String ACCOUNTS_PATH = "/accounts?itemId=" + ITEM;
    private static final List<String> METADATA_REQUESTS = List.of("/auth", "/items/" + ITEM, CONSENTS_PATH);
    private final ObjectMapper mapper = new ObjectMapper();
    private final List<String> requests = new ArrayList<>();
    private final Map<String, ObjectNode> numberedResponses = new ConcurrentHashMap<>();
    private HttpServer server;
    private ObjectNode item;
    private ObjectNode consent;
    private ObjectNode otherConsent;
    private ObjectNode thirdConsent;
    private boolean reverseConsentOrder;
    private ObjectNode accounts;
    private ObjectNode bankMovements;
    private ObjectNode cardMovements;
    private ObjectNode nextPage;
    private boolean revokeAfter;
    private boolean changeItemAfter;
    private boolean partialAfter;
    private boolean badRedirect;
    private boolean oversized;
    private String providerErrorPath = "/auth";
    private int providerStatus = 200;
    private String authBody;
    private boolean headersCorrect = true;
    private int consentReads;
    private int itemReads;
    private volatile Runnable beforeResponse = () -> { };

    @BeforeEach
    void setup() throws IOException {
        item = mapper.createObjectNode().put("id", ITEM.toString()).put("status", "UPDATED").put("executionStatus", "SUCCESS")
                .put("lastUpdatedAt", "2026-12-22T12:00:00Z").putNull("consentExpiresAt");
        item.putObject("connector").put("id", 675).put("isOpenFinance", true).put("isSandbox", false);
        addProducts(item);
        consent = mapper.createObjectNode().put("id", CONSENT.toString()).put("itemId", ITEM.toString())
                .put("createdAt", "2026-11-01T00:00:00Z").putNull("revokedAt").putNull("expiresAt");
        addProducts(consent);
        consent.putArray("openFinancePermissionsGranted").add("ACCOUNTS_ALL").add("CREDIT_CARDS_ALL");
        accounts = page(List.of(account(BANK, "BANK"), account(CARD, "CREDIT")));
        bankMovements = transactionPage(List.of(transaction(BANK, 1, "DEBIT", "POSTED", -12.34),
                transaction(BANK, 2, "CREDIT", "PENDING", 1)));
        cardMovements = transactionPage(List.of(transaction(CARD, 3, "DEBIT", "POSTED", 55.55),
                transaction(CARD, 4, "CREDIT", "POSTED", -3.25)));
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", this::respond);
        server.start();
    }

    @AfterEach
    void close() { server.stop(0); }

    @ParameterizedTest
    @CsvSource({"btg,675,BOTH", "rico,605,CARD", "xp,602,ACCOUNT"})
    void checksOnlyProviderMetadataAndReturnsTheAuthorizedProductScope(String bank, int connector, PassportClient.Access expected)
            throws IOException {
        ((ObjectNode) item.get("connector")).put("id", connector);
        if (expected == PassportClient.Access.CARD) item.putArray("products").add("TRANSACTIONS").add("CREDIT_CARDS");
        if (expected == PassportClient.Access.ACCOUNT) consent.putArray("products").add("TRANSACTIONS").add("ACCOUNTS");

        assertEquals(expected, client().checkAccess(bank, ITEM, "synthetic-id", "synthetic-secret"));
        assertEquals(METADATA_REQUESTS, requests);
        assertTrue(headersCorrect);
        assertEquals(mapper.createObjectNode().put("clientId", "synthetic-id").put("clientSecret", "synthetic-secret"),
                mapper.readTree(authBody));
    }

    @Test
    void metadataCheckRejectsUnsupportedSourcesAndNonSyntheticLoopbackCredentialsWithoutTraffic() {
        var client = client();
        assertEquals(PassportClient.Access.UNAVAILABLE, client.checkAccess("other", ITEM, "synthetic-id", "synthetic-secret"));
        assertEquals(PassportClient.Access.UNAVAILABLE, client.checkAccess("btg", null, "synthetic-id", "synthetic-secret"));
        assertEquals(PassportClient.Access.UNAVAILABLE, client.checkAccess("btg", ITEM, "synthetic-id", " "));
        assertEquals(PassportClient.Access.UNAVAILABLE, client.checkAccess("btg", ITEM, "synthetic-id", "not-the-fixture"));
        assertTrue(requests.isEmpty());
    }

    @Test
    void metadataCheckRequiresTheExpectedOpenFinanceItemAndActiveConsent() {
        var client = client();
        assertMetadataResult(client, "rico", PassportClient.Access.CONNECTION, 2);
        var connector = (ObjectNode) item.get("connector");
        connector.put("isSandbox", true);
        assertMetadataResult(client, "btg", PassportClient.Access.CONNECTION, 2);
        connector.put("isSandbox", false).put("isOpenFinance", false);
        assertMetadataResult(client, "btg", PassportClient.Access.CONNECTION, 2);
        connector.put("isOpenFinance", true);
        item.put("consentExpiresAt", NOW.toString());
        assertMetadataResult(client, "btg", PassportClient.Access.CONSENT, 2);
        item.putNull("consentExpiresAt");
        consent.put("expiresAt", NOW.toString());
        assertMetadataResult(client, "btg", PassportClient.Access.CONSENT, 3);
        consent.putNull("expiresAt").put("revokedAt", NOW.toString());
        assertMetadataResult(client, "btg", PassportClient.Access.CONSENT, 3);
        consent.putNull("revokedAt").putArray("openFinancePermissionsGranted").add("ACCOUNTS_ALL").add("CREDIT_CARDS_LIST");
        assertMetadataResult(client, "btg", PassportClient.Access.CONSENT, 3);
    }

    @Test
    void metadataCheckReturnsGenericStateForMalformedProviderDataAndExplicitAdviceForRecognizedHttpFailures() {
        var client = client();
        consent.put("itemId", BANK.toString());
        assertMetadataResult(client, "btg", PassportClient.Access.UNAVAILABLE, 3);
        consent.put("itemId", ITEM.toString());
        consent.put("expiresAt", "invalid-date");
        assertMetadataResult(client, "btg", PassportClient.Access.UNAVAILABLE, 3);
        consent.putNull("expiresAt");
        providerErrorPath = "/items/" + ITEM;
        providerStatus = 404;
        assertMetadataResult(client, "btg", PassportClient.Access.CONNECTION, 2);
        providerStatus = 429;
        assertMetadataResult(client, "btg", PassportClient.Access.TRY_LATER, 2);
        providerErrorPath = "/consents?itemId=" + ITEM;
        providerStatus = 503;
        assertMetadataResult(client, "btg", PassportClient.Access.TRY_LATER, 3);
        providerErrorPath = "/auth";
        providerStatus = 401;
        assertMetadataResult(client, "btg", PassportClient.Access.UNAVAILABLE, 1);
    }

    @Test
    void metadataCheckDoesNotFollowRedirectsOrReturnDataFromOversizedResponses() {
        var client = client();
        badRedirect = true;
        assertMetadataResult(client, "btg", PassportClient.Access.UNAVAILABLE, 1);
        badRedirect = false;
        oversized = true;
        assertMetadataResult(client, "btg", PassportClient.Access.UNAVAILABLE, 1);
    }

    @Test
    void metadataCheckSharesTheSourceTimeBudgetAndStartsANewBudgetOnRetry() {
        var elapsed = new AtomicLong();
        var client = client(elapsed::get);
        beforeResponse = () -> elapsed.addAndGet(Duration.ofSeconds(9).toNanos());
        assertMetadataResult(client, "btg", PassportClient.Access.UNAVAILABLE, 3);
        beforeResponse = () -> { };
        assertMetadataResult(client, "btg", PassportClient.Access.BOTH, 3);
    }

    private void assertMetadataResult(PassportClient client, String bank, PassportClient.Access expected, int requestCount) {
        assertEquals(expected, client.checkAccess(bank, ITEM, "synthetic-id", "synthetic-secret"));
        assertEquals(METADATA_REQUESTS.subList(0, requestCount), requests);
        reset();
    }

    @Test
    void readsConsentedAccountsAndNormalizesDirectionsForBothAccountTypes() {
        AtomicInteger checks = new AtomicInteger();
        var snapshot = client().fetch("btg", ITEM, "synthetic-id", "synthetic-secret", checks::incrementAndGet);
        assertEquals(Instant.parse("2026-12-22T12:00:00Z"), snapshot.updatedAt());
        assertEquals(LocalDate.parse("2026-11-23"), snapshot.from());
        assertEquals(LocalDate.parse("2026-12-22"), snapshot.to());
        assertEquals("Snapshot[redacted]", snapshot.toString());
        var result = snapshot.accounts();
        assertEquals(List.of("/auth", "/items/" + ITEM, "/consents?itemId=" + ITEM,
                "/accounts?itemId=" + ITEM, "/v2/transactions?accountId=" + BANK + WINDOW,
                "/v2/transactions?accountId=" + CARD + WINDOW, "/items/" + ITEM, "/consents?itemId=" + ITEM), requests);
        assertEquals(requests.size() + 1, checks.get());
        assertTrue(headersCorrect);
        assertTrue(authBody.contains("synthetic-id") && authBody.contains("synthetic-secret"));
        var bank = result.getFirst();
        assertFalse(bank.card());
        assertEquals(1, bank.pending());
        assertTrue(bank.key().matches("account_[0-9a-f]{32}"));
        assertEquals("-1234", bank.movements().getFirst().amountMinor());
        assertEquals("2026-12-21", bank.movements().getFirst().date());
        assertEquals("Compra  'Teste'", bank.movements().getFirst().description());
        assertTrue(bank.movements().getFirst().id().matches("ofx_[0-9a-f]{32}"));
        assertTrue(result.getLast().card());
        assertTrue(result.getLast().movements().getFirst().id().matches("ofx_card_[0-9a-f]{32}"));
        assertEquals(List.of("-5555", "325"), result.getLast().movements().stream().map(PassportClient.Movement::amountMinor).toList());
        assertEquals(List.of("DEBIT", "CREDIT"), result.getLast().movements().stream().map(PassportClient.Movement::type).toList());
        assertEquals("Account[redacted]", bank.toString());
        assertEquals("Movement[redacted]", bank.movements().getFirst().toString());
        assertEquals(snapshot, client().fetch("btg", ITEM, "synthetic-id", "synthetic-secret", () -> { }));
    }

    @Test
    void rejectsUnknownBankAndWrongConnectorOrSandboxBeforeReadingAccounts() {
        assertThrows(RuntimeException.class, () -> fetch("other"));
        assertTrue(requests.isEmpty());
        assertThrows(RuntimeException.class, () -> fetch("rico"));
        assertEquals(2, requests.size());
        reset();
        ((ObjectNode) item.get("connector")).put("isSandbox", true);
        assertThrows(RuntimeException.class, () -> fetch("btg"));
        assertEquals(2, requests.size());
        reset();
        ((ObjectNode) item.get("connector")).put("isSandbox", false).put("id", 605);
        assertEquals(2, fetch("rico").size());
        reset();
        ((ObjectNode) item.get("connector")).put("id", 602);
        assertEquals(2, fetch("xp").size());
    }

    @Test
    void refusesPendingResourcesAndKeepsIdentifiersSeparateAcrossInstitutions() {
        item.put("hasResourcesPendingAuthorization", true);
        assertThrows(RuntimeException.class, () -> fetch("btg"));
        assertEquals(2, requests.size());
        item.put("hasResourcesPendingAuthorization", "false");
        assertThrows(RuntimeException.class, () -> fetch("btg"));
        assertEquals(4, requests.size());
        item.put("hasResourcesPendingAuthorization", false);
        var btg = fetch("btg").getFirst();
        ((ObjectNode) item.get("connector")).put("id", 605);
        var rico = fetch("rico").getFirst();
        assertFalse(btg.key().equals(rico.key()));
        assertFalse(btg.movements().getFirst().id().equals(rico.movements().getFirst().id()));
    }

    @Test
    void classifiesOnlyExplicitAuthorizationAndConnectionProblems() {
        var connector = (ObjectNode) item.get("connector");
        connector.put("id", 605);
        assertNextStep(PassportClient.NextStep.CONNECTION);
        connector.put("id", 675).put("isSandbox", true);
        assertNextStep(PassportClient.NextStep.CONNECTION);
        connector.put("isSandbox", false);
        item.put("status", "LOGIN_ERROR").put("executionStatus", "ERROR");
        assertNextStep(PassportClient.NextStep.CONNECTION);
        item.put("executionStatus", "USER_AUTHORIZATION_EXPIRED");
        assertNextStep(PassportClient.NextStep.CONSENT);

        item.put("status", "UPDATED").put("executionStatus", "SUCCESS").put("hasResourcesPendingAuthorization", true);
        assertNextStep(PassportClient.NextStep.CONSENT);
        item.put("hasResourcesPendingAuthorization", false).put("consentExpiresAt", NOW.toString());
        assertNextStep(PassportClient.NextStep.CONSENT);
        item.putNull("consentExpiresAt");
        consent.put("expiresAt", NOW.toString());
        assertNextStep(PassportClient.NextStep.CONSENT);
        consent.putNull("expiresAt").put("revokedAt", NOW.toString());
        assertNextStep(PassportClient.NextStep.CONSENT);
        consent.putNull("revokedAt").remove("openFinancePermissionsGranted");
        assertNextStep(PassportClient.NextStep.CONSENT);
        consent.putArray("openFinancePermissionsGranted").add("ACCOUNTS_ALL").add("CREDIT_CARDS_ALL");
        consent.putArray("products").add("INVESTMENTS");
        assertNextStep(PassportClient.NextStep.CONSENT);
    }

    @Test
    void leavesInvalidResponsesWithoutAdviceAndClassifiesExplicitHttpUnavailableStatuses() {
        item.put("hasResourcesPendingAuthorization", "true");
        assertNextStep(null);
        item.remove("hasResourcesPendingAuthorization");
        item.put("status", false);
        assertNextStep(null);
        item.put("status", "UPDATED").put("id", BANK.toString());
        assertNextStep(null);
        item.put("id", ITEM.toString());
        consent.put("expiresAt", "unknown-date");
        assertNextStep(null);
        consent.putNull("expiresAt");
        for (int code : List.of(429, 500, 503, 599)) {
            providerStatus = code;
            assertNextStep(PassportClient.NextStep.TRY_LATER);
        }
        for (int code : List.of(400, 401, 403, 404)) {
            providerStatus = code;
            assertNextStep(null);
        }
        providerStatus = 404;
        providerErrorPath = "/items/" + ITEM;
        assertNextStep(PassportClient.NextStep.CONNECTION);
    }

    private void assertNextStep(PassportClient.NextStep expected) {
        var error = assertThrows(PassportClient.ReadFailure.class, () -> fetch("btg"));
        assertEquals(expected, error.nextStep());
        reset();
    }

    @Test
    void renewedConsentWinsRegardlessOfOrderButAmbiguousOrForeignHistoryIsRejected() {
        otherConsent = consent.deepCopy().put("id", "66666666-6666-4666-8666-666666666666")
                .put("createdAt", "2026-10-01T00:00:00Z").put("revokedAt", "2026-10-31T15:00:00Z");
        assertEquals(2, fetch("btg").size());
        otherConsent.put("createdAt", "2026-12-01T00:00:00Z").put("revokedAt", "2026-12-02T00:00:00Z");
        reset();
        assertThrows(RuntimeException.class, () -> fetch("btg"));
        assertEquals(3, requests.size());
        otherConsent.putNull("revokedAt").put("createdAt", consent.get("createdAt").textValue());
        assertThrows(RuntimeException.class, () -> fetch("btg"));
        otherConsent.put("createdAt", "2026-12-01T00:00:00Z").put("itemId", CARD.toString());
        assertThrows(RuntimeException.class, () -> fetch("btg"));
    }

    private ObjectNode consentOnSecondPage() {
        var newer = consent.deepCopy().put("id", "66666666-6666-4666-8666-666666666666")
                .put("createdAt", "2026-12-01T00:00:00Z");
        numberedResponses.put(CONSENTS_PATH, page(List.of(consent)).put("totalPages", 2).put("total", 2));
        numberedResponses.put(CONSENTS_PATH + "&page=2", page(List.of(newer)).put("page", 2).put("totalPages", 2).put("total", 2));
        return newer;
    }

    @Test
    void readsBothAccountPagesAndRechecksEveryConsentPageBeforeReturning() {
        consentOnSecondPage();
        consent.put("revokedAt", "2026-11-30T00:00:00Z");
        accounts = page(List.of(account(BANK, "BANK"))).put("totalPages", 2).put("total", 2);
        numberedResponses.put(ACCOUNTS_PATH + "&page=2", page(List.of(account(CARD, "CREDIT")))
                .put("page", 2).put("totalPages", 2).put("total", 2));

        var result = fetch("btg");
        assertEquals(2, result.size());
        assertFalse(result.getFirst().card());
        assertTrue(result.getLast().card());
        assertEquals(List.of("/auth", "/items/" + ITEM, CONSENTS_PATH, CONSENTS_PATH + "&page=2",
                ACCOUNTS_PATH, ACCOUNTS_PATH + "&page=2", "/v2/transactions?accountId=" + BANK + WINDOW,
                "/v2/transactions?accountId=" + CARD + WINDOW, "/items/" + ITEM,
                CONSENTS_PATH, CONSENTS_PATH + "&page=2"), requests);
        assertTrue(headersCorrect);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void rejectsTheLatestConsentRevokedOnPageTwoEvenDuringTheFinalCheck(boolean revokeOnRecheck) {
        var newer = consentOnSecondPage();
        if (revokeOnRecheck) {
            beforeResponse = () -> {
                if (itemReads == 2) newer.put("revokedAt", NOW.toString());
            };
        } else {
            newer.put("revokedAt", NOW.toString());
        }
        var failure = assertThrows(PassportClient.ReadFailure.class, () -> fetch("btg"));
        assertEquals(PassportClient.NextStep.CONSENT, failure.nextStep());
        assertEquals(revokeOnRecheck, requests.contains(ACCOUNTS_PATH));
        assertEquals(revokeOnRecheck ? 2 : 1, itemReads);
        assertEquals(CONSENTS_PATH + "&page=2", requests.getLast());
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1})
    void acceptsEmptyAccountListsWithoutFetchingTransactions(int pages) {
        accounts = page(List.of()).put("totalPages", pages);
        assertTrue(fetch("btg").isEmpty());
        assertEquals(List.of("/auth", "/items/" + ITEM, CONSENTS_PATH, ACCOUNTS_PATH,
                "/items/" + ITEM, CONSENTS_PATH), requests);
    }

    @Test
    void allowsExactlyTwentyPagesAndTwoHundredConsentsInAMetadataCheck() {
        var expected = new ArrayList<>(METADATA_REQUESTS);
        for (int index = 1; index <= 20; index++) {
            var rows = new ArrayList<ObjectNode>();
            for (int offset = 1; offset <= 10; offset++) {
                int number = (index - 1) * 10 + offset;
                rows.add(consent.deepCopy().put("id", new UUID(0, number).toString())
                        .put("createdAt", NOW.minusSeconds(201 - number).toString()));
            }
            String path = index == 1 ? CONSENTS_PATH : CONSENTS_PATH + "&page=" + index;
            if (index > 1) expected.add(path);
            numberedResponses.put(path, page(rows).put("page", index).put("totalPages", 20).put("total", 200));
        }
        assertEquals(PassportClient.Access.BOTH, client().checkAccess("btg", ITEM, "synthetic-id", "synthetic-secret"));
        assertEquals(expected, requests);
    }

    @Test
    void rejectsMoreThanTwoHundredConsentsBeforeReadingAnotherPage() {
        numberedResponses.put(CONSENTS_PATH, page(List.of(consent)).put("totalPages", 2).put("total", 201));
        var failure = assertThrows(PassportClient.ReadFailure.class, () -> fetch("btg"));
        assertEquals("Incomplete page sequence", failure.getMessage());
        assertEquals(METADATA_REQUESTS, requests);
    }

    @ParameterizedTest
    @CsvSource({"-1,0", "0,1", "1,-1", "2,0", "21,1", "1,11"})
    void rejectsInvalidPageCountsAndTotalsBeforeRequestingMoreAccounts(int pages, int total) {
        accounts = page(List.of()).put("totalPages", pages).put("total", total);
        var failure = assertThrows(PassportClient.ReadFailure.class, () -> fetch("btg"));
        assertEquals("Incomplete page sequence", failure.getMessage());
        assertEquals(List.of("/auth", "/items/" + ITEM, CONSENTS_PATH, ACCOUNTS_PATH), requests);
    }

    @ParameterizedTest
    @CsvSource({"1,2,2,1,Incomplete page sequence", "2,1,2,1,Incomplete page sequence",
            "2,2,1,0,Incomplete page sequence", "2,2,2,0,Incomplete item list", "2,2,2,2,Item limit exceeded"})
    void rejectsInconsistentSecondPagesBeforeReadingAnyMovements(int index, int pages, int total, int count, String reason) {
        accounts = page(List.of(account(BANK, "BANK"))).put("totalPages", 2).put("total", 2);
        var rows = List.of(account(CARD, "CREDIT"), account(BANK, "BANK")).subList(0, count);
        numberedResponses.put(ACCOUNTS_PATH + "&page=2", page(rows).put("page", index).put("totalPages", pages).put("total", total));
        var failure = assertThrows(PassportClient.ReadFailure.class, () -> fetch("btg"));
        assertEquals(reason, failure.getMessage());
        assertEquals(List.of("/auth", "/items/" + ITEM, CONSENTS_PATH, ACCOUNTS_PATH, ACCOUNTS_PATH + "&page=2"), requests);
    }

    @Test
    void rejectsEqualOlderConsentDatesInEitherOrder() {
        otherConsent = consent.deepCopy().put("id", "66666666-6666-4666-8666-666666666666")
                .put("createdAt", "2026-10-01T00:00:00Z");
        thirdConsent = otherConsent.deepCopy().put("id", "77777777-7777-4777-8777-777777777777");
        for (boolean reverse : List.of(false, true)) {
            reset();
            reverseConsentOrder = reverse;
            assertThrows(RuntimeException.class, () -> fetch("btg"));
            assertEquals(3, requests.size());
        }
    }

    @Test
    void rejectsFutureUpdateAndExplicitIncompleteRefreshEvenOnFinalCheck() {
        item.put("lastUpdatedAt", NOW.plusSeconds(1).toString());
        assertThrows(RuntimeException.class, () -> fetch("btg"));
        assertEquals(2, requests.size());
        reset();
        item.put("lastUpdatedAt", NOW.toString());
        partialAfter = true;
        assertThrows(RuntimeException.class, () -> fetch("btg"));
        assertEquals(2, itemReads);
        assertEquals(1, consentReads);
        reset();
        partialAfter = false;
        item.putObject("statusDetail");
        assertEquals(2, fetch("btg").size());
    }

    @Test
    void ricoCardOnlyDoesNotRequireBankAccountPermissionsOrReadBankMovements() {
        ((ObjectNode) item.get("connector")).put("id", 605);
        for (ObjectNode scope : List.of(item, consent)) {
            scope.putArray("products").add("CREDIT_CARDS").add("TRANSACTIONS");
        }
        consent.putArray("openFinancePermissionsGranted").add("CREDIT_CARDS_LIST").add("CREDIT_CARDS_TRANSACTIONS");
        accounts = page(List.of(account(CARD, "CREDIT")));
        var details = item.putObject("statusDetail").putNull("accounts");
        details.putObject("creditCards").put("isUpdated", true).putArray("warnings");
        details.putObject("transactions").put("isUpdated", true);
        var cards = fetch("rico");
        assertEquals(1, cards.size());
        assertTrue(cards.getFirst().card());
        assertFalse(requests.stream().anyMatch(path -> path.contains(BANK.toString())));
        consent.putArray("openFinancePermissionsGranted").add("CREDIT_CARDS_LIST").add("ACCOUNTS_TRANSACTIONS");
        reset();
        assertThrows(RuntimeException.class, () -> fetch("rico"));
        assertEquals(3, requests.size());
    }

    @Test
    void xpRequiresCompleteProductUpdatesAndRejectsAccountsOutsideTheGrantedScope() {
        ((ObjectNode) item.get("connector")).put("id", 602);
        var details = item.putObject("statusDetail");
        for (String field : List.of("transactions", "accounts", "creditCards")) {
            reset();
            details.putObject(field).put("isUpdated", false);
            assertThrows(RuntimeException.class, () -> fetch("xp"));
            assertEquals(2, requests.size());
            details.putObject(field).put("isUpdated", true).putArray("warnings").add("synthetic");
            assertThrows(RuntimeException.class, () -> fetch("xp"));
            details.putNull(field);
            assertThrows(RuntimeException.class, () -> fetch("xp"));
            details.putObject(field).put("isUpdated", true).putNull("warnings");
        }
        consent.putArray("products").add("ACCOUNTS").add("TRANSACTIONS");
        consent.putArray("openFinancePermissionsGranted").add("ACCOUNTS_ALL");
        accounts = page(List.of(account(CARD, "CREDIT")));
        reset();
        assertThrows(RuntimeException.class, () -> fetch("xp"));
        assertEquals(4, requests.size());
        accounts = page(List.of(account(BANK, "BANK")));
        assertEquals(1, fetch("xp").size());
    }

    @Test
    void acceptsTheWindowAndAmountBoundariesWithoutRoundingOrUsingForeignCurrency() {
        var movement = transaction(BANK, 1, "DEBIT", "POSTED", -1).put("date", "2026-11-23");
        movement.put("amount", new java.math.BigDecimal("-999999999.99"));
        bankMovements = transactionPage(List.of(movement));
        assertEquals("-99999999999", fetch("btg").getFirst().movements().getFirst().amountMinor());
        movement.put("date", "2026-12-22").put("amount", new java.math.BigDecimal("-0.01"));
        assertEquals("-1", fetch("btg").getFirst().movements().getFirst().amountMinor());
        for (String date : List.of("2026-11-22", "2026-12-23")) {
            movement.put("date", date);
            assertThrows(RuntimeException.class, () -> fetch("btg"));
        }
        movement.put("date", "2026-12-22");
        for (String amount : List.of("-1000000000.00", "-0.009", "0")) {
            movement.put("amount", new java.math.BigDecimal(amount));
            assertThrows(RuntimeException.class, () -> fetch("btg"));
        }
        movement.put("amount", -1).put("currencyCode", "USD");
        assertThrows(RuntimeException.class, () -> fetch("btg"));
    }

    @Test
    void refusesExpiredRevokedOrProductRestrictedAuthorization() {
        item.put("consentExpiresAt", NOW.toString());
        assertThrows(RuntimeException.class, () -> fetch("btg"));
        assertEquals(2, requests.size());
        reset();
        item.putNull("consentExpiresAt");
        consent.put("revokedAt", NOW.minusSeconds(1).toString());
        assertThrows(RuntimeException.class, () -> fetch("btg"));
        assertEquals(3, requests.size());
        reset();
        consent.putNull("revokedAt").put("expiresAt", NOW.toString());
        assertThrows(RuntimeException.class, () -> fetch("btg"));
        assertEquals(3, requests.size());
        reset();
        consent.putNull("expiresAt").putArray("products").add("INVESTMENTS");
        assertThrows(RuntimeException.class, () -> fetch("btg"));
        assertEquals(3, requests.size());
    }

    @Test
    void rechecksItemAndConsentAfterReadingBeforeReturningAnyResults() {
        revokeAfter = true;
        assertThrows(RuntimeException.class, () -> fetch("btg"));
        assertEquals(2, consentReads);
        reset();
        revokeAfter = false;
        changeItemAfter = true;
        assertThrows(RuntimeException.class, () -> fetch("btg"));
        assertEquals(2, itemReads);
        reset();
        changeItemAfter = false;
        var expectedCalls = new AtomicInteger();
        assertThrows(RuntimeException.class, () -> client().fetch("btg", ITEM, "synthetic-id", "synthetic-secret", () -> {
            if (expectedCalls.incrementAndGet() == 9) throw new IllegalArgumentException("private-proof");
        }));
        assertEquals(8, requests.size());
        assertEquals(9, expectedCalls.get());
    }

    @Test
    void limitsAccumulatedDurationBeforeSendingAndStartsANewBudgetForEveryFetch() {
        var elapsed = new AtomicLong();
        PassportClient client = client(elapsed::get);
        var error = assertThrows(RuntimeException.class, () -> client.fetch("btg", ITEM, "synthetic-id", "synthetic-secret",
                () -> elapsed.addAndGet(Duration.ofSeconds(5).toNanos())));
        assertEquals("Source duration exceeded", error.getMessage());
        assertEquals(List.of("/auth", "/items/" + ITEM, "/consents?itemId=" + ITEM, "/accounts?itemId=" + ITEM), requests);

        reset();
        assertEquals(2, client.fetch("btg", ITEM, "synthetic-id", "synthetic-secret", () -> { }).accounts().size());
    }

    @Test
    void rejectsResponseReceivedAtTheSourceDeadlineBeforeContinuing() {
        var elapsed = new AtomicLong();
        var checks = new AtomicInteger();
        beforeResponse = () -> elapsed.set(Duration.ofSeconds(25).toNanos());
        var error = assertThrows(RuntimeException.class, () -> client(elapsed::get).fetch("btg", ITEM, "synthetic-id",
                "synthetic-secret", checks::incrementAndGet));
        assertEquals("Source duration exceeded", error.getMessage());
        assertEquals(List.of("/auth"), requests);
        assertEquals(1, checks.get());
    }

    @Test
    void rejectsFinalResultAtDeadlineEvenAfterRecheckingConsentAndHandlesNanoTimeWrap() {
        long start = Long.MAX_VALUE - Duration.ofSeconds(2).toNanos();
        var elapsed = new AtomicLong(start);
        var checks = new AtomicInteger();
        PassportClient client = client(elapsed::get);
        var error = assertThrows(RuntimeException.class, () -> client.fetch("btg", ITEM, "synthetic-id", "synthetic-secret", () -> {
            if (checks.incrementAndGet() == 9) elapsed.set(start + Duration.ofSeconds(25).toNanos());
            else elapsed.addAndGet(Duration.ofSeconds(1).toNanos());
        }));
        assertEquals("Source duration exceeded", error.getMessage());
        assertEquals(8, requests.size());
        assertEquals(2, consentReads);
        assertEquals(9, checks.get());
    }

    @Test
    void keepsTheSelectedAccountAndWindowWhenTheCursorOnlyRepeatsTheAccount() {
        String compact = "?accountId=" + BANK + "&after=abc%2Bdef%2Fghi==";
        bankMovements.put("next", compact);
        nextPage = transactionPage(List.of(transaction(BANK, 5, "CREDIT", "POSTED", 3)));
        assertEquals(2, fetch("btg").getFirst().movements().size());
        assertEquals("/v2/transactions?accountId=" + BANK + WINDOW + "&after=abc%2Bdef%2Fghi==", requests.get(5));

        reset();
        nextPage.put("next", "?after=abc%2Bdef%2Fghi==" + WINDOW + "&accountId=" + BANK);
        assertThrows(RuntimeException.class, () -> fetch("btg"));
        assertEquals(6, requests.size());
    }

    @Test
    void neverFollowsAnIncompleteOrAmbiguousScopeEvenWhenTheCursorLooksValid() {
        String base = "?accountId=" + BANK;
        for (String invalid : List.of("?after=t", "?accountId=" + CARD + "&after=t",
                base + "&dateTo=2026-12-22&after=t", base + "&dateFrom=2026-11-23&after=t",
                base + WINDOW.replace("11-23", "11-22") + "&after=t", base + "&after=t&after=u",
                base + "&accountId=" + BANK + "&after=t", base + "&after=t&extra=1",
                base + "&after=", base + "&after=t#ignored", base + "&after=%", base + WINDOW,
                "https://example.invalid/v2/transactions" + base + "&after=t")) {
            reset();
            bankMovements.put("next", invalid);
            assertThrows(RuntimeException.class, () -> fetch("btg"));
            assertEquals(5, requests.size());
        }
    }

    @Test
    void verifiesCursorFiltersAndRejectsDuplicatesOrInvalidMovements() {
        String filter = "?accountId=" + BANK + WINDOW;
        bankMovements.put("next", filter + "&after=abc%2Fdef");
        nextPage = transactionPage(List.of(transaction(BANK, 5, "CREDIT", "POSTED", 3)));
        assertEquals(2, fetch("btg").getFirst().movements().size());
        reset();
        bankMovements.put("next", "?accountId=" + CARD + WINDOW + "&after=abc");
        assertThrows(RuntimeException.class, () -> fetch("btg"));
        reset();
        bankMovements.put("next", filter + "&after=abc");
        nextPage = transactionPage(List.of(transaction(BANK, 1, "DEBIT", "POSTED", 5)));
        assertThrows(RuntimeException.class, () -> fetch("btg"));
        reset();
        bankMovements = transactionPage(List.of(transaction(BANK, 1, "OTHER", "POSTED", 1)));
        assertThrows(RuntimeException.class, () -> fetch("btg"));
        reset();
        bankMovements = transactionPage(List.of(transaction(BANK, 1, "DEBIT", "POSTED", 1.234)));
        assertThrows(RuntimeException.class, () -> fetch("btg"));
        reset();
        bankMovements = transactionPage(List.of(transaction(BANK, 1, "DEBIT", "POSTED", -1.234)));
        assertThrows(RuntimeException.class, () -> fetch("btg"));
        reset();
        bankMovements = transactionPage(List.of(transaction(BANK, 1, "DEBIT", "POSTED", 1)));
        assertThrows(RuntimeException.class, () -> fetch("btg"));
        reset();
        bankMovements = transactionPage(List.of(transaction(BANK, 1, "DEBIT", "POSTED", -1)));
        cardMovements = transactionPage(List.of(transaction(CARD, 2, "DEBIT", "POSTED", -1)));
        assertThrows(RuntimeException.class, () -> fetch("btg"));
    }

    @Test
    void refusesMissingOrIncompleteActualPermissionsAndAcceptsExplicitGroups() {
        consent.remove("openFinancePermissionsGranted");
        assertThrows(RuntimeException.class, () -> fetch("btg"));
        assertEquals(3, requests.size());
        reset();
        consent.putArray("openFinancePermissionsGranted").add("ACCOUNTS_LIST").add("CREDIT_CARDS_ALL");
        assertThrows(RuntimeException.class, () -> fetch("btg"));
        assertEquals(3, requests.size());
        reset();
        consent.putArray("openFinancePermissionsGranted").add("ACCOUNTS_LIST").add("ACCOUNTS_TRANSACTIONS")
                .add("CREDIT_CARDS_LIST").add("CREDIT_CARDS_TRANSACTIONS");
        assertEquals(2, fetch("btg").size());
        reset();
        consent.putArray("openFinancePermissionsGranted").add("ACCOUNTS_ALL").add("CREDIT_CARDS_LIST");
        assertThrows(RuntimeException.class, () -> fetch("btg"));
        assertEquals(3, requests.size());
    }

    @Test
    void stopsBeforeNetworkOnDeniedCheckAndRejectsRedirectAndTooManyAccountsOrRows() {
        assertThrows(RuntimeException.class, () -> client().fetch("btg", ITEM, "synthetic-id", "synthetic-secret", () -> {
            throw new IllegalStateException("private");
        }));
        assertTrue(requests.isEmpty());
        badRedirect = true;
        assertThrows(RuntimeException.class, () -> fetch("btg"));
        assertEquals(List.of("/auth"), requests);
        reset();
        badRedirect = false;
        accounts.put("total", 11);
        assertThrows(RuntimeException.class, () -> fetch("btg"));
        assertEquals(4, requests.size());
        reset();
        accounts = page(List.of(account(BANK, "BANK"), account(CARD, "CREDIT")));
        List<ObjectNode> rows = new ArrayList<>();
        for (int i = 1; i <= 201; i++) rows.add(transaction(BANK, i, "DEBIT", "POSTED", -1));
        bankMovements = transactionPage(rows);
        assertThrows(RuntimeException.class, () -> fetch("btg"));
        reset();
        oversized = true;
        assertThrows(RuntimeException.class, () -> fetch("btg"));
        assertEquals(1, requests.size());
    }

    private PassportClient client() {
        return client(System::nanoTime);
    }

    private PassportClient client(LongSupplier nanoTime) {
        return PassportClient.forLoopbackTest(URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
                Duration.ofSeconds(5), Clock.fixed(NOW, ZoneOffset.UTC), nanoTime);
    }

    private List<PassportClient.Account> fetch(String bank) {
        return client().fetch(bank, ITEM, "synthetic-id", "synthetic-secret", () -> { }).accounts();
    }

    private void reset() { requests.clear(); itemReads = consentReads = 0; }

    private void addProducts(ObjectNode node) { node.putArray("products").add("ACCOUNTS").add("CREDIT_CARDS").add("TRANSACTIONS"); }

    private ObjectNode account(UUID id, String type) {
        return mapper.createObjectNode().put("id", id.toString()).put("itemId", ITEM.toString())
                .put("type", type).put("subtype", "CREDIT".equals(type) ? "CREDIT_CARD" : "CHECKING_ACCOUNT").put("currencyCode", "BRL");
    }

    private ObjectNode transaction(UUID account, int number, String type, String status, double amount) {
        String id = "55555555-5555-4555-8555-" + String.format("%012d", number);
        return mapper.createObjectNode().put("id", id).put("accountId", account.toString()).put("date", "2026-12-21T00:00:00Z")
                .put("type", type).put("status", status).put("currencyCode", "BRL").put("amount", amount)
                .put("description", "Compra, \"Teste\"");
    }

    private ObjectNode page(List<? extends JsonNode> rows) {
        ObjectNode page = mapper.createObjectNode().put("page", 1).put("totalPages", 1).put("total", rows.size());
        page.putArray("results").addAll(rows);
        return page;
    }

    private ObjectNode transactionPage(List<? extends JsonNode> rows) {
        ObjectNode page = mapper.createObjectNode().putNull("next");
        page.putArray("results").addAll(rows);
        return page;
    }

    private void respond(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().toString();
        requests.add(path);
        int code = path.equals(providerErrorPath) ? providerStatus : 200;
        ObjectNode body;
        if ("/auth".equals(path)) {
            headersCorrect &= "POST".equals(exchange.getRequestMethod()) && exchange.getRequestHeaders().getFirst("X-API-KEY") == null;
            authBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            if (badRedirect) {
                exchange.getResponseHeaders().set("Location", "/redirected");
                exchange.sendResponseHeaders(302, -1);
                exchange.close();
                return;
            }
            body = mapper.createObjectNode().put("apiKey", oversized ? "x".repeat(1_048_577) : "synthetic-token");
        } else {
            headersCorrect &= "GET".equals(exchange.getRequestMethod()) && "synthetic-token".equals(exchange.getRequestHeaders().getFirst("X-API-KEY"));
            var numbered = numberedResponses.get(path);
            if (numbered != null) {
                body = numbered;
            } else if (path.equals("/items/" + ITEM)) {
                body = item.deepCopy();
                if (++itemReads == 2) {
                    if (changeItemAfter) body.put("lastUpdatedAt", "2026-12-22T12:01:00Z");
                    if (partialAfter) body.putObject("statusDetail").putObject("transactions").put("isUpdated", false);
                }
            } else if (path.equals(CONSENTS_PATH)) {
                ObjectNode selected = consent.deepCopy();
                if (++consentReads == 2 && revokeAfter) selected.put("revokedAt", NOW.toString());
                if (thirdConsent != null) body = page(reverseConsentOrder
                        ? List.of(otherConsent, thirdConsent, selected) : List.of(selected, otherConsent, thirdConsent));
                else if (otherConsent == null) body = page(List.of(selected));
                else body = page(consentReads == 1 ? List.of(selected, otherConsent) : List.of(otherConsent, selected));
            } else if (path.equals(ACCOUNTS_PATH)) body = accounts;
            else if (path.startsWith("/v2/transactions?accountId=" + BANK)) body = path.contains("&after=") ? nextPage : bankMovements;
            else if (path.equals("/v2/transactions?accountId=" + CARD + WINDOW)) body = cardMovements;
            else { code = 404; body = mapper.createObjectNode(); }
        }
        byte[] bytes = mapper.writeValueAsBytes(body);
        beforeResponse.run();
        exchange.sendResponseHeaders(code, bytes.length);
        try (var output = exchange.getResponseBody()) { output.write(bytes); }
        exchange.close();
    }
}
