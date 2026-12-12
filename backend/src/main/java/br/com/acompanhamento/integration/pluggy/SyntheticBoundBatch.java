package br.com.acompanhamento.integration.pluggy;

import br.com.acompanhamento.integration.pluggy.SyntheticBindings.Binding;
import br.com.acompanhamento.ledger.IdempotentCaptureRepository;
import br.com.acompanhamento.ledger.LocalConsentRepository;
import br.com.acompanhamento.ledger.SyntheticBatchService;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Keep the provenance check, identity comparison, captures and final authorization in the same transaction. */
@Service
@Profile("synthetic-integration & !remote")
public class SyntheticBoundBatch {
    private enum Reader { SANDBOX, PERSONAL }
    private final JdbcTemplate jdbc;
    private final LocalConsentRepository consent;
    private final IdempotentCaptureRepository captures;
    private final SyntheticPersonalEvidence evidence;

    public SyntheticBoundBatch(JdbcTemplate jdbc, LocalConsentRepository consent, IdempotentCaptureRepository captures,
            SyntheticPersonalEvidence evidence) {
        this.jdbc = jdbc;
        this.consent = consent;
        this.captures = captures;
        this.evidence = evidence;
    }

    @Transactional
    public SyntheticBatchService.Result store(String owner, UUID source, long revision, Binding binding,
            int keyVersion, long credentialRevision, List<IdempotentCaptureRepository.Data> records) {
        requireCurrent(owner, source, revision, binding, keyVersion, credentialRevision);
        var result = ingest(owner, source, revision, binding, Reader.SANDBOX, records);
        requireCurrent(owner, source, revision, binding, keyVersion, credentialRevision);
        return result;
    }

    @Transactional
    public SyntheticBatchService.Result storePersonal(String owner, UUID source, long revision, Binding binding,
            int keyVersion, long credentialRevision, SyntheticPersonalEvidence.Revisions revisions, Instant itemExpiry,
            List<IdempotentCaptureRepository.Data> records) {
        requireCurrentPersonal(owner, source, revision, binding, keyVersion, credentialRevision, revisions);
        checkExpiry(itemExpiry);
        var result = ingest(owner, source, revision, binding, Reader.PERSONAL, records);
        requireCurrentPersonal(owner, source, revision, binding, keyVersion, credentialRevision, revisions);
        checkExpiry(itemExpiry);
        return result;
    }

    @Transactional
    void requireCurrentPersonal(String owner, UUID source, long revision, Binding binding,
            int keyVersion, long credentialRevision, SyntheticPersonalEvidence.Revisions revisions) {
        requireCurrent(owner, source, revision, binding, keyVersion, credentialRevision);
        if (revisions == null || !binding.equals(revisions.binding())) throw new SyntheticLoopbackFlow.FlowException();
        evidence.requireCurrent(owner, source, revision, revisions);
    }

    /** A short transaction before each request; part of the write transaction when persisting. */
    @Transactional
    void requireCurrent(String owner, UUID source, long revision, Binding binding, int keyVersion, long credentialRevision) {
        SyntheticLoopbackFlow.authorize(owner);
        if (binding == null || !consent.lockForBatch(owner, source, revision)) throw new SyntheticLoopbackFlow.FlowException();
        var valid = jdbc.query("""
                SELECT c.revision FROM credential_envelopes c JOIN synthetic_source_bindings b USING (owner_id, source_id)
                JOIN synthetic_reviewed_bindings r USING (owner_id, source_id, item_id, item_generation)
                WHERE c.owner_id = ? AND c.source_id = ? AND b.item_id = ? AND b.item_generation = ?
                    AND c.key_version = ? AND c.revision = ? AND c.disabled_at IS NULL FOR UPDATE OF b, c
                """, (rs, row) -> rs.getLong(1), owner, source, binding.item(), binding.generation(), keyVersion, credentialRevision);
        // Waiting on a binding or credential lock can consume the remaining permission interval.
        if (valid.size() != 1 || !consent.lockForBatch(owner, source, revision)) {
            throw new SyntheticLoopbackFlow.FlowException();
        }
    }

    private void checkExpiry(Instant itemExpiry) {
        if (itemExpiry == null || !Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT ? > clock_timestamp()", Boolean.class, Timestamp.from(itemExpiry)))) {
            throw new SyntheticLoopbackFlow.FlowException();
        }
    }

    private SyntheticBatchService.Result ingest(String owner, UUID source, long revision, Binding binding, Reader reader,
            List<IdempotentCaptureRepository.Data> records) {
        var copy = SyntheticBatchService.snapshot(records);
        checkIdentities(owner, source, binding, reader, copy);
        var result = SyntheticBatchService.collect(copy, data -> captures.save(owner, source, revision, UUID.randomUUID(), data));
        for (UUID captureId : result.createdIds()) {
            int inserted = jdbc.update("""
                    INSERT INTO synthetic_capture_provenance (owner_id, capture_id, source_id, item_id, item_generation, reader)
                    VALUES (?, ?, ?, ?, ?, ?)
                    """, owner, captureId, source, binding.item(), binding.generation(), reader.name());
            if (inserted != 1) throw new SyntheticLoopbackFlow.FlowException();
        }
        if (reader == Reader.PERSONAL && copy.stream().anyMatch(SyntheticBoundBatch::incomplete)) {
            return new SyntheticBatchService.Result(SyntheticBatchService.Status.REVIEW_REQUIRED,
                    result.created(), result.repeated(), result.conflicts(), result.unidentified(), result.createdIds());
        }
        return result;
    }

    private static boolean incomplete(IdempotentCaptureRepository.Data record) {
        return record.amountMinor() == null || record.currency() == null || record.occurredOn() == null
                || record.state() == IdempotentCaptureRepository.State.UNKNOWN;
    }

    // V6 identities do not contain a generation. Reject a cross-origin collision before recording any conflict.
    private void checkIdentities(String owner, UUID source, Binding binding, Reader reader,
            List<IdempotentCaptureRepository.Data> records) {
        String[] accounts = records.stream().map(IdempotentCaptureRepository.Data::accountKey).toArray(String[]::new);
        String[] movements = records.stream().map(IdempotentCaptureRepository.Data::recordKey).toArray(String[]::new);
        Boolean compatible = jdbc.queryForObject("""
                SELECT NOT EXISTS (
                    SELECT 1 FROM unnest(?::text[], ?::text[]) AS incoming(account_key, record_key)
                    JOIN reconciliation_captures c ON c.external_account_key = incoming.account_key
                        AND c.external_record_key = incoming.record_key
                    LEFT JOIN synthetic_capture_provenance p ON p.owner_id = c.owner_id AND p.capture_id = c.id
                    WHERE c.owner_id = ? AND c.source_id = ? AND (p.item_generation IS DISTINCT FROM ?
                        OR p.item_id IS DISTINCT FROM ? OR p.reader IS DISTINCT FROM ?))
                """, Boolean.class, accounts, movements, owner, source, binding.generation(), binding.item(), reader.name());
        if (!Boolean.TRUE.equals(compatible)) throw new SyntheticLoopbackFlow.FlowException();
    }
}
