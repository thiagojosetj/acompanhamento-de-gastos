package br.com.acompanhamento.integration.pluggy;

import br.com.acompanhamento.ledger.CredentialVaultRepository;
import br.com.acompanhamento.ledger.IdempotentCaptureRepository;
import br.com.acompanhamento.ledger.SyntheticBatchService;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.Arrays;
import java.util.UUID;
import javax.crypto.SecretKey;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Synthetic loopback composition; stored evidence does not establish real authorization. */
@Service
@Profile("synthetic-integration & !remote")
public class SyntheticPersonalFlow {
    private final JdbcTemplate jdbc;
    private final CredentialVaultRepository vault;
    private final SyntheticPersonalEvidence evidence;
    private final SyntheticPersonalBatch batch;

    public SyntheticPersonalFlow(JdbcTemplate jdbc, CredentialVaultRepository vault,
            SyntheticPersonalEvidence evidence, SyntheticPersonalBatch batch) {
        this.jdbc = jdbc;
        this.vault = vault;
        this.evidence = evidence;
        this.batch = batch;
    }

    public SyntheticBatchService.Result read(String owner, UUID source, long consentRevision,
            int keyVersion, SecretKey key, URI endpoint) {
        SyntheticLoopbackFlow.authorize(owner);
        if (source == null || TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new SyntheticLoopbackFlow.FlowException();
        }
        var client = MeuPluggySyntheticClient.forLoopbackTest(endpoint, Duration.ofSeconds(2), Clock.systemUTC());
        var revisions = evidence.current(owner, source);
        var items = jdbc.query("SELECT item_id FROM synthetic_source_bindings WHERE owner_id = ? AND source_id = ?",
                (rs, row) -> rs.getObject(1, UUID.class), owner, source);
        var credentials = jdbc.query("SELECT revision FROM credential_envelopes WHERE owner_id = ? AND source_id = ? "
                + "AND key_version = ? AND disabled_at IS NULL", (rs, row) -> rs.getLong(1), owner, source, keyVersion);
        if (items.size() != 1 || credentials.size() != 1) throw new SyntheticLoopbackFlow.FlowException();
        byte[] secret = vault.load(owner, source, consentRevision, keyVersion, key)
                .orElseThrow(SyntheticLoopbackFlow.FlowException::new);
        try {
            if (!Arrays.equals(secret, "synthetic-secret".getBytes(StandardCharsets.UTF_8))) {
                throw new SyntheticLoopbackFlow.FlowException();
            }
            var snapshot = client.fetch(items.getFirst(), "synthetic-id", "synthetic-secret",
                    () -> batch.requireCurrent(owner, source, consentRevision, items.getFirst(),
                            keyVersion, credentials.getFirst(), revisions));
            var records = snapshot.accounts().stream().flatMap(account -> account.transactions().stream().map(movement ->
                    new IdempotentCaptureRepository.Data(account.id().toString(), movement.id().toString(),
                            movement.amountMinor().orElse(null), movement.currency().orElse(null), null,
                            IdempotentCaptureRepository.State.UNKNOWN))).toList();
            return batch.store(owner, source, consentRevision, items.getFirst(), keyVersion, credentials.getFirst(), revisions,
                    snapshot.consentExpiresAt(), records);
        } finally {
            Arrays.fill(secret, (byte) 0);
        }
    }
}
