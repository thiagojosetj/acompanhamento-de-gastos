package br.com.acompanhamento.integration.pluggy;

import br.com.acompanhamento.ledger.ReconciliationRepository;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Explicit decisions for captures whose synthetic item provenance is known. */
@Service
@Profile("synthetic-integration & !remote")
public class SyntheticReconciliation {
    private final JdbcTemplate jdbc;
    private final ReconciliationRepository links;

    public SyntheticReconciliation(JdbcTemplate jdbc, ReconciliationRepository links) {
        this.jdbc = jdbc;
        this.links = links;
    }

    @Transactional
    public boolean link(String owner, UUID source, UUID item, UUID capture, UUID manual) {
        SyntheticLoopbackFlow.authorize(owner);
        if (manual == null || !lock(owner, source, item, capture)) return false;
        Boolean blocked = jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM synthetic_capture_rejections "
                + "WHERE owner_id = ? AND capture_id = ?) OR EXISTS (SELECT 1 FROM reconciliation_conflicts "
                + "WHERE owner_id = ? AND capture_id = ? AND review_state = 'OPEN')",
                Boolean.class, owner, capture, owner, capture);
        return !Boolean.TRUE.equals(blocked) && links.link(owner, UUID.randomUUID(), capture, manual);
    }

    @Transactional
    public boolean unlink(String owner, UUID source, UUID item, UUID capture) {
        SyntheticLoopbackFlow.authorize(owner);
        return lock(owner, source, item, capture) && links.unlink(owner, capture);
    }

    @Transactional
    public boolean reject(String owner, UUID source, UUID item, UUID capture) {
        SyntheticLoopbackFlow.authorize(owner);
        if (!lock(owner, source, item, capture)) return false;
        return jdbc.update("INSERT INTO synthetic_capture_rejections (owner_id, capture_id) "
                + "SELECT ?, ? WHERE NOT EXISTS (SELECT 1 FROM reconciliation_links "
                + "WHERE owner_id = ? AND capture_id = ? AND unlinked_at IS NULL) ON CONFLICT DO NOTHING",
                owner, capture, owner, capture) == 1;
    }

    private boolean lock(String owner, UUID source, UUID item, UUID capture) {
        if (source == null || item == null || capture == null) return false;
        var sources = jdbc.query("SELECT id FROM reconciliation_sources WHERE owner_id = ? AND id = ? FOR UPDATE",
                (rs, row) -> rs.getObject(1, UUID.class), owner, source);
        if (sources.isEmpty()) return false;
        return !jdbc.query("SELECT c.id FROM reconciliation_captures c "
                + "JOIN synthetic_capture_provenance p ON p.owner_id = c.owner_id AND p.capture_id = c.id "
                + "JOIN synthetic_source_bindings b ON b.owner_id = c.owner_id AND b.source_id = c.source_id "
                + "WHERE c.owner_id = ? AND c.source_id = ? AND c.id = ? AND p.item_id = ? AND b.item_id = ? "
                + "AND NOT EXISTS (SELECT 1 FROM reconciliation_captures prior JOIN synthetic_capture_provenance prior_p "
                + "ON prior_p.owner_id = prior.owner_id AND prior_p.capture_id = prior.id "
                + "WHERE prior.owner_id = c.owner_id AND prior.source_id = c.source_id AND prior_p.item_id <> ?) FOR UPDATE OF c, b",
                (rs, row) -> rs.getObject(1, UUID.class), owner, source, capture, item, item, item).isEmpty();
    }
}
