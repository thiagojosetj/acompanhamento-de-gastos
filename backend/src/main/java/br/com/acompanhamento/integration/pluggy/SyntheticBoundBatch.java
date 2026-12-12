package br.com.acompanhamento.integration.pluggy;

import br.com.acompanhamento.ledger.IdempotentCaptureRepository;
import br.com.acompanhamento.ledger.LocalConsentRepository;
import br.com.acompanhamento.ledger.SyntheticBatchService;
import java.util.List;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile("synthetic-integration & !remote")
public class SyntheticBoundBatch {
    private final JdbcTemplate jdbc;
    private final LocalConsentRepository consent;
    private final SyntheticBatchService batches;

    public SyntheticBoundBatch(JdbcTemplate jdbc, LocalConsentRepository consent, SyntheticBatchService batches) {
        this.jdbc = jdbc;
        this.consent = consent;
        this.batches = batches;
    }

    @Transactional
    public SyntheticBatchService.Result store(String owner, UUID source, long revision, UUID item,
            int keyVersion, long credentialRevision, List<IdempotentCaptureRepository.Data> records) {
        requireCurrent(owner, source, revision, item, keyVersion, credentialRevision);
        var result = batches.ingest(owner, source, revision, records);
        requireCurrent(owner, source, revision, item, keyVersion, credentialRevision);
        return result;
    }

    /** A short transaction before each request; part of the write transaction when persisting. */
    @Transactional
    void requireCurrent(String owner, UUID source, long revision, UUID item, int keyVersion, long credentialRevision) {
        SyntheticLoopbackFlow.authorize(owner);
        if (!consent.lockForBatch(owner, source, revision)) throw new SyntheticLoopbackFlow.FlowException();
        var valid = jdbc.query("SELECT c.revision FROM credential_envelopes c JOIN synthetic_source_bindings b "
                + "ON b.owner_id = c.owner_id AND b.source_id = c.source_id WHERE c.owner_id = ? AND c.source_id = ? "
                + "AND b.item_id = ? AND c.key_version = ? AND c.revision = ? AND c.disabled_at IS NULL FOR UPDATE OF b, c",
                (rs, row) -> rs.getLong(1), owner, source, item, keyVersion, credentialRevision);
        // Waiting on a binding or credential lock can consume the remaining permission interval.
        if (valid.size() != 1 || !consent.lockForBatch(owner, source, revision)) {
            throw new SyntheticLoopbackFlow.FlowException();
        }
    }
}
