package br.com.acompanhamento.integration.pluggy;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import br.com.acompanhamento.security.SecurityConfig;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Bean;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.core.env.MapPropertySource;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

class PassportControllerTest {
    private static final String OWNER = "clara-local";
    private static final String BTG = "00000000-0000-4000-8000-000000000001";
    private static final String RICO = "00000000-0000-4000-8000-000000000002";
    private static final String HEADER = "X-Ledger-Context";
    private static final String TOKEN = "00000000-0000-4000-8000-000000000099";
    private static final String STATUS = "/api/passport/status";
    private static final String READ = "/api/passport/read";
    private static final String REVOKE = "/api/passport/revoke";
    private static final Instant START = Instant.parse("2026-03-01T12:00:00Z");
    private static final UsernamePasswordAuthenticationToken USER =
            UsernamePasswordAuthenticationToken.authenticated(OWNER, null, List.of());
    private final TestClock clock = new TestClock();
    private final PassportImportHistory history = mock(PassportImportHistory.class);
    private final MockHttpServletRequest request = request();

    private static MockEnvironment environment() {
        return new MockEnvironment().withProperty("APP_USERNAME", OWNER).withProperty("server.address", "127.0.0.1")
                .withProperty("CLARA_PASSPORT_ENABLED", "true").withProperty("CLARA_PASSPORT_CLIENT_ID", "test-client")
                .withProperty("CLARA_PASSPORT_CLIENT_SECRET", "test-only").withProperty("CLARA_PASSPORT_BTG", BTG)
                .withProperty("CLARA_PASSPORT_RICO", RICO);
    }

    private static MockHttpServletRequest request() {
        var result = new MockHttpServletRequest();
        result.setSession(new MockHttpSession());
        result.addHeader(HEADER, TOKEN);
        return result;
    }

    private PassportController controller(PassportController.Reader reader) {
        return new PassportController(PassportController.configuration(environment()), clock, reader, history);
    }

    private static PassportClient.Snapshot snapshot(List<PassportClient.Account> accounts) {
        return new PassportClient.Snapshot(START.minusSeconds(3600), LocalDate.parse("2026-01-31"),
                LocalDate.parse("2026-03-01"), accounts);
    }

    private static void rejects(int status, Runnable invoke) {
        assertEquals(status, assertThrows(ResponseStatusException.class, invoke::run).getStatusCode().value());
    }

    @Test
    void onlyExplicitLocalOwnerWithUnambiguousSourcesCanEnable() {
        assertNull(PassportController.configuration(new MockEnvironment()));
        Map.of("APP_USERNAME", "other", "server.address", "0.0.0.0", "CLARA_PASSPORT_ENABLED", "false",
                "CLARA_PASSPORT_CLIENT_ID", "", "CLARA_PASSPORT_CLIENT_SECRET", "x\ny",
                "CLARA_PASSPORT_XP", RICO, "CLARA_PASSPORT_BTG", "1-1-1-1-1", "CLARA_SANDBOX_ENABLED", "true")
                .forEach((key, value) -> assertNull(PassportController.configuration(environment().withProperty(key, value))));
        assertNull(PassportController.configuration(environment().withProperty("CLARA_PASSPORT_BTG", "")
                .withProperty("CLARA_PASSPORT_RICO", "")));
        var remote = environment();
        remote.setActiveProfiles("remote");
        assertNull(PassportController.configuration(remote));
        var grant = PassportController.configuration(environment().withProperty("CLARA_PASSPORT_XP", TOKEN));
        assertEquals(UUID.fromString(TOKEN), grant.sources().get("xp"));
        assertEquals("Grant[redacted]", grant.toString());
    }

    @Test
    void separatesFailuresWithoutCachingOrForwardingProviderErrors() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        var controller = controller((bank, item, client, secret, check) -> {
            calls.incrementAndGet();
            assertEquals("test-client", client);
            assertEquals("test-only", secret);
            assertEquals("btg".equals(bank) ? BTG : RICO, item.toString());
            check.run();
            if ("btg".equals(bank)) throw new IllegalArgumentException("sensitive");
            return snapshot(List.of(new PassportClient.Account("synthetic", true, List.of(), 2)));
        });
        var status = controller.status(USER, request).getBody();
        assertEquals(List.of("btg", "rico"), status.sources());
        assertEquals(START.plusSeconds(7200).toString(), status.expiresAt());
        var response = controller.read(USER, request);
        var report = response.getBody();
        assertEquals("no-store", response.getHeaders().getCacheControl());
        assertEquals(START.toString(), report.checkedAt());
        assertEquals(status.expiresAt(), report.expiresAt());
        assertEquals("UNAVAILABLE", report.sources().getFirst().state());
        assertTrue(report.sources().getFirst().accounts().isEmpty());
        assertNull(report.sources().getFirst().updatedAt());
        assertNull(report.sources().getFirst().from());
        assertNull(report.sources().getFirst().to());
        assertEquals("OK", report.sources().getLast().state());
        assertEquals(START.minusSeconds(3600).toString(), report.sources().getLast().updatedAt());
        assertEquals("2026-01-31", report.sources().getLast().from());
        assertEquals("2026-03-01", report.sources().getLast().to());
        assertEquals(2, report.sources().getLast().accounts().getFirst().pending());
        var mapper = new ObjectMapper();
        var json = mapper.readTree(mapper.writeValueAsString(report)).get("sources");
        for (String field : List.of("updatedAt", "from", "to")) {
            assertTrue(json.get(0).has(field) && json.get(0).get(field).isNull());
            assertTrue(json.get(1).get(field).isTextual());
        }
        assertFalse(report.toString().contains("synthetic"));
        clock.now = START.plusSeconds(59);
        rejects(409, () -> controller.read(USER, request()));
        clock.now = START.plusSeconds(60);
        controller.read(USER, request());
        assertEquals(4, calls.get());
    }

    @Test
    void addsOwnerScopedHistoryWithoutHidingMovementsAndKeepsSourceAvailableOnDatabaseFailure() throws Exception {
        var movement = new PassportClient.Movement("synthetic-id", "2026-02-10", "Synthetic", "-100", "DEBIT");
        var account = new PassportClient.Account("synthetic-account", false, List.of(movement), 1);
        var snapshot = snapshot(List.of(account));
        when(history.compare(OWNER, snapshot.accounts()))
                .thenReturn(Map.of(movement.id(), PassportImportHistory.State.IMPORTED))
                .thenThrow(new DataAccessResourceFailureException("synthetic failure"));
        var controller = controller((bank, item, client, secret, check) -> snapshot);
        var report = controller.read(USER, request).getBody();
        assertEquals(List.of("OK", "OK"), report.sources().stream().map(PassportController.Source::state).toList());
        assertEquals(1, report.sources().getFirst().accounts().getFirst().pending());
        var mapper = new ObjectMapper();
        var sources = mapper.readTree(mapper.writeValueAsString(report)).get("sources");
        for (int i = 0; i < 2; i++) {
            var row = sources.get(i).get("accounts").get(0).get("movements").get(0);
            assertEquals(movement.id(), row.get("id").textValue());
            assertEquals(movement.amountMinor(), row.get("amountMinor").textValue());
            assertEquals(i == 0 ? "IMPORTED" : "UNKNOWN", row.get("history").textValue());
            assertEquals(6, row.size());
        }
        verify(history, times(2)).compare(OWNER, snapshot.accounts());
    }

    @Test
    void discardsHistoryIfRevokedDuringComparison() {
        var movement = new PassportClient.Movement("synthetic-id", "2026-02-10", "Synthetic", "-100", "DEBIT");
        var account = new PassportClient.Account("synthetic-account", false, List.of(movement), 0);
        var snapshot = snapshot(List.of(account));
        var controller = controller((bank, item, client, secret, check) -> snapshot);
        when(history.compare(OWNER, snapshot.accounts())).thenAnswer(call -> {
            assertEquals(204, controller.revoke(USER, request()).getStatusCode().value());
            return Map.of(movement.id(), PassportImportHistory.State.IMPORTED);
        });
        rejects(410, () -> controller.read(USER, request));
        verify(history).compare(OWNER, snapshot.accounts());
    }

    @Test
    void deniesWrongPrincipalNonLocalRequestsStaleContextsAndSuppliedParameters() {
        var controller = controller((a, b, c, d, e) -> fail());
        rejects(403, () -> controller.status(null, request));
        rejects(403, () -> controller.read(UsernamePasswordAuthenticationToken.unauthenticated(OWNER, null), request));
        rejects(403, () -> controller.revoke(UsernamePasswordAuthenticationToken.authenticated("other", null, List.of()), request));
        rejects(403, () -> controller.read(USER, new MockHttpServletRequest()));
        request.setRemoteAddr("192.0.2.1");
        rejects(403, () -> controller.status(USER, request));
        request.setRemoteAddr("127.0.0.1");
        request.setLocalAddr("192.0.2.1");
        rejects(403, () -> controller.read(USER, request));
        request.setLocalAddr("127.0.0.1");
        request.setQueryString("bank=btg");
        rejects(400, () -> controller.read(USER, request));
        request.setQueryString(null);
        request.setContent(new byte[]{1});
        rejects(400, () -> controller.read(USER, request));
        request.setContent(null);
        request.addHeader("Transfer-Encoding", "chunked");
        rejects(400, () -> controller.read(USER, request));
        request.removeHeader("Transfer-Encoding");
        request.addHeader(HEADER, TOKEN);
        rejects(412, () -> controller.revoke(USER, request));
        request.removeHeader(HEADER);
        rejects(412, () -> controller.read(USER, request));
        request.addHeader(HEADER, "invalid");
        rejects(412, () -> controller.read(USER, request));
    }

    @Test
    void expiryAndClockRollbackCloseGrantPermanently() {
        for (long second : List.of(-1L, 7200L)) {
            clock.now = START;
            var controller = controller((a, b, c, d, e) -> fail());
            clock.now = START.plusSeconds(7199);
            assertTrue(controller.status(USER, request).getBody().active());
            clock.now = START.plusSeconds(second);
            rejects(410, () -> controller.read(USER, request));
            clock.now = START;
            assertFalse(controller.status(USER, request).getBody().active());
        }
    }

    @Test
    void rejectsResultsAfterLogoutOrExpiryEvenWhenTheAdapterFails() {
        var logout = controller((a, b, c, d, check) -> {
            request.getSession().invalidate();
            throw new IllegalStateException();
        });
        rejects(401, () -> logout.read(USER, request));
        var expiry = controller((a, b, c, d, check) -> {
            clock.now = START.plusSeconds(7200);
            check.run();
            return fail();
        });
        rejects(410, () -> expiry.read(USER, request()));
    }

    @Test
    void revokeDoesNotWaitForNetworkAndDropsInFlightData() throws Exception {
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var calls = new AtomicInteger();
        var controller = controller((bank, item, client, secret, check) -> {
            calls.incrementAndGet();
            entered.countDown();
            try {
                assertTrue(release.await(8, TimeUnit.SECONDS));
            } catch (InterruptedException interrupted) {
                throw new AssertionError(interrupted);
            }
            return snapshot(List.of());
        });
        try (var pool = Executors.newSingleThreadExecutor()) {
            var read = pool.submit(() -> rejects(410, () -> controller.read(USER, request)));
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            clock.now = START.plusSeconds(61);
            rejects(409, () -> controller.read(USER, request()));
            assertEquals(204, controller.revoke(USER, request()).getStatusCode().value());
            release.countDown();
            read.get(5, TimeUnit.SECONDS);
            assertEquals(1, calls.get());
            assertTrue(controller.status(USER, request).getBody().sources().isEmpty());
            rejects(410, () -> controller.read(USER, request));
        }
    }

    @Test
    void securityChainRequiresLoginAndCsrfEvenForLocalRequests() throws Exception {
        try (var context = new AnnotationConfigWebApplicationContext()) {
            context.setServletContext(new MockServletContext());
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test", Map.of(
                    "APP_USERNAME", OWNER, "APP_PASSWORD", "synthetic-password", "CLARA_PASSPORT_ENABLED", "false")));
            context.register(WebConfig.class, SecurityConfig.class, PassportController.class);
            context.refresh();
            var mvc = MockMvcBuilders.webAppContextSetup(context).apply(SecurityMockMvcConfigurers.springSecurity()).build();
            mvc.perform(get(STATUS)).andExpect(status().isUnauthorized());
            var login = mvc.perform(post("/login").with(csrf()).param("username", OWNER).param("password", "synthetic-password"))
                    .andExpect(status().isNoContent()).andReturn();
            var session = (MockHttpSession) login.getRequest().getSession(false);
            mvc.perform(get(STATUS).session(session)).andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false));
            for (String url : List.of(READ, REVOKE)) {
                mvc.perform(post(url).session(session).header(HEADER, TOKEN)).andExpect(status().isForbidden());
            }
            mvc.perform(post(READ).session(session).with(csrf()).header(HEADER, TOKEN)).andExpect(status().isGone());
            mvc.perform(post(REVOKE).session(session).with(csrf()).header(HEADER, TOKEN)).andExpect(status().isNoContent());
        }
    }

    private static final class TestClock extends Clock {
        private volatile Instant now = START;
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return Clock.fixed(now, zone); }
        @Override public Instant instant() { return now; }
    }

    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    static class WebConfig {
        @Bean PassportImportHistory history() { return mock(PassportImportHistory.class); }
    }
}
