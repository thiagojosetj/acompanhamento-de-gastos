package br.com.acompanhamento.integration.pluggy;

import br.com.acompanhamento.integration.consent.ConsentReadPolicy;
import br.com.acompanhamento.integration.consent.ConsentReadPolicy.Evidence;
import java.time.Clock;
import java.util.UUID;

/** Experimental composition of supplied synthetic evidence; it does not establish real ownership or consent. */
final class SyntheticPersonalAuthorization {
    private SyntheticPersonalAuthorization() { }

    static MeuPluggySyntheticClient.Snapshot read(MeuPluggySyntheticClient client, Clock clock,
            UUID actor, UUID source, UUID boundOwner, UUID boundSource, UUID boundItem,
            Evidence local, Evidence provider, Evidence bank) {
        if (actor == null) throw new SyntheticLoopbackFlow.FlowException();
        SyntheticLoopbackFlow.authorize(actor.toString());
        if (client == null || clock == null || source == null || boundItem == null
                || !actor.equals(boundOwner) || !source.equals(boundSource)
                || !ConsentReadPolicy.permits(actor, source, local, provider, bank, clock.instant())) {
            throw new SyntheticLoopbackFlow.FlowException();
        }
        Runnable check = () -> {
            SyntheticLoopbackFlow.authorize(actor.toString());
            if (!ConsentReadPolicy.permits(actor, source, local, provider, bank, clock.instant())) {
                throw new SyntheticLoopbackFlow.FlowException();
            }
        };
        var snapshot = client.fetch(boundItem, "synthetic-id", "synthetic-secret", check);
        check.run();
        return snapshot;
    }
}
