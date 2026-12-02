package br.com.acompanhamento.integration.consent;

import java.time.Instant;
import java.util.UUID;

/** A preliminary decision over supplied evidence, not an identity or consent repository. */
public final class ConsentReadPolicy {
    private ConsentReadPolicy() { }

    public enum Layer { LOCAL, PROVIDER, BANK }

    public enum State { ACTIVE, REVOKED, PENDING, UNKNOWN }

    public record Evidence(Layer layer, UUID ownerId, UUID sourceId, State state, Instant validFrom, Instant expiresAt) {
        @Override public String toString() { return "Evidence[redacted]"; }
    }

    public static boolean permits(UUID actorId, UUID sourceId, Evidence local, Evidence provider, Evidence bank, Instant now) {
        return actorId != null && sourceId != null && now != null
                && activeFor(local, Layer.LOCAL, actorId, sourceId, now)
                && activeFor(provider, Layer.PROVIDER, actorId, sourceId, now)
                && activeFor(bank, Layer.BANK, actorId, sourceId, now);
    }

    private static boolean activeFor(Evidence evidence, Layer layer, UUID actorId, UUID sourceId, Instant now) {
        return evidence != null && evidence.layer() == layer && actorId.equals(evidence.ownerId()) && sourceId.equals(evidence.sourceId())
                && evidence.state() == State.ACTIVE && evidence.validFrom() != null && evidence.expiresAt() != null
                && !now.isBefore(evidence.validFrom()) && now.isBefore(evidence.expiresAt());
    }
}
