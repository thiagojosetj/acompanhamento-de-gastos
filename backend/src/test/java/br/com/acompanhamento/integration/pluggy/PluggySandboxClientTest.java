package br.com.acompanhamento.integration.pluggy;

import static org.junit.jupiter.api.Assertions.*;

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
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class PluggySandboxClientTest {
    private static final UUID ITEM = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID ACCOUNT = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private HttpServer server;
    private String itemStatus;
    private String transactionResponse;
    private int calls;
    private boolean stallBody;
    private boolean blankApiKey;
    private boolean multiAccount;
    private boolean invalidZeroPages;
    private boolean zeroTotalMultiPage;
    private boolean authorizationHeaderSeen;
    private String accountTypeJson = "";
    private static final Instant NOW = Instant.parse("2026-12-01T13:00:00Z");
    private final MutableClock clock = new MutableClock();
    private int expireOnCall;

    @BeforeEach
    void setup() throws IOException {
        itemStatus = "{\"id\":\"" + ITEM + "\",\"connector\":{\"isSandbox\":true},\"status\":\"UPDATED\",\"executionStatus\":\"SUCCESS\",\"lastUpdatedAt\":\"2026-12-01T12:00:00Z\"}";
        transactionResponse = "{\"results\":[{\"id\":\"33333333-3333-3333-3333-333333333333\",\"accountId\":\"" + ACCOUNT + "\",\"amount\":-12.34,\"currencyCode\":\"BRL\"}],\"next\":null}";
        server = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
        server.createContext("/", this::handle);
        server.start();
    }

    @AfterEach
    void cleanup() { server.stop(0); }

    @Test
    void sandboxRejectsConflictingErrorAndTrailingDocuments() {
        String valid = itemStatus;
        itemStatus = valid.replace("\"status\"", "\"error\":{\"code\":\"EXPIRED\"},\"status\"");
        assertThrows(PluggySandboxClient.PluggyException.class, () -> client().fetch(ITEM, "synthetic-id", "synthetic-secret"));
        assertEquals(2, calls);
        itemStatus = valid + " {}";
        assertThrows(PluggySandboxClient.PluggyException.class, () -> client().fetch(ITEM, "synthetic-id", "synthetic-secret"));
        assertEquals(4, calls);
    }

    @Test
    void readsOnlySandboxRecordsWithExactMoneyAndExplicitUnknowns() {
        var result = client().fetch(ITEM, "synthetic-id", "synthetic-secret");
        assertEquals(1, result.accounts().size());
        assertEquals(-1234L, result.accounts().getFirst().transactions().getFirst().amountMinor().orElseThrow());
        assertTrue(result.accounts().getFirst().balanceMinor().isEmpty());
        assertTrue(result.accounts().getFirst().type().isEmpty());
        assertTrue(result.accounts().getFirst().transactions().getFirst().type().isEmpty());
        assertEquals("2026-12-01T12:00:00Z", result.lastUpdatedAt().toString());
        assertFalse(result.toString().contains("2026"));
        assertFalse(result.accounts().getFirst().toString().contains(ACCOUNT.toString()));
        assertFalse(result.accounts().getFirst().transactions().getFirst().toString().contains("1234"));
        assertEquals(4, calls);
        assertTrue(authorizationHeaderSeen);
    }

    @Test
    void rejectsExpiredOrInvalidExplicitConsentBeforeReadingProducts() {
        String item = itemStatus;
        for (String expiry : List.of("\"2026-12-01T12:59:59Z\"", "\"" + NOW + "\"", "\"\"",
                "\"invalid-date\"", "42", "{}")) {
            itemStatus = withFields(item, "\"consentExpiresAt\":" + expiry);
            calls = 0;
            assertThrows(PluggySandboxClient.PluggyException.class, () -> timedClient().fetch(ITEM, "synthetic-id", "synthetic-secret"));
            assertEquals(2, calls);
        }
    }

    @Test
    void acceptsMissingNullAndFutureConsentExpiry() {
        String item = itemStatus;
        for (String expiry : List.of("null", "\"2026-12-01T13:01:00Z\"")) {
            itemStatus = withFields(item, "\"consentExpiresAt\":" + expiry);
            calls = 0;
            assertEquals(1, timedClient().fetch(ITEM, "synthetic-id", "synthetic-secret").accounts().size());
            assertEquals(4, calls);
        }
        itemStatus = item;
        assertEquals(1, timedClient().fetch(ITEM, "synthetic-id", "synthetic-secret").accounts().size());
    }

    @Test
    void rechecksDeadlineBeforeEveryAccountAndTransactionPageAndAfterLastResponse() {
        itemStatus = withFields(itemStatus, "\"consentExpiresAt\":\"2026-12-01T13:01:00Z\"");
        multiAccount = true;
        transactionResponse = "{\"results\":[],\"next\":\"?accountId=" + ACCOUNT + "&after=cursor1\"}";
        for (int sent = 2; sent <= 6; sent++) {
            calls = 0;
            clock.now = NOW;
            int completed = sent;
            assertThrows(PluggySandboxClient.PluggyException.class, () -> timedClient().fetch(ITEM, "synthetic-id", "synthetic-secret", () -> {
                if (calls == completed) clock.now = NOW.plusSeconds(60);
            }));
            assertEquals(completed, calls);
        }
        calls = 0;
        clock.now = NOW;
        expireOnCall = 7;
        assertThrows(PluggySandboxClient.PluggyException.class, () -> timedClient().fetch(ITEM, "synthetic-id", "synthetic-secret"));
        assertEquals(7, calls);
    }

    @Test
    void rejectsExplicitlyMissingOrFailedRelevantProductsBeforeReading() {
        String item = itemStatus;
        for (String fields : List.of(
                "\"products\":[]",
                "\"products\":[\"ACCOUNTS\"]",
                "\"products\":[\"TRANSACTIONS\",\"INVESTMENTS\"]",
                "\"products\":[\"ACCOUNTS\",\"TRANSACTIONS\",false]",
                "\"products\":\"ACCOUNTS\"",
                "\"statusDetail\":{\"accounts\":null}",
                "\"statusDetail\":{\"transactions\":null}",
                "\"statusDetail\":{\"accounts\":{\"isUpdated\":false}}",
                "\"statusDetail\":{\"transactions\":{\"isUpdated\":false}}",
                "\"statusDetail\":{\"creditCards\":{\"isUpdated\":false}}",
                "\"products\":[\"ACCOUNTS\",\"TRANSACTIONS\",\"CREDIT_CARDS\"],\"statusDetail\":{\"creditCards\":null}",
                "\"statusDetail\":{\"transactions\":{\"isUpdated\":\"true\"}}",
                "\"statusDetail\":{\"transactions\":{\"isUpdated\":true,\"warnings\":[{\"code\":\"005\",\"providerMessage\":\"synthetic-private-text\"}]}}",
                "\"statusDetail\":{\"accounts\":{\"warnings\":[{\"code\":\"004\"}]}}")) {
            itemStatus = withFields(item, fields);
            calls = 0;
            var error = assertThrows(PluggySandboxClient.PluggyException.class, () -> timedClient().fetch(ITEM, "synthetic-id", "synthetic-secret"));
            assertFalse(error.toString().contains("synthetic-private-text"));
            assertEquals(2, calls);
        }
    }

    @Test
    void acceptsOmittedOptionalMetadataAndApplicableProductCoverage() {
        String item = itemStatus;
        for (String fields : List.of(
                "\"products\":null,\"statusDetail\":null",
                "\"products\":[\"ACCOUNTS\",\"TRANSACTIONS\"],\"statusDetail\":{\"creditCards\":null}",
                "\"products\":[\"CREDIT_CARDS\",\"TRANSACTIONS\"],\"statusDetail\":{\"accounts\":null,\"creditCards\":{\"isUpdated\":true}}",
                "\"statusDetail\":{\"accounts\":{},\"transactions\":{\"warnings\":[{\"code\":\"unknown\"}]},\"investments\":{\"isUpdated\":false}}")) {
            itemStatus = withFields(item, fields);
            calls = 0;
            assertEquals(1, timedClient().fetch(ITEM, "synthetic-id", "synthetic-secret").accounts().size());
            assertEquals(4, calls);
        }
    }

    private static String withFields(String item, String fields) {
        return item.substring(0, item.length() - 1) + "," + fields + "}";
    }

    private PluggySandboxClient timedClient() {
        return PluggySandboxClient.forLoopbackTest(URI.create("http://localhost:" + server.getAddress().getPort()),
                Duration.ofSeconds(10), 10000, 500, clock);
    }

    private static final class MutableClock extends Clock {
        private volatile Instant now = NOW;
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return Clock.fixed(now, zone); }
        @Override public Instant instant() { return now; }
    }

    @Test
    void readsExplicitTypesWithoutInferringDirectionFromAmount() {
        accountTypeJson = ",\"type\":\"CREDIT\"";
        transactionResponse = transactionResponse.replace("\"amount\":-12.34", "\"type\":\"CREDIT\",\"amount\":-12.34");
        var credit = client().fetch(ITEM, "synthetic-id", "synthetic-secret").accounts().getFirst();
        assertEquals("CREDIT", credit.type().orElseThrow());
        assertEquals("CREDIT", credit.transactions().getFirst().type().orElseThrow());
        assertEquals(-1234L, credit.transactions().getFirst().amountMinor().orElseThrow());

        accountTypeJson = ",\"type\":\"BANK\"";
        transactionResponse = transactionResponse.replace("\"type\":\"CREDIT\"", "\"type\":\"DEBIT\"");
        var bank = client().fetch(ITEM, "synthetic-id", "synthetic-secret").accounts().getFirst();
        assertEquals("BANK", bank.type().orElseThrow());
        assertEquals("DEBIT", bank.transactions().getFirst().type().orElseThrow());
    }

    @Test
    void unrecognizedTypesRemainUnknownAndAreRedacted() {
        accountTypeJson = ",\"type\":\"unexpected\"";
        transactionResponse = transactionResponse.replace("\"amount\":", "\"type\":\"unexpected\",\"amount\":");
        var account = client().fetch(ITEM, "synthetic-id", "synthetic-secret").accounts().getFirst();
        assertTrue(account.type().isEmpty());
        assertTrue(account.transactions().getFirst().type().isEmpty());
        assertEquals("Account[redacted]", account.toString());
        assertEquals("Movement[redacted]", account.transactions().getFirst().toString());

        accountTypeJson = ",\"type\":null";
        transactionResponse = transactionResponse.replace("\"type\":\"unexpected\"", "\"type\":null");
        var nullable = client().fetch(ITEM, "synthetic-id", "synthetic-secret").accounts().getFirst();
        assertTrue(nullable.type().isEmpty());
        assertTrue(nullable.transactions().getFirst().type().isEmpty());
    }

    @Test
    void followsOpaqueCursorWithoutUsingAProviderSuppliedHost() {
        transactionResponse = "{\"results\":[],\"next\":\"?accountId=" + ACCOUNT + "&after=cursor1\"}";
        var result = client().fetch(ITEM, "synthetic-id", "synthetic-secret");
        assertEquals(1, result.accounts().getFirst().transactions().size());
        assertEquals(5, calls);
    }

    @Test
    void followsAccountPaginationAndKeepsAccountsSeparate() {
        multiAccount = true;
        var result = client().fetch(ITEM, "synthetic-id", "synthetic-secret");
        assertEquals(2, result.accounts().size());
        assertEquals(6, calls);
    }

    @Test
    void rejectsZeroPagesWithNonzeroTotal() {
        invalidZeroPages = true;
        assertThrows(PluggySandboxClient.PluggyException.class, () -> client().fetch(ITEM, "synthetic-id", "synthetic-secret"));
    }

    @Test
    void rejectsMultiplePagesWithZeroTotal() {
        zeroTotalMultiPage = true;
        assertThrows(PluggySandboxClient.PluggyException.class, () -> client().fetch(ITEM, "synthetic-id", "synthetic-secret"));
    }

    @Test
    void refusesOversizedProviderResponse() {
        itemStatus = itemStatus.substring(0, itemStatus.length() - 1)
                + ",\"padding\":\"" + "x".repeat(1_048_576) + "\"}";
        assertThrows(PluggySandboxClient.PluggyException.class, () -> client().fetch(ITEM, "synthetic-id", "synthetic-secret"));
        assertEquals(2, calls);
    }

    @Test
    void rejectsBlankApiKeyBeforeAnyFinancialRead() {
        blankApiKey = true;
        assertThrows(PluggySandboxClient.PluggyException.class, () -> client().fetch(ITEM, "synthetic-id", "synthetic-secret"));
        assertEquals(1, calls);
    }

    @Test
    void rejectsMissingProviderCursorInsteadOfTreatingItAsComplete() {
        transactionResponse = "{\"results\":[]}";
        assertThrows(PluggySandboxClient.PluggyException.class, () -> client().fetch(ITEM, "synthetic-id", "synthetic-secret"));
    }

    @Test
    void rejectsAmbiguousDuplicateSandboxFlagBeforeReadingFinancialData() {
        itemStatus = itemStatus.replace("\"isSandbox\":true", "\"isSandbox\":false,\"isSandbox\":true");
        assertThrows(PluggySandboxClient.PluggyException.class, () -> client().fetch(ITEM, "synthetic-id", "synthetic-secret"));
        assertEquals(2, calls);
    }

    @Test
    void rejectsRealOrIncompleteItemBeforeReadingFinancialData() {
        itemStatus = itemStatus.replace("true", "false");
        assertThrows(PluggySandboxClient.PluggyException.class, () -> client().fetch(ITEM, "synthetic-id", "synthetic-secret"));
        assertEquals(2, calls);
    }

    @Test
    void preservesLiteralSlashInOpaqueCursor() {
        transactionResponse = "{\"results\":[],\"next\":\"?accountId=" + ACCOUNT + "&after=opaque/cursor\"}";
        var result = client().fetch(ITEM, "synthetic-id", "synthetic-secret");
        assertEquals(1, result.accounts().getFirst().transactions().size());
    }

    @Test
    void rejectsUntrustedCursorAndNeverLeaksCredentialsInError() {
        transactionResponse = "{\"results\":[],\"next\":\"https://attacker.invalid/steal\"}";
        var ex = assertThrows(PluggySandboxClient.PluggyException.class, () -> client().fetch(ITEM, "synthetic-id", "synthetic-secret"));
        assertFalse(ex.toString().contains("synthetic-secret"));
        assertEquals(4, calls);
    }

    @Test
    void rejectsFractionalCentsRatherThanRounding() {
        transactionResponse = transactionResponse.replace("-12.34", "1.001");
        assertThrows(PluggySandboxClient.PluggyException.class, () -> client().fetch(ITEM, "synthetic-id", "synthetic-secret"));
    }

    @Test
    void rejectsAmountsWithoutExplicitBrlCurrency() {
        transactionResponse = transactionResponse.replace("BRL", "USD");
        assertThrows(PluggySandboxClient.PluggyException.class, () -> client().fetch(ITEM, "synthetic-id", "synthetic-secret"));
        transactionResponse = transactionResponse.replace("\"currencyCode\":\"USD\"", "\"currencyCode\":null");
        assertThrows(PluggySandboxClient.PluggyException.class, () -> client().fetch(ITEM, "synthetic-id", "synthetic-secret"));
    }

    @Test
    void boundsRequestsAndItemsForEntireFetch() {
        URI endpoint = URI.create("http://localhost:" + server.getAddress().getPort());
        var itemLimited = PluggySandboxClient.forLoopbackTest(endpoint, java.time.Duration.ofSeconds(5), 1, 100);
        assertThrows(PluggySandboxClient.PluggyException.class, () -> itemLimited.fetch(ITEM, "synthetic-id", "synthetic-secret"));
        var requestLimited = PluggySandboxClient.forLoopbackTest(endpoint, java.time.Duration.ofSeconds(5), 100, 3);
        assertThrows(PluggySandboxClient.PluggyException.class, () -> requestLimited.fetch(ITEM, "synthetic-id", "synthetic-secret"));
    }

    @Test
    void timesOutWhenHeadersArriveButResponseBodyStalls() {
        stallBody = true;
        var shortTimeout = PluggySandboxClient.forLoopbackTest(URI.create("http://localhost:" + server.getAddress().getPort()), java.time.Duration.ofMillis(300));
        assertTimeoutPreemptively(java.time.Duration.ofSeconds(2), () ->
                assertThrows(PluggySandboxClient.PluggyException.class, () -> shortTimeout.fetch(ITEM, "synthetic-id", "synthetic-secret")));
    }

    private PluggySandboxClient client() {
        return PluggySandboxClient.forLoopbackTest(URI.create("http://localhost:" + server.getAddress().getPort()));
    }

    private void handle(HttpExchange exchange) throws IOException {
        calls++;
        if (calls == expireOnCall) clock.now = NOW.plusSeconds(60);
        String path = exchange.getRequestURI().getPath();
        if (!path.equals("/auth")) authorizationHeaderSeen |= "synthetic-token".equals(exchange.getRequestHeaders().getFirst("X-API-KEY"));
        String body;
        if (path.equals("/auth") && exchange.getRequestMethod().equals("POST")) {
            if (stallBody) {
                exchange.sendResponseHeaders(200, 100);
                try { Thread.sleep(3000); } catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
                exchange.close();
                return;
            }
            body = blankApiKey ? "{\"apiKey\":\"\"}" : "{\"apiKey\":\"synthetic-token\"}";
        } else if (path.equals("/items/" + ITEM) && exchange.getRequestMethod().equals("GET")) {
            body = itemStatus;
        } else if (path.equals("/accounts") && exchange.getRequestMethod().equals("GET")) {
            boolean second = exchange.getRequestURI().getRawQuery().contains("page=2");
            UUID account = second ? UUID.fromString("55555555-5555-5555-5555-555555555555") : ACCOUNT;
            int page = second ? 2 : 1;
            int total = multiAccount ? 2 : 1;
            int pages = invalidZeroPages ? 0 : (zeroTotalMultiPage ? 2 : total);
            if (zeroTotalMultiPage) {
                body = "{\"page\":" + page + ",\"total\":0,\"totalPages\":" + pages + ",\"results\":[]}";
            } else {
                body = "{\"page\":" + page + ",\"total\":" + total + ",\"totalPages\":" + pages + ",\"results\":[{\"id\":\"" + account + "\",\"itemId\":\"" + ITEM + "\",\"balance\":null,\"currencyCode\":null" + accountTypeJson + "}]}";
            }
        } else if (path.equals("/v2/transactions") && exchange.getRequestMethod().equals("GET")) {
            if (exchange.getRequestURI().getRawQuery().contains("55555555-5555-5555-5555-555555555555")) {
                body = "{\"results\":[],\"next\":null}";
            } else body = (exchange.getRequestURI().getRawQuery().contains("after=cursor1") || exchange.getRequestURI().getRawQuery().contains("after=opaque/cursor"))
                    ? "{\"results\":[{\"id\":\"44444444-4444-4444-4444-444444444444\",\"accountId\":\"" + ACCOUNT + "\",\"amount\":1,\"currencyCode\":\"BRL\"}],\"next\":null}"
                    : transactionResponse;
        } else {
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
            return;
        }
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}
