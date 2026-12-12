package br.com.acompanhamento.integration.pluggy;

import br.com.acompanhamento.ledger.IdempotentCaptureRepository;
import br.com.acompanhamento.ledger.SyntheticBatchService;
import java.util.List;
import java.util.UUID;
import java.time.Instant;
import java.sql.Timestamp;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile("synthetic-integration & !remote")
public class SyntheticPersonalBatch {
    private final SyntheticPersonalEvidence evidence;
    private final SyntheticBoundBatch bound;
    private final JdbcTemplate jdbc;

    public SyntheticPersonalBatch(SyntheticPersonalEvidence evidence, SyntheticBoundBatch bound, JdbcTemplate jdbc) {
        this.evidence = evidence;
        this.bound = bound;
        this.jdbc = jdbc;
    }

    @Transactional
    void requireCurrent(String owner, UUID source, long consentRevision, UUID item,
            int keyVersion, long credentialRevision, SyntheticPersonalEvidence.Revisions revisions) {
        bound.requireCurrent(owner, source, consentRevision, item, keyVersion, credentialRevision);
        evidence.requireCurrent(owner, source, consentRevision, revisions);
    }

    private void checkExpiry(Instant itemExpiry) {
        if (itemExpiry == null || !Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT ? > clock_timestamp()", Boolean.class, Timestamp.from(itemExpiry)))) {
            throw new SyntheticLoopbackFlow.FlowException();
        }
    }

    @Transactional
    public SyntheticBatchService.Result store(String owner, UUID source, long consentRevision, UUID item,
            int keyVersion, long credentialRevision, SyntheticPersonalEvidence.Revisions revisions, Instant itemExpiry,
            List<IdempotentCaptureRepository.Data> records) {
        SyntheticLoopbackFlow.authorize(owner);
        evidence.requireCurrent(owner, source, consentRevision, revisions);
        checkExpiry(itemExpiry);
        var result = bound.store(owner, source, consentRevision, item, keyVersion, credentialRevision, records);
        for (UUID captureId : result.createdIds()) {
            jdbc.update("INSERT INTO synthetic_capture_provenance (owner_id, capture_id, item_id) VALUES (?, ?, ?)",
                    owner, captureId, item);
        }
        boolean uncertain = Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM reconciliation_captures c "
                + "JOIN synthetic_capture_provenance p ON p.owner_id = c.owner_id AND p.capture_id = c.id "
                + "WHERE c.owner_id = ? AND c.source_id = ? AND p.item_id <> ?)", Boolean.class, owner, source, item));
        for (var record : records) {
            if (record.amountMinor() == null || record.currency() == null || record.occurredOn() == null
                    || record.state() == IdempotentCaptureRepository.State.UNKNOWN) uncertain = true;
            if (record.accountKey() == null) continue;
            Boolean missingOrChanged = jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM reconciliation_captures c "
                    + "LEFT JOIN synthetic_capture_provenance p ON p.owner_id = c.owner_id AND p.capture_id = c.id "
                    + "WHERE c.owner_id = ? AND c.source_id = ? AND c.external_account_key = ? AND c.external_record_key = ? "
                    + "AND p.item_id IS DISTINCT FROM ?)", Boolean.class,
                    owner, source, record.accountKey(), record.recordKey(), item);
            uncertain |= Boolean.TRUE.equals(missingOrChanged);
        }
        // The personal batch also writes provenance after the bound batch has returned.
        requireCurrent(owner, source, consentRevision, item, keyVersion, credentialRevision, revisions);
        checkExpiry(itemExpiry);
        return uncertain ? new SyntheticBatchService.Result(SyntheticBatchService.Status.REVIEW_REQUIRED,
                result.created(), result.repeated(), result.conflicts(), result.unidentified(), result.createdIds()) : result;
    }
}
