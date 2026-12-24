package br.com.acompanhamento.integration.pluggy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.acompanhamento.security.CsrfController;
import br.com.acompanhamento.security.SecurityConfig;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

class PassportMobileFlowTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String LOOPBACK = "127.0.0.1";
    private static final String HOST = "synthetic.tailnet.ts.net";
    private static final String ORIGIN = "https://" + HOST;
    private static final String OWNER = "clara-local";
    private static final String PASSWORD = "synthetic-password";
    private static final String CLIENT_ID = "synthetic-id";
    private static final String CLIENT_SECRET = "synthetic-secret";
    private static final String API_KEY = "synthetic-api-key";
    private static final String CONTEXT_HEADER = "X-Ledger-Context";
    private static final String CONTEXT = fixtureId(1);
    private static final String STATUS = "/api/passport/status";
    private static final String READ = "/api/passport/read";
    private static final String REVOKE = "/api/passport/revoke";
    private static final Instant START = Instant.parse("2026-12-23T02:59:30Z");
    private static final Instant REFRESH = START.plusSeconds(60);
    private static final String UPDATED = "2026-12-22T19:57:00Z";
    private static final LocalDate FIRST_DAY = LocalDate.parse("2026-12-22");

    @ParameterizedTest
    @CsvSource({"rico, 605", "xp, 602"})
    void readsBtgAndConfiguredXpGroupBankThroughPrivateMobileSession(String bank, int connector) throws Exception {
        var btg = new Bank("btg", 675, 10, Instant.parse("2027-01-05T12:00:00Z"), List.of(
                new Account(12, false, List.of(
                        new Movement(13, "PIX para feira fictícia", "DEBIT", "POSTED", "-42.75", "-4275"),
                        new Movement(14, "PIX recebido fictício", "CREDIT", "POSTED", "123.40", "12340"),
                        new Movement(15, "PIX em processamento", "DEBIT", "PENDING", "-0.01", ""))),
                new Account(16, true, List.of(
                        new Movement(17, "Compra fictícia no cartão", "DEBIT", "POSTED", "55.55", "-5555"),
                        new Movement(18, "Estorno fictício no cartão", "CREDIT", "POSTED", "-3.25", "325")))));
        var partner = new Bank(bank, connector, 20, REFRESH, List.of(
                new Account(22, true, List.of(
                        new Movement(23, "Compra fictícia na farmácia", "DEBIT", "POSTED", "26.90", "-2690")))));
        var provider = new Provider();
        HttpServer server = HttpServer.create(new InetSocketAddress(LOOPBACK, 0), 0);
        try (var app = new AnnotationConfigWebApplicationContext()) {
            server.createContext("/", provider::respond);
            server.start();
            var clock = new TestClock();
            var client = PassportClient.forLoopbackTest(URI.create("http://" + LOOPBACK + ":" + server.getAddress().getPort()),
                    Duration.ofSeconds(5), clock);
            var mvc = mobileApp(app, clock, client, btg, partner);

            mvc.perform(proxy(get(STATUS)).header(CONTEXT_HEADER, CONTEXT)).andExpect(status().isUnauthorized());
            var csrfBeforeLogin = mvc.perform(proxy(get("/api/csrf"))).andExpect(status().isOk()).andReturn();
            JsonNode loginCsrf = JSON.readTree(csrfBeforeLogin.getResponse().getContentAsByteArray());
            var login = mvc.perform(proxy(post("/login"))
                            .session((MockHttpSession) csrfBeforeLogin.getRequest().getSession(false))
                            .header("Origin", ORIGIN).param("username", OWNER).param("password", PASSWORD)
                            .header(loginCsrf.path("headerName").textValue(), loginCsrf.path("token").textValue()))
                    .andExpect(status().isNoContent()).andReturn();
            var session = (MockHttpSession) login.getRequest().getSession(false);
            JsonNode csrf = JSON.readTree(mvc.perform(proxy(get("/api/csrf")).session(session))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());

            var active = mvc.perform(proxy(get(STATUS)).session(session).header(CONTEXT_HEADER, CONTEXT))
                    .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                    .andExpect(jsonPath("$.active").value(true)).andExpect(jsonPath("$.mobile").value(true))
                    .andExpect(jsonPath("$.sources.length()").value(2)).andExpect(jsonPath("$.sources[0]").value("btg"))
                    .andExpect(jsonPath("$.sources[1]").value(bank))
                    .andExpect(jsonPath("$.expiresAt").value(START.plus(Duration.ofHours(2)).toString()))
                    .andReturn().getResponse().getContentAsString();
            assertRedacted(active, btg, partner);

            mvc.perform(proxy(post(READ)).session(session).header(CONTEXT_HEADER, CONTEXT).header("Origin", ORIGIN))
                    .andExpect(status().isForbidden());
            mvc.perform(action(READ, session, csrf, fixtureId(2), ORIGIN)).andExpect(status().isPreconditionFailed());
            mvc.perform(action(READ, session, csrf, CONTEXT, "https://other.tailnet.ts.net")).andExpect(status().isForbidden());
            provider.assertTraffic(0);

            provider.expectRead(btg, FIRST_DAY, false, false);
            provider.expectRead(partner, FIRST_DAY, false, false);
            JsonNode first = read(mvc, session, csrf, START, btg, partner);
            assertSource(first.path("sources").get(0), btg, FIRST_DAY, false);
            assertSource(first.path("sources").get(1), partner, FIRST_DAY, false);
            provider.assertTraffic(15);

            clock.now = REFRESH.minusSeconds(1);
            mvc.perform(action(READ, session, csrf, CONTEXT, ORIGIN)).andExpect(status().isConflict());
            provider.assertTraffic(15);

            clock.now = REFRESH;
            var nextDay = FIRST_DAY.plusDays(1);
            provider.expectRead(btg, nextDay, false, true);
            provider.expectRead(partner, nextDay, true, false);
            JsonNode second = read(mvc, session, csrf, REFRESH, btg, partner);
            assertSource(second.path("sources").get(0), btg, nextDay, true);
            JsonNode unavailable = second.path("sources").get(1);
            assertEquals(bank, unavailable.path("bank").textValue());
            assertEquals("UNAVAILABLE", unavailable.path("state").textValue());
            assertEquals("CONSENT", unavailable.path("nextStep").textValue());
            assertTrue(unavailable.path("accounts").isArray());
            assertEquals(0, unavailable.path("accounts").size());
            for (String field : List.of("from", "to", "updatedAt")) assertTrue(unavailable.path(field).isNull());
            provider.assertTraffic(26);

            mvc.perform(action(REVOKE, session, csrf, CONTEXT, ORIGIN)).andExpect(status().isNoContent())
                    .andExpect(header().string("Cache-Control", "no-store"));
            mvc.perform(proxy(get(STATUS)).session(session).header(CONTEXT_HEADER, CONTEXT))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false))
                    .andExpect(jsonPath("$.mobile").value(false)).andExpect(jsonPath("$.sources.length()").value(0));
            clock.now = REFRESH.plus(Duration.ofHours(1));
            mvc.perform(action(READ, session, csrf, CONTEXT, ORIGIN)).andExpect(status().isGone());
            provider.assertTraffic(26);
        } finally {
            server.stop(0);
        }
    }

    private static MockMvc mobileApp(AnnotationConfigWebApplicationContext app, Clock clock, PassportClient client,
            Bank btg, Bank partner) throws Exception {
        app.setServletContext(new MockServletContext());
        app.getEnvironment().setActiveProfiles("remote", "passport-mobile");
        app.getEnvironment().getPropertySources().addFirst(new MapPropertySource("synthetic-passport", Map.ofEntries(
                Map.entry("APP_USERNAME", OWNER), Map.entry("APP_PASSWORD", PASSWORD),
                Map.entry("server.address", LOOPBACK), Map.entry("server.forward-headers-strategy", "none"),
                Map.entry("server.servlet.session.cookie.secure", "true"), Map.entry("CLARA_PASSPORT_ENABLED", "true"),
                Map.entry("CLARA_SANDBOX_ENABLED", "false"), Map.entry("CLARA_PASSPORT_MOBILE_ENABLED", "true"),
                Map.entry("CLARA_PASSPORT_MOBILE_HOST", HOST), Map.entry("CLARA_PASSPORT_CLIENT_ID", CLIENT_ID),
                Map.entry("CLARA_PASSPORT_CLIENT_SECRET", CLIENT_SECRET), Map.entry("CLARA_PASSPORT_BTG", fixtureId(btg.item())),
                Map.entry("CLARA_PASSPORT_RICO", "rico".equals(partner.name()) ? fixtureId(partner.item()) : ""),
                Map.entry("CLARA_PASSPORT_XP", "xp".equals(partner.name()) ? fixtureId(partner.item()) : ""))));
        app.addBeanFactoryPostProcessor(factory -> {
            factory.registerSingleton("testClock", clock);
            factory.registerSingleton("loopbackPassportClient", client);
        });
        app.register(WebConfig.class, SecurityConfig.class, CsrfController.class,
                Class.forName("br.com.acompanhamento.ledger.LedgerContextGuard"));
        app.refresh();
        return MockMvcBuilders.webAppContextSetup(app).apply(SecurityMockMvcConfigurers.springSecurity()).build();
    }

    private static MockHttpServletRequestBuilder proxy(MockHttpServletRequestBuilder request) {
        return request.header("X-Forwarded-Proto", "https").header("X-Forwarded-Host", HOST);
    }

    private static MockHttpServletRequestBuilder action(String path, MockHttpSession session, JsonNode csrf,
            String ledgerContext, String origin) {
        return proxy(post(path)).session(session).header("Origin", origin).header(CONTEXT_HEADER, ledgerContext)
                .header(csrf.path("headerName").textValue(), csrf.path("token").textValue());
    }

    private static JsonNode read(MockMvc mvc, MockHttpSession session, JsonNode csrf, Instant checkedAt, Bank... banks)
            throws Exception {
        var response = mvc.perform(action(READ, session, csrf, CONTEXT, ORIGIN))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.checkedAt").value(checkedAt.toString()))
                .andExpect(jsonPath("$.expiresAt").value(START.plus(Duration.ofHours(2)).toString()))
                .andExpect(jsonPath("$.sources.length()").value(banks.length)).andReturn().getResponse();
        assertRedacted(response.getContentAsString(), banks);
        return JSON.readTree(response.getContentAsByteArray());
    }

    private static void assertSource(JsonNode source, Bank bank, LocalDate day, boolean refreshed) {
        assertEquals(bank.name(), source.path("bank").textValue());
        assertEquals("OK", source.path("state").textValue());
        assertEquals(UPDATED, source.path("updatedAt").textValue());
        assertEquals(day.minusDays(29).toString(), source.path("from").textValue());
        assertEquals(day.toString(), source.path("to").textValue());
        assertTrue(source.path("nextStep").isNull());
        assertEquals(bank.accounts().size(), source.path("accounts").size());
        for (int i = 0; i < bank.accounts().size(); i++) {
            Account fixture = bank.accounts().get(i);
            JsonNode account = source.path("accounts").get(i);
            assertTrue(account.path("key").asText().matches("account_[0-9a-f]{32}"));
            assertEquals(JSON.getNodeFactory().booleanNode(fixture.card()), account.path("card"));
            var posted = fixture.movements().stream().filter(movement -> "POSTED".equals(movement.status())).toList();
            assertEquals(JSON.getNodeFactory().numberNode(fixture.movements().size() - posted.size()), account.path("pending"));
            assertEquals(posted.size(), account.path("movements").size());
            for (int j = 0; j < posted.size(); j++) {
                Movement movement = posted.get(j);
                JsonNode row = account.path("movements").get(j);
                assertTrue(row.path("id").asText().matches(fixture.card() ? "ofx_card_[0-9a-f]{32}" : "ofx_[0-9a-f]{32}"));
                assertEquals((refreshed ? day : day.minusDays(29)).toString(), row.path("date").textValue());
                assertEquals(movement.description(), row.path("description").textValue());
                assertEquals(movement.minor(), row.path("amountMinor").textValue());
                assertEquals(movement.type(), row.path("type").textValue());
                assertEquals("UNKNOWN", row.path("history").textValue());
            }
        }
    }

    private static void assertRedacted(String body, Bank... banks) {
        var privateValues = new ArrayList<>(List.of(HOST, CONTEXT, PASSWORD, CLIENT_ID, CLIENT_SECRET, API_KEY));
        for (Bank bank : banks) {
            privateValues.add(fixtureId(bank.item()));
            privateValues.add(fixtureId(bank.item() + 1));
            for (Account account : bank.accounts()) {
                privateValues.add(fixtureId(account.id()));
                account.movements().forEach(movement -> privateValues.add(fixtureId(movement.id())));
            }
        }
        assertFalse(privateValues.stream().anyMatch(body::contains), "The response exposed a synthetic private value");
    }

    private static String fixtureId(int number) {
        return String.format(Locale.ROOT, "00000000-0000-4000-8000-%012d", number);
    }

    private record Bank(String name, int connector, int item, Instant consentExpiry, List<Account> accounts) { }
    private record Account(int id, boolean card, List<Movement> movements) { }
    private record Movement(int id, String description, String type, String status, String amount, String minor) { }
    private record Exchange(String path, ObjectNode response) { }

    private static final class Provider {
        private final Queue<Exchange> expected = new ConcurrentLinkedQueue<>();
        private final AtomicInteger received = new AtomicInteger();
        private final AtomicInteger unexpected = new AtomicInteger();

        void expectRead(Bank bank, LocalDate day, boolean expired, boolean refreshed) {
            String item = fixtureId(bank.item());
            ObjectNode itemBody = JSON.createObjectNode().put("id", item).put("status", "UPDATED")
                    .put("executionStatus", "SUCCESS").put("lastUpdatedAt", UPDATED).putNull("consentExpiresAt");
            itemBody.putObject("connector").put("id", bank.connector()).put("isOpenFinance", true).put("isSandbox", false);
            var products = itemBody.putArray("products").add("CREDIT_CARDS").add("TRANSACTIONS");
            boolean hasBankAccount = bank.accounts().stream().anyMatch(account -> !account.card());
            if (hasBankAccount) products.add("ACCOUNTS");
            ObjectNode consent = JSON.createObjectNode().put("id", fixtureId(bank.item() + 1)).put("itemId", item)
                    .put("createdAt", "2026-11-01T01:00:00Z").putNull("revokedAt")
                    .put("expiresAt", bank.consentExpiry().toString());
            consent.set("products", products.deepCopy());
            var permissions = consent.putArray("openFinancePermissionsGranted").add("CREDIT_CARDS_ALL");
            if (hasBankAccount) permissions.add("ACCOUNTS_ALL");

            var itemResponse = new Exchange("/items/" + item, itemBody);
            var consentResponse = new Exchange("/consents?itemId=" + item, page(List.of(consent)));
            expected.add(new Exchange("/auth", JSON.createObjectNode().put("apiKey", API_KEY)));
            expected.add(itemResponse);
            expected.add(consentResponse);
            if (expired) return;

            expected.add(new Exchange("/accounts?itemId=" + item, page(bank.accounts().stream().map(account ->
                    JSON.createObjectNode().put("id", fixtureId(account.id())).put("itemId", item)
                            .put("type", account.card() ? "CREDIT" : "BANK")
                            .put("subtype", account.card() ? "CREDIT_CARD" : "CHECKING_ACCOUNT").put("currencyCode", "BRL"))
                    .toList())));
            for (Account account : bank.accounts()) {
                String from = day.minusDays(29).toString();
                String accountId = fixtureId(account.id());
                String transactionPath = "/v2/transactions?accountId=" + accountId + "&dateFrom=" + from + "&dateTo=" + day;
                var body = JSON.createObjectNode().putNull("next");
                var rows = body.putArray("results");
                for (Movement movement : account.movements()) {
                    rows.addObject().put("id", fixtureId(movement.id())).put("accountId", accountId)
                            .put("date", refreshed ? day.toString() : from).put("description", movement.description())
                            .put("type", movement.type()).put("status", movement.status()).put("currencyCode", "BRL")
                            .put("amount", new BigDecimal(movement.amount()));
                }
                expected.add(new Exchange(transactionPath, body));
            }
            expected.add(itemResponse);
            expected.add(consentResponse);
        }

        private static ObjectNode page(List<ObjectNode> rows) {
            var page = JSON.createObjectNode().put("page", 1).put("totalPages", 1).put("total", rows.size());
            page.putArray("results").addAll(rows);
            return page;
        }

        void respond(HttpExchange request) throws IOException {
            try (request) {
                received.incrementAndGet();
                Exchange next = expected.poll();
                if (next == null || !matches(request, next.path())) {
                    unexpected.incrementAndGet();
                    request.sendResponseHeaders(400, -1);
                    return;
                }
                byte[] bytes = JSON.writeValueAsBytes(next.response());
                request.getResponseHeaders().set("Content-Type", "application/json");
                request.sendResponseHeaders(200, bytes.length);
                request.getResponseBody().write(bytes);
            }
        }

        private static boolean matches(HttpExchange request, String path) throws IOException {
            if (!path.equals(request.getRequestURI().toString())) return false;
            String apiKey = request.getRequestHeaders().getFirst("X-API-KEY");
            if ("/auth".equals(path)) {
                var credentials = JSON.createObjectNode().put("clientId", CLIENT_ID).put("clientSecret", CLIENT_SECRET);
                return "POST".equals(request.getRequestMethod()) && apiKey == null
                        && credentials.equals(JSON.readTree(request.getRequestBody()));
            }
            return "GET".equals(request.getRequestMethod()) && API_KEY.equals(apiKey);
        }

        void assertTraffic(int count) {
            assertEquals(0, unexpected.get(), "Unexpected provider method, path or credentials");
            assertEquals(count, received.get(), "Provider traffic");
            assertTrue(expected.isEmpty(), "Expected provider requests were not completed");
        }
    }

    private static final class TestClock extends Clock {
        private Instant now = START;

        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return Clock.fixed(now, zone); }
        @Override public Instant instant() { return now; }
    }

    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    static class WebConfig {
        @Bean JdbcTemplate ledgerJdbc() {
            var jdbc = mock(JdbcTemplate.class);
            when(jdbc.queryForObject(anyString(), eq(Boolean.class), eq(OWNER), eq(CONTEXT))).thenReturn(true);
            return jdbc;
        }

        @Bean PassportController passport(Environment environment, Clock clock, PassportClient client) {
            var history = mock(PassportImportHistory.class);
            when(history.compare(eq(OWNER), anyList())).thenReturn(Map.of());
            return new PassportController(PassportController.configuration(environment), clock, client::fetch, history);
        }
    }
}
