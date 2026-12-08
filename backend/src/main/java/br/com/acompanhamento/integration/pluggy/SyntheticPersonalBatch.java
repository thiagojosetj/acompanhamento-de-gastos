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
    public SyntheticBatchService.Result store(String owner, UUID source, long consentRevision, UUID item,
            int keyVersion, long credentialRevision, SyntheticPersonalEvidence.Revisions revisions, Instant itemExpiry,
            List<IdempotentCaptureRepository.Data> records) {
        SyntheticLoopbackFlow.authorize(owner);
        evidence.requireCurrent(owner, source, consentRevision, revisions);
        if (itemExpiry == null || !Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT ? > clock_timestamp()", Boolean.class, Timestamp.from(itemExpiry)))) {
            throw new SyntheticLoopbackFlow.FlowException();
        }
        return bound.store(owner, source, consentRevision, item, keyVersion, credentialRevision, records);
    }
}
