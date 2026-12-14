package br.com.acompanhamento.integration.pluggy;

import br.com.acompanhamento.ledger.CredentialVaultRepository;
import br.com.acompanhamento.ledger.IdempotentCaptureRepository;
import br.com.acompanhamento.ledger.LocalConsentRepository;
import br.com.acompanhamento.ledger.SyntheticBatchService;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.UUID;
import javax.crypto.SecretKey;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Local test composition only; neither provider ownership nor real consent is established. */
@Service
@Profile("synthetic-integration & !remote")
public class SyntheticLoopbackFlow {
    private final JdbcTemplate jdbc;
    private final LocalConsentRepository consent;
    private final CredentialVaultRepository vault;
    private final SyntheticBoundBatch batches;
    private final SyntheticBindings bindings;

    public SyntheticLoopbackFlow(JdbcTemplate jdbc, LocalConsentRepository consent,
                                 CredentialVaultRepository vault, SyntheticBoundBatch batches, SyntheticBindings bindings) {
        this.jdbc = jdbc;
        this.consent = consent;
        this.vault = vault;
        this.batches = batches;
        this.bindings = bindings;
    }

    @Transactional
    public boolean bind(String owner, UUID source, long revision, UUID item) {
        authorize(owner);
        if (item == null || !consent.lockForBatch(owner, source, revision)) throw new FlowException();
        jdbc.update("INSERT INTO synthetic_source_bindings (owner_id, source_id, item_id) VALUES (?, ?, ?) ON CONFLICT DO NOTHING",
                owner, source, item);
        boolean matches = !jdbc.query("SELECT item_id FROM synthetic_source_bindings WHERE owner_id = ? AND source_id = ? AND item_id = ?",
                (rs, row) -> rs.getObject(1, UUID.class), owner, source, item).isEmpty();
        if (!consent.lockForBatch(owner, source, revision)) throw new FlowException();
        return matches;
    }

    @SuppressWarnings("PMD.AvoidUsingHardCodedIP") // This flow must never resolve an arbitrary host.
    public SyntheticBatchService.Result read(String owner, UUID source, long revision, int keyVersion,
                                             SecretKey key, URI endpoint, String clientId) {
        authorize(owner);
        if (TransactionSynchronizationManager.isActualTransactionActive()) throw new FlowException();
        if (endpoint == null || !"127.0.0.1".equals(endpoint.getHost())) throw new FlowException();
        var client = PluggySandboxClient.forLoopbackTest(endpoint);
        var binding = bindings.readable(owner, source);
        var revisions = jdbc.query("SELECT revision FROM credential_envelopes WHERE owner_id = ? AND source_id = ? "
                + "AND key_version = ? AND disabled_at IS NULL", (rs, row) -> rs.getLong(1), owner, source, keyVersion);
        if (revisions.size() != 1) throw new FlowException();
        byte[] secret = vault.load(owner, source, revision, keyVersion, key).orElseThrow(FlowException::new);
        try {
            var snapshot = client.fetch(binding.item(), clientId, new String(secret, StandardCharsets.UTF_8),
                    () -> batches.requireCurrent(owner, source, revision, binding, keyVersion, revisions.getFirst()));
            var records = snapshot.accounts().stream().flatMap(account -> account.transactions().stream().map(movement ->
                    new IdempotentCaptureRepository.Data(account.id().toString(), movement.id().toString(),
                            movement.amountMinor().orElse(null), movement.currency().orElse(null), null,
                            IdempotentCaptureRepository.State.UNKNOWN))).toList();
            return batches.store(owner, source, revision, binding, keyVersion, revisions.getFirst(), records);
        } finally {
            Arrays.fill(secret, (byte) 0);
        }
    }

    static void authorize(String owner) {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || authentication instanceof AnonymousAuthenticationToken
                || owner == null || owner.isBlank() || !owner.equals(authentication.getName())) throw new FlowException();
    }

    public static final class FlowException extends RuntimeException {
        private static final long serialVersionUID = 1L;
        FlowException() { super("Synthetic flow unavailable"); }
    }
}
