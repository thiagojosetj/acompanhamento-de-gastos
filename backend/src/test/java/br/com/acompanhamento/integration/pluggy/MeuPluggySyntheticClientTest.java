package br.com.acompanhamento.integration.pluggy;

import static org.junit.jupiter.api.Assertions.*;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MeuPluggySyntheticClientTest {
    private static final UUID ITEM = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID ACCOUNT = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-07T12:00:00Z"), ZoneOffset.UTC);
    private HttpServer server;
    private String item;
    private String accounts;
    private String transactions;
    private volatile int calls;
    private boolean delay;
    private boolean failTransactions;
    private boolean multiPage;

    @BeforeEach
    void setup() throws IOException {
        item = "{\"id\":\"" + ITEM + "\",\"status\":\"UPDATED\",\"executionStatus\":\"SUCCESS\",\"lastUpdatedAt\":\"2026-12-07T11:00:00Z\",\"consentExpiresAt\":\"2026-12-08T12:00:00Z\"}";
        accounts = "{\"page\":1,\"totalPages\":1,\"total\":1,\"results\":[{\"id\":\"" + ACCOUNT + "\",\"itemId\":\"" + ITEM + "\",\"type\":\"CREDIT\",\"balance\":null,\"currencyCode\":null}]}";
        transactions = "{\"results\":[{\"id\":\"33333333-3333-3333-3333-333333333333\",\"accountId\":\"" + ACCOUNT + "\",\"amount\":-12.34,\"currencyCode\":\"BRL\",\"date\":\"2026-12-06\",\"status\":\"PENDING\"}],\"next\":null}";
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::handle);
        server.start();
    }

    @AfterEach void cleanup() { server.stop(0); }
    private MeuPluggySyntheticClient client() { return MeuPluggySyntheticClient.forLoopbackTest(URI.create("http://127.0.0.1:" + server.getAddress().getPort()), Duration.ofSeconds(2), CLOCK); }
    private MeuPluggySyntheticClient.Snapshot fetch() { return client().fetch(ITEM, "synthetic-id", "synthetic-secret"); }

    @Test void readsSyntheticPersonalDataExactlyWithoutClaimingCompleteness() {
        var snapshot = fetch();
        assertEquals("2026-12-08T12:00:00Z", snapshot.consentExpiresAt().toString());
        assertFalse(snapshot.complete());
        assertEquals("CREDIT", snapshot.accounts().getFirst().type().orElseThrow());
        assertTrue(snapshot.accounts().getFirst().balanceMinor().isEmpty());
        assertEquals(-1234L, snapshot.accounts().getFirst().transactions().getFirst().amountMinor().orElseThrow());
        assertEquals("PENDING", snapshot.accounts().getFirst().transactions().getFirst().status().orElseThrow());
        assertFalse(snapshot.toString().contains(ITEM.toString()));
        assertEquals(4, calls);
    }

    @Test void refusesExpiredMissingOrMalformedConsentBeforeReadingAccounts() {
        for (String expiry : new String[]{"2026-12-07T12:00:00Z", "2026-12-06T12:00:00Z", "not-a-date"}) {
            item = item.replaceAll("\\\"consentExpiresAt\\\":\\\"[^\\\"]*\\\"", "\"consentExpiresAt\":\"" + expiry + "\"");
            calls = 0;
            assertThrows(MeuPluggySyntheticClient.PluggyException.class, this::fetch);
            assertEquals(2, calls);
        }
        item = item.replaceAll(",\\\"consentExpiresAt\\\":\\\"[^\\\"]*\\\"", ""); calls = 0;
        assertThrows(MeuPluggySyntheticClient.PluggyException.class, this::fetch);
        assertEquals(2, calls);
    }

    @Test void expiredProviderStateAndWrongIdentityStopBeforeFinancialReads() {
        item = item.replace("UPDATED", "LOGIN_ERROR").replace("SUCCESS", "USER_AUTHORIZATION_EXPIRED");
        var expired = assertThrows(MeuPluggySyntheticClient.PluggyException.class, this::fetch);
        assertEquals("Personal authorization expired", expired.getMessage()); assertEquals(2, calls);
        item = item.replace("LOGIN_ERROR", "UPDATED").replace("USER_AUTHORIZATION_EXPIRED", "SUCCESS").replace(ITEM.toString(), ACCOUNT.toString()); calls = 0;
        assertThrows(MeuPluggySyntheticClient.PluggyException.class, this::fetch); assertEquals(2, calls);
    }

    @Test void rejectsContradictoryAuthorizationEvenWithUpdatedStatus() {
        item = item.replace("\"status\"", "\"error\":{\"code\":\"USER_AUTHORIZATION_EXPIRED\"},\"status\"");
        assertThrows(MeuPluggySyntheticClient.PluggyException.class, this::fetch);
        assertEquals(2, calls);
    }

    @Test void rejectsTrailingJsonBeforeFollowingTheItem() {
        item += " {}";
        assertThrows(MeuPluggySyntheticClient.PluggyException.class, this::fetch);
        assertEquals(2, calls);
    }

    @Test void emptyAccountsAreUnconfirmedRatherThanProofOfNoMovements() {
        accounts = "{\"page\":1,\"totalPages\":0,\"total\":0,\"results\":[]}";
        var snapshot = fetch(); assertTrue(snapshot.accounts().isEmpty()); assertFalse(snapshot.complete());
    }

    @Test void rejectsMalformedMoneyMissingCursorAndPartialProviderFailure() {
        transactions = transactions.replace("-12.34", "1.001"); assertThrows(MeuPluggySyntheticClient.PluggyException.class, this::fetch);
        transactions = "{\"results\":[]}"; assertThrows(MeuPluggySyntheticClient.PluggyException.class, this::fetch);
        failTransactions = true; assertThrows(MeuPluggySyntheticClient.PluggyException.class, this::fetch);
    }

    @Test void cursorCannotRedirectCredentialsAndOnlyLiteralLoopbackIsAllowed() {
        transactions = "{\"results\":[],\"next\":\"https://attacker.invalid/steal\"}";
        var ex = assertThrows(MeuPluggySyntheticClient.PluggyException.class, this::fetch);
        assertFalse(ex.toString().contains("synthetic-secret"));
        assertThrows(IllegalArgumentException.class, () -> MeuPluggySyntheticClient.forLoopbackTest(URI.create("https://api.pluggy.ai"), Duration.ofSeconds(1), CLOCK));
        assertThrows(IllegalArgumentException.class, () -> MeuPluggySyntheticClient.forLoopbackTest(URI.create("http://localhost:8080"), Duration.ofSeconds(1), CLOCK));
    }

    @Test void timeoutAfterHeadersDoesNotYieldPartialData() {
        delay = true;
        var shortClient = MeuPluggySyntheticClient.forLoopbackTest(URI.create("http://127.0.0.1:" + server.getAddress().getPort()), Duration.ofMillis(200), CLOCK);
        assertTimeoutPreemptively(Duration.ofSeconds(2), () -> assertThrows(MeuPluggySyntheticClient.PluggyException.class, () -> shortClient.fetch(ITEM, "synthetic-id", "synthetic-secret")));
    }

    @Test void followsCursorForSameAccountWithoutClaimingCoverage() {
        transactions = "{\"results\":[],\"next\":\"?accountId=" + ACCOUNT + "&after=next1\"}";
        var result = fetch();
        assertEquals(1, result.accounts().getFirst().transactions().size());
        assertFalse(result.complete());
        assertEquals(5, calls);
    }

    @Test void rejectsDuplicateJsonWrongAccountAndNonBrlAmounts() {
        item = item.replace("\"status\":\"UPDATED\"", "\"status\":\"LOGIN_ERROR\",\"status\":\"UPDATED\"");
        assertThrows(MeuPluggySyntheticClient.PluggyException.class, this::fetch);
        item = item.replace("\"status\":\"LOGIN_ERROR\",", "");
        transactions = transactions.replace(ACCOUNT.toString(), ITEM.toString());
        assertThrows(MeuPluggySyntheticClient.PluggyException.class, this::fetch);
        transactions = transactions.replace(ITEM.toString(), ACCOUNT.toString()).replace("BRL", "USD");
        assertThrows(MeuPluggySyntheticClient.PluggyException.class, this::fetch);
    }

    @Test void realCredentialsAreRejectedBeforeAnyRequest() {
        assertThrows(MeuPluggySyntheticClient.PluggyException.class, () -> client().fetch(ITEM, "other-id", "other-secret"));
        assertEquals(0, calls);
    }

    @Test void refusesResultWhenConsentExpiresDuringTheRead() {
        Clock advancing = new Clock() {
            private int checks;
            @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
            @Override public Clock withZone(java.time.ZoneId zone) { return this; }
            @Override public Instant instant() {
                return checks++ == 0 ? Instant.parse("2026-12-07T12:00:00Z") : Instant.parse("2026-12-08T12:00:00Z");
            }
        };
        var client = MeuPluggySyntheticClient.forLoopbackTest(URI.create("http://127.0.0.1:" + server.getAddress().getPort()), Duration.ofSeconds(2), advancing);
        assertThrows(MeuPluggySyntheticClient.PluggyException.class, () -> client.fetch(ITEM, "synthetic-id", "synthetic-secret"));
        assertEquals(2, calls);
    }

    @Test void financialPagesWithAnErrorCannotBeInterpretedAsSuccess() {
        transactions = transactions.replace("\"results\"", "\"error\":{\"code\":\"USER_AUTHORIZATION_EXPIRED\"},\"results\"");
        assertThrows(MeuPluggySyntheticClient.PluggyException.class, this::fetch);
        assertEquals(4, calls);
    }

    @Test void expirationAfterTheFinalPageStillInvalidatesTheResult() {
        Clock expiring = new Clock() {
            @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
            @Override public Clock withZone(java.time.ZoneId zone) { return this; }
            @Override public Instant instant() { return calls < 4 ? CLOCK.instant() : CLOCK.instant().plusSeconds(86400); }
        };
        var reader = MeuPluggySyntheticClient.forLoopbackTest(
                URI.create("http://127.0.0.1:" + server.getAddress().getPort()), Duration.ofSeconds(2), expiring);
        assertThrows(MeuPluggySyntheticClient.PluggyException.class, () -> reader.fetch(ITEM, "synthetic-id", "synthetic-secret"));
        assertEquals(4, calls);
    }

    @Test void aRevokedPageGuardPreventsTheCursorRequest() {
        transactions = "{\"results\":[],\"next\":\"?accountId=" + ACCOUNT + "&after=next1\"}";
        assertThrows(SyntheticLoopbackFlow.FlowException.class,
                () -> client().fetch(ITEM, "synthetic-id", "synthetic-secret", () -> {
                    if (calls == 4) throw new SyntheticLoopbackFlow.FlowException();
                }));
        assertEquals(4, calls);
    }

    @Test void readsAllAccountPagesAndKeepsEachAccountSeparate() {
        multiPage = true;
        var result = fetch();
        assertEquals(2, result.accounts().size());
        assertEquals(1, result.accounts().getFirst().transactions().size());
        assertTrue(result.accounts().getLast().transactions().isEmpty());
        assertEquals(6, calls);
    }

    @Test void enforcesTheCombinedItemBudgetAtItsBoundary() {
        var exact = limitedClient(2, 4);
        assertEquals(1, exact.fetch(ITEM, "synthetic-id", "synthetic-secret").accounts().size());
        calls = 0;
        var exceeded = limitedClient(1, 4);
        var error = assertThrows(MeuPluggySyntheticClient.PluggyException.class,
                () -> exceeded.fetch(ITEM, "synthetic-id", "synthetic-secret"));
        assertEquals("Item limit exceeded", error.getMessage());
        assertEquals(4, calls);
    }

    @Test void enforcesTheRequestBudgetBeforeSendingTheExcessRequest() {
        var exact = limitedClient(2, 4);
        exact.fetch(ITEM, "synthetic-id", "synthetic-secret");
        assertEquals(4, calls);
        calls = 0;
        var exceeded = limitedClient(2, 3);
        var error = assertThrows(MeuPluggySyntheticClient.PluggyException.class,
                () -> exceeded.fetch(ITEM, "synthetic-id", "synthetic-secret"));
        assertEquals("Request limit exceeded", error.getMessage());
        assertEquals(3, calls);
    }

    @Test void testLimitsCannotBeInvalidOrExceedHardLimits() {
        assertThrows(IllegalArgumentException.class, () -> limitedClient(0, 1));
        assertThrows(IllegalArgumentException.class, () -> limitedClient(10001, 1));
        assertThrows(IllegalArgumentException.class, () -> limitedClient(1, 0));
        assertThrows(IllegalArgumentException.class, () -> limitedClient(1, 501));
        assertEquals(0, calls);
    }

    @Test void budgetsRemainGlobalAcrossAccountPages() {
        multiPage = true;
        var exact = limitedClient(3, 6);
        assertEquals(2, exact.fetch(ITEM, "synthetic-id", "synthetic-secret").accounts().size());
        assertEquals(6, calls);
        calls = 0;
        var tooManyItems = limitedClient(2, 6);
        var itemError = assertThrows(MeuPluggySyntheticClient.PluggyException.class,
                () -> tooManyItems.fetch(ITEM, "synthetic-id", "synthetic-secret"));
        assertEquals("Item limit exceeded", itemError.getMessage());
        assertEquals(5, calls);
        calls = 0;
        var tooManyRequests = limitedClient(3, 5);
        var requestError = assertThrows(MeuPluggySyntheticClient.PluggyException.class,
                () -> tooManyRequests.fetch(ITEM, "synthetic-id", "synthetic-secret"));
        assertEquals("Request limit exceeded", requestError.getMessage());
        assertEquals(5, calls);
    }

    private MeuPluggySyntheticClient limitedClient(int items, int requests) {
        return MeuPluggySyntheticClient.forLoopbackTest(
                URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
                Duration.ofSeconds(2), CLOCK, items, requests);
    }

    private void handle(HttpExchange exchange) throws IOException {
        calls++;
        String path = exchange.getRequestURI().getPath();
        String body;
        if (path.equals("/auth")) {
            if (delay) { exchange.sendResponseHeaders(200, 100); try { Thread.sleep(1500); } catch (InterruptedException ex) { Thread.currentThread().interrupt(); } exchange.close(); return; }
            body = "{\"apiKey\":\"synthetic-token\"}";
        } else if (path.equals("/items/" + ITEM)) body = item;
        else if (path.equals("/accounts")) {
            boolean second = exchange.getRequestURI().getRawQuery().contains("page=2");
            body = !multiPage ? accounts : second
                    ? "{\"page\":2,\"totalPages\":2,\"total\":2,\"results\":[{\"id\":\"55555555-5555-5555-5555-555555555555\",\"itemId\":\"" + ITEM + "\"}]}"
                    : accounts.replace("\"totalPages\":1,\"total\":1", "\"totalPages\":2,\"total\":2");
        }
        else if (path.equals("/v2/transactions")) {
            if (failTransactions) { exchange.sendResponseHeaders(503, -1); exchange.close(); return; }
            body = exchange.getRequestURI().getRawQuery().contains("55555555-5555-5555-5555-555555555555")
                    ? "{\"results\":[],\"next\":null}"
                    : exchange.getRequestURI().getRawQuery().contains("after=next1")
                    ? "{\"results\":[{\"id\":\"44444444-4444-4444-4444-444444444444\",\"accountId\":\"" + ACCOUNT + "\",\"amount\":1,\"currencyCode\":\"BRL\"}],\"next\":null}"
                    : transactions;
        }
        else { exchange.sendResponseHeaders(404, -1); exchange.close(); return; }
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8); exchange.sendResponseHeaders(200, bytes.length); exchange.getResponseBody().write(bytes); exchange.close();
    }
}
