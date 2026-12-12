package br.com.acompanhamento.integration.pluggy;

import static org.junit.jupiter.api.Assertions.*;

import br.com.acompanhamento.integration.consent.ConsentReadPolicy.Evidence;
import br.com.acompanhamento.integration.consent.ConsentReadPolicy.Layer;
import br.com.acompanhamento.integration.consent.ConsentReadPolicy.State;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

class SyntheticPersonalAuthorizationTest {
    private static final UUID OWNER = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID SOURCE = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID ITEM = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID OTHER = UUID.fromString("44444444-4444-4444-4444-444444444444");
    private static final Instant NOW = Instant.parse("2026-12-08T12:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private final AtomicInteger calls = new AtomicInteger();
    private HttpServer server;
    private MeuPluggySyntheticClient client;

    @BeforeEach void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            calls.incrementAndGet();
            String path = exchange.getRequestURI().getPath();
            String body = path.equals("/auth") ? "{\"apiKey\":\"synthetic-token\"}"
                    : path.equals("/items/" + ITEM) ? "{\"id\":\"" + ITEM
                    + "\",\"status\":\"UPDATED\",\"executionStatus\":\"SUCCESS\","
                    + "\"lastUpdatedAt\":\"2026-12-08T11:00:00Z\",\"consentExpiresAt\":\"2026-12-09T12:00:00Z\"}"
                    : "{\"page\":1,\"totalPages\":0,\"total\":0,\"results\":[]}";
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        client = MeuPluggySyntheticClient.forLoopbackTest(
                URI.create("http://127.0.0.1:" + server.getAddress().getPort()), Duration.ofSeconds(2), CLOCK);
        authenticate(OWNER);
    }

    @AfterEach void stop() { SecurityContextHolder.clearContext(); server.stop(0); }
    private static void authenticate(UUID actor) {
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(actor.toString(), "", java.util.List.of()));
    }
    private static Evidence active(Layer layer) {
        return new Evidence(layer, OWNER, SOURCE, State.ACTIVE, NOW.minusSeconds(1), NOW.plusSeconds(60));
    }
    private MeuPluggySyntheticClient.Snapshot read(UUID owner, UUID source, UUID item,
                                                   Evidence local, Evidence provider, Evidence bank) {
        return SyntheticPersonalAuthorization.read(client, CLOCK, OWNER, SOURCE,
                owner, source, item, local, provider, bank);
    }

    @Test void permitsOnlyMatchingAuthenticatedOwnerAndThreeActiveLayers() {
        var result = read(OWNER, SOURCE, ITEM, active(Layer.LOCAL), active(Layer.PROVIDER), active(Layer.BANK));
        assertTrue(result.accounts().isEmpty());
        assertFalse(result.complete());
        assertEquals(3, calls.get());
    }

    @Test void missingRevokedExpiredOrMismatchedEvidenceStopsBeforeHttp() {
        Evidence local = active(Layer.LOCAL), provider = active(Layer.PROVIDER), bank = active(Layer.BANK);
        assertThrows(RuntimeException.class, () -> read(OWNER, SOURCE, ITEM, null, provider, bank));
        assertThrows(RuntimeException.class, () -> read(OWNER, SOURCE, ITEM, local, null, bank));
        assertThrows(RuntimeException.class, () -> read(OWNER, SOURCE, ITEM, local, provider, null));
        assertThrows(RuntimeException.class, () -> read(OWNER, SOURCE, ITEM, local,
                new Evidence(Layer.PROVIDER, OWNER, SOURCE, State.REVOKED, NOW.minusSeconds(1), NOW.plusSeconds(60)), bank));
        assertThrows(RuntimeException.class, () -> read(OWNER, SOURCE, ITEM, local, provider,
                new Evidence(Layer.BANK, OWNER, SOURCE, State.ACTIVE, NOW.minusSeconds(1), NOW)));
        assertThrows(RuntimeException.class, () -> read(OWNER, SOURCE, ITEM, local, provider,
                new Evidence(Layer.BANK, OTHER, SOURCE, State.ACTIVE, NOW.minusSeconds(1), NOW.plusSeconds(60))));
        assertEquals(0, calls.get());
    }

    @Test void wrongPrincipalOrBindingStopsBeforeHttp() {
        Evidence local = active(Layer.LOCAL), provider = active(Layer.PROVIDER), bank = active(Layer.BANK);
        assertThrows(RuntimeException.class, () -> read(OTHER, SOURCE, ITEM, local, provider, bank));
        assertThrows(RuntimeException.class, () -> read(OWNER, OTHER, ITEM, local, provider, bank));
        assertThrows(RuntimeException.class, () -> read(OWNER, SOURCE, null, local, provider, bank));
        authenticate(OTHER);
        assertThrows(RuntimeException.class, () -> read(OWNER, SOURCE, ITEM, local, provider, bank));
        SecurityContextHolder.clearContext();
        assertThrows(RuntimeException.class, () -> read(OWNER, SOURCE, ITEM, local, provider, bank));
        assertEquals(0, calls.get());
    }

    @Test void refusesSuppliedEvidenceThatExpiresAsTheLastRequestCompletes() {
        Clock expiring = new Clock() {
            @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
            @Override public Clock withZone(java.time.ZoneId zone) { return this; }
            @Override public Instant instant() { return calls.get() < 3 ? NOW : NOW.plusSeconds(60); }
        };
        assertThrows(SyntheticLoopbackFlow.FlowException.class, () -> SyntheticPersonalAuthorization.read(
                client, expiring, OWNER, SOURCE, OWNER, SOURCE, ITEM,
                active(Layer.LOCAL), active(Layer.PROVIDER), active(Layer.BANK)));
        assertEquals(3, calls.get());
    }

    @Test void refusesToReturnDataIfSuppliedEvidenceExpiresDuringRead() {
        Clock advancing = new Clock() {
            private int checks;
            @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
            @Override public Clock withZone(java.time.ZoneId zone) { return this; }
            @Override public Instant instant() { return checks++ == 0 ? NOW : NOW.plusSeconds(60); }
        };
        assertThrows(SyntheticLoopbackFlow.FlowException.class, () -> SyntheticPersonalAuthorization.read(
                client, advancing, OWNER, SOURCE, OWNER, SOURCE, ITEM,
                active(Layer.LOCAL), active(Layer.PROVIDER), active(Layer.BANK)));
        assertEquals(0, calls.get());
    }
}
