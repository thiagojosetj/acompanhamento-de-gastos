package br.com.acompanhamento.integration.pluggy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.acompanhamento.security.SecurityConfig;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.MapPropertySource;
import org.springframework.http.HttpStatus;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.Authentication;
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

class SandboxQueryControllerTest {
    private static final Instant NOW = Instant.parse("2026-06-30T12:00:00Z");
    private static final String OWNER = "synthetic";
    private static final String CONTEXT = "00000000-0000-4000-8000-000000000020";
    private static final Authentication USER = UsernamePasswordAuthenticationToken.authenticated(OWNER, null, List.of());
    private static final Authentication OTHER = UsernamePasswordAuthenticationToken.authenticated("other", null, List.of());

    @Test
    void disabledByDefaultAndRemoteOrIncompleteConfigurationCannotQuery() {
        var environment = new MockEnvironment();
        var disabled = new SandboxQueryController(environment, "false", OWNER, "", "", "");
        var request = request(new MockHttpSession());
        assertFalse(disabled.status(USER, request).getBody().available());
        assertStatus(HttpStatus.FORBIDDEN, () -> disabled.consent(USER, request));
        assertStatus(HttpStatus.FORBIDDEN, () -> disabled.query(USER, request));
        var incomplete = new SandboxQueryController(environment, "true", OWNER, "", "name", "placeholder");
        assertFalse(incomplete.status(USER, request).getBody().available());
        environment.setActiveProfiles("sandbox-demo", "remote");
        var remote = new SandboxQueryController(environment, "true", OWNER, "", "", "");
        assertFalse(remote.status(USER, request).getBody().available());
    }

    @Test
    void consentIsOwnerAndSessionBoundAndExpiresAtExactBoundary() {
        var clock = new MutableClock();
        var count = new AtomicInteger();
        var controller = controller(clock, beforeSend -> { beforeSend.run(); count.incrementAndGet(); return snapshot(); });
        var first = request(new MockHttpSession());
        var second = request(new MockHttpSession());
        assertStatus(HttpStatus.FORBIDDEN, () -> controller.status(OTHER, first));
        assertStatus(HttpStatus.FORBIDDEN, () -> controller.consent(OTHER, first));
        assertStatus(HttpStatus.FORBIDDEN, () -> controller.query(USER, first));
        assertNull(controller.status(USER, first).getBody().consentExpiresAt());
        assertEquals(NOW.plusSeconds(300).toString(), controller.consent(USER, first).getBody().consentExpiresAt());
        assertStatus(HttpStatus.FORBIDDEN, () -> controller.query(USER, second));
        assertStatus(HttpStatus.FORBIDDEN, () -> controller.query(OTHER, first));
        clock.now = NOW.plusSeconds(299);
        assertEquals("9223372036854775807", controller.query(USER, first).getBody().accounts().getFirst().balanceMinor());
        clock.now = NOW.plusSeconds(300);
        assertStatus(HttpStatus.FORBIDDEN, () -> controller.query(USER, first));
        assertNull(controller.status(USER, first).getBody().consentExpiresAt());
        assertEquals(1, count.get());
        controller.consent(USER, first);
        controller.revoke(USER, first);
        assertStatus(HttpStatus.FORBIDDEN, () -> controller.query(USER, first));
    }

    @Test
    void projectionUsesExactStringsAndRedactsExternalIdentitiesAndUnrecognizedText() {
        var controller = controller(new MutableClock(), guard -> snapshot());
        var request = request(new MockHttpSession());
        controller.consent(USER, request);
        var view = controller.query(USER, request).getBody();
        assertEquals("9223372036854775807", view.accounts().getFirst().balanceMinor());
        assertEquals("0", view.accounts().getFirst().movements().getFirst().amountMinor());
        assertEquals("-9223372036854775808", view.accounts().getFirst().movements().get(1).amountMinor());
        assertEquals("POSTED", view.accounts().getFirst().movements().getFirst().status());
        assertEquals("BANK", view.accounts().getFirst().type());
        assertEquals("DEBIT", view.accounts().getFirst().movements().getFirst().type());
        assertNull(view.accounts().getFirst().movements().get(1).type());
        assertNull(view.accounts().getLast().type());
        assertEquals("2026-06-12", view.accounts().getFirst().movements().getFirst().date());
        assertNull(view.accounts().getFirst().movements().get(1).date());
        assertNull(view.accounts().getFirst().movements().get(1).status());
        assertNull(view.accounts().getLast().balanceMinor());
        assertNull(view.accounts().getLast().currency());
        assertEquals("SnapshotView[redacted]", view.toString());
    }

    @Test
    void noInputIsAcceptedAndProviderErrorsNeverReturnDetails() {
        var controller = controller(new MutableClock(), guard -> { throw new IllegalArgumentException("external-secret"); });
        var request = request(new MockHttpSession());
        request.setQueryString("itemId=unexpected");
        assertStatus(HttpStatus.BAD_REQUEST, () -> controller.consent(USER, request));
        request.setQueryString(null);
        request.setContent(new byte[] {1});
        assertStatus(HttpStatus.BAD_REQUEST, () -> controller.consent(USER, request));
        request.setContent(new byte[0]);
        request.removeHeader("X-Ledger-Context");
        assertStatus(HttpStatus.PRECONDITION_FAILED, () -> controller.consent(USER, request));
        request.addHeader("X-Ledger-Context", CONTEXT);
        request.addHeader("X-Ledger-Context", CONTEXT);
        assertStatus(HttpStatus.PRECONDITION_FAILED, () -> controller.consent(USER, request));
        request.removeHeader("X-Ledger-Context");
        request.addHeader("X-Ledger-Context", CONTEXT);
        controller.consent(USER, request);
        var error = assertThrows(ResponseStatusException.class, () -> controller.query(USER, request));
        assertEquals(HttpStatus.BAD_GATEWAY, error.getStatusCode());
        assertFalse(error.getMessage().contains("external-secret"));
    }

    @Test
    void revocationRegrantAndLogoutDuringFetchDiscardResultsAndSecondReadIsBlocked() throws Exception {
        for (String mode : List.of("REVOKE", "REGRANT", "LOGOUT", "EXPIRE")) {
            var clock = new MutableClock();
            var entered = new CountDownLatch(1);
            var release = new CountDownLatch(1);
            var controller = controller(clock, beforeSend -> {
                beforeSend.run();
                entered.countDown();
                try {
                    assertTrue(release.await(5, TimeUnit.SECONDS));
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException();
                }
                return snapshot();
            });
            var session = new MockHttpSession();
            var request = request(session);
            var separate = request(new MockHttpSession());
            controller.consent(USER, request);
            controller.consent(USER, separate);
            try (var executor = Executors.newSingleThreadExecutor()) {
                var pending = executor.submit(() -> assertStatus(HttpStatus.FORBIDDEN, () -> controller.query(USER, request)));
                try {
                    assertTrue(entered.await(5, TimeUnit.SECONDS));
                    assertStatus(HttpStatus.CONFLICT, () -> controller.query(USER, separate));
                    switch (mode) {
                        case "REVOKE" -> controller.revoke(USER, request);
                        case "REGRANT" -> controller.consent(USER, request);
                        case "LOGOUT" -> session.invalidate();
                        case "EXPIRE" -> clock.now = NOW.plusSeconds(300);
                        default -> throw new AssertionError();
                    }
                } finally {
                    release.countDown();
                }
                pending.get(5, TimeUnit.SECONDS);
            }
        }
    }

    @Test
    void demoUsesRealSecuritySessionAndCsrfWithoutProviderCredentialsOrDatabase() throws Exception {
        try (var context = new AnnotationConfigWebApplicationContext()) {
            context.setServletContext(new MockServletContext());
            context.getEnvironment().setActiveProfiles("sandbox-demo");
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test", Map.of(
                    "APP_USERNAME", OWNER, "APP_PASSWORD", "synthetic-password",
                    "CLARA_SANDBOX_ENABLED", "true", "CLARA_SANDBOX_OWNER", OWNER)));
            context.register(TestWebConfiguration.class, SecurityConfig.class, SandboxQueryController.class);
            context.refresh();
            var mvc = MockMvcBuilders.webAppContextSetup(context).apply(SecurityMockMvcConfigurers.springSecurity()).build();
            mvc.perform(get("/api/sandbox/status")).andExpect(status().isUnauthorized());
            mvc.perform(post("/api/sandbox/consent").with(user(OWNER))).andExpect(status().isForbidden());
            mvc.perform(get("/api/sandbox/status").with(user("other")).header("X-Ledger-Context", CONTEXT)).andExpect(status().isForbidden());
            var login = mvc.perform(post("/login").with(csrf()).param("username", OWNER).param("password", "synthetic-password"))
                    .andExpect(status().isNoContent()).andReturn();
            var session = (MockHttpSession) login.getRequest().getSession(false);
            mvc.perform(get("/api/sandbox/status").session(session)).andExpect(status().isPreconditionFailed());
            mvc.perform(get("/api/sandbox/status").session(session).header("X-Ledger-Context", CONTEXT)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.mode").value("DEMO")).andExpect(jsonPath("$.consentExpiresAt").doesNotExist());
            mvc.perform(post("/api/sandbox/query").session(session).with(csrf()).header("X-Ledger-Context", CONTEXT)).andExpect(status().isForbidden());
            mvc.perform(post("/api/sandbox/consent").session(session).with(csrf()).header("X-Ledger-Context", CONTEXT)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.consentExpiresAt").isNotEmpty());
            mvc.perform(post("/api/sandbox/query").session(session).with(csrf()).header("X-Ledger-Context", CONTEXT)).andExpect(status().isOk())
                    .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
                    .andExpect(jsonPath("$.accounts[0].balanceMinor").value("0"))
                    .andExpect(jsonPath("$.accounts[0].type").value("BANK"))
                    .andExpect(jsonPath("$.accounts[0].id").doesNotExist())
                    .andExpect(jsonPath("$.accounts[0].movements[0].amountMinor").value("-4750"))
                    .andExpect(jsonPath("$.accounts[0].movements[0].type").value("DEBIT"))
                    .andExpect(jsonPath("$.accounts[0].movements[1].type").value("CREDIT"))
                    .andExpect(jsonPath("$.accounts[1].type").value("CREDIT"))
                    .andExpect(jsonPath("$.accounts[1].balanceMinor").doesNotExist())
                    .andExpect(jsonPath("$.accounts[1].movements[0].type").doesNotExist())
                    .andExpect(jsonPath("$.accounts[1].movements[1].type").value("DEBIT"))
                    .andExpect(jsonPath("$.accounts[1].movements[0].id").doesNotExist());
            mvc.perform(delete("/api/sandbox/consent").session(session).with(csrf()).header("X-Ledger-Context", CONTEXT)).andExpect(status().isOk());
            mvc.perform(post("/api/sandbox/query").session(session).with(csrf()).header("X-Ledger-Context", CONTEXT)).andExpect(status().isForbidden());
            mvc.perform(post("/logout").session(session).with(csrf())).andExpect(status().isNoContent());
        }
    }

    private static MockHttpServletRequest request(MockHttpSession session) {
        var request = new MockHttpServletRequest();
        request.setSession(session);
        request.addHeader("X-Ledger-Context", CONTEXT);
        return request;
    }

    private static SandboxQueryController controller(Clock clock, SandboxQueryController.Reader reader) {
        return new SandboxQueryController(OWNER, new SandboxQueryController.Configuration(SandboxQueryController.Mode.SANDBOX, reader), clock);
    }

    private static void assertStatus(HttpStatus expected, Runnable action) {
        assertEquals(expected, assertThrows(ResponseStatusException.class, action::run).getStatusCode());
    }

    private static PluggySandboxClient.Snapshot snapshot() {
        UUID id = UUID.fromString("00000000-0000-4000-8000-000000000099");
        var first = new PluggySandboxClient.Movement(id, Optional.of(0L), Optional.of("BRL"), Optional.of("2026-06-12"), Optional.of("POSTED"), Optional.of("DEBIT"));
        var second = new PluggySandboxClient.Movement(id, Optional.of(Long.MIN_VALUE), Optional.of("BRL"), Optional.of(id.toString()), Optional.of(id.toString()), Optional.of(id.toString()));
        var account = new PluggySandboxClient.Account(id, Optional.of(Long.MAX_VALUE), Optional.of("BRL"), List.of(first, second), Optional.of("BANK"));
        var unknown = new PluggySandboxClient.Account(id, Optional.empty(), Optional.of("unrecognized"), List.of(), Optional.of(id.toString()));
        return new PluggySandboxClient.Snapshot(NOW, List.of(account, unknown));
    }

    private static final class MutableClock extends Clock {
        private volatile Instant now = NOW;
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return Clock.fixed(now, zone); }
        @Override public Instant instant() { return now; }
    }

    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    static class TestWebConfiguration { }
}
