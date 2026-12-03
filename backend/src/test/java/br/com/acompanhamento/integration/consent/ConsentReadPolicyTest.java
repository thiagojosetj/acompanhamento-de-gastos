package br.com.acompanhamento.integration.consent;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ConsentReadPolicyTest {
    private static final UUID OWNER = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID SOURCE = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID OTHER = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final Instant NOW = Instant.parse("2026-12-02T12:00:00Z");
    private static final Instant START = NOW.minusSeconds(60);
    private static final Instant END = NOW.plusSeconds(60);

    private ConsentReadPolicy.Evidence evidence(ConsentReadPolicy.Layer layer, UUID owner, UUID source, ConsentReadPolicy.State state,
                                                 Instant start, Instant end) {
        return new ConsentReadPolicy.Evidence(layer, owner, source, state, start, end);
    }

    private ConsentReadPolicy.Evidence local() {
        return evidence(ConsentReadPolicy.Layer.LOCAL, OWNER, SOURCE, ConsentReadPolicy.State.ACTIVE, START, END);
    }

    private ConsentReadPolicy.Evidence provider() {
        return evidence(ConsentReadPolicy.Layer.PROVIDER, OWNER, SOURCE, ConsentReadPolicy.State.ACTIVE, START, END);
    }

    private ConsentReadPolicy.Evidence bank() {
        return evidence(ConsentReadPolicy.Layer.BANK, OWNER, SOURCE, ConsentReadPolicy.State.ACTIVE, START, END);
    }

    @Test
    void permitsOnlyWhenBothLayersAreActiveAndBoundToActorAndSource() {
        assertTrue(ConsentReadPolicy.permits(OWNER, SOURCE, local(), provider(), bank(), NOW));
        assertFalse(ConsentReadPolicy.permits(OTHER, SOURCE, local(), provider(), bank(), NOW));
        assertFalse(ConsentReadPolicy.permits(OWNER, OTHER, local(), provider(), bank(), NOW));
        assertFalse(ConsentReadPolicy.permits(OWNER, SOURCE, evidence(ConsentReadPolicy.Layer.LOCAL, OTHER, SOURCE, ConsentReadPolicy.State.ACTIVE, START, END), provider(), bank(), NOW));
        assertFalse(ConsentReadPolicy.permits(OWNER, SOURCE, local(), evidence(ConsentReadPolicy.Layer.PROVIDER, OWNER, OTHER, ConsentReadPolicy.State.ACTIVE, START, END), bank(), NOW));
    }

    @Test
    void deniesRevokedPendingUnknownOrMissingEvidenceInEitherLayer() {
        for (var state : new ConsentReadPolicy.State[]{ConsentReadPolicy.State.REVOKED, ConsentReadPolicy.State.PENDING, ConsentReadPolicy.State.UNKNOWN}) {
            var denied = evidence(ConsentReadPolicy.Layer.LOCAL, OWNER, SOURCE, state, START, END);
            assertFalse(ConsentReadPolicy.permits(OWNER, SOURCE, denied, provider(), bank(), NOW));
            assertFalse(ConsentReadPolicy.permits(OWNER, SOURCE, local(), evidence(ConsentReadPolicy.Layer.PROVIDER, OWNER, SOURCE, state, START, END), bank(), NOW));
            assertFalse(ConsentReadPolicy.permits(OWNER, SOURCE, local(), provider(), evidence(ConsentReadPolicy.Layer.BANK, OWNER, SOURCE, state, START, END), NOW));
        }
        assertFalse(ConsentReadPolicy.permits(OWNER, SOURCE, local(), local(), bank(), NOW));
        assertFalse(ConsentReadPolicy.permits(OWNER, SOURCE, provider(), local(), bank(), NOW));
        assertFalse(ConsentReadPolicy.permits(OWNER, SOURCE, local(), provider(), null, NOW));
        assertFalse(ConsentReadPolicy.permits(OWNER, SOURCE, local(), provider(), evidence(ConsentReadPolicy.Layer.BANK, OWNER, SOURCE, ConsentReadPolicy.State.REVOKED, START, END), NOW));
        assertFalse(ConsentReadPolicy.permits(OWNER, SOURCE, local(), provider(), provider(), NOW));
        assertFalse(ConsentReadPolicy.permits(OWNER, SOURCE, null, provider(), bank(), NOW));
        assertFalse(ConsentReadPolicy.permits(OWNER, SOURCE, local(), null, bank(), NOW));
        assertFalse(ConsentReadPolicy.permits(null, SOURCE, local(), provider(), bank(), NOW));
        assertFalse(ConsentReadPolicy.permits(OWNER, null, local(), provider(), bank(), NOW));
        assertFalse(ConsentReadPolicy.permits(OWNER, SOURCE, local(), provider(), bank(), null));
    }

    @Test
    void treatsStartAsInclusiveAndExpiryAsExclusiveAndRejectsUnknownTimes() {
        assertTrue(ConsentReadPolicy.permits(OWNER, SOURCE, local(), provider(), bank(), START));
        assertFalse(ConsentReadPolicy.permits(OWNER, SOURCE, local(), provider(), bank(), END));
        assertFalse(ConsentReadPolicy.permits(OWNER, SOURCE, local(), provider(), bank(), START.minusNanos(1)));
        assertFalse(ConsentReadPolicy.permits(OWNER, SOURCE, evidence(ConsentReadPolicy.Layer.LOCAL, OWNER, SOURCE, ConsentReadPolicy.State.ACTIVE, null, END), provider(), bank(), NOW));
        assertFalse(ConsentReadPolicy.permits(OWNER, SOURCE, local(), evidence(ConsentReadPolicy.Layer.PROVIDER, OWNER, SOURCE, ConsentReadPolicy.State.ACTIVE, START, null), bank(), NOW));
        assertFalse(ConsentReadPolicy.permits(OWNER, SOURCE, local(), evidence(ConsentReadPolicy.Layer.PROVIDER, OWNER, SOURCE, ConsentReadPolicy.State.ACTIVE, END, START), bank(), NOW));
    }

    @Test
    void redactsEvidenceInStringRepresentations() {
        assertFalse(local().toString().contains(OWNER.toString()));
        assertFalse(local().toString().contains(SOURCE.toString()));
    }
}
