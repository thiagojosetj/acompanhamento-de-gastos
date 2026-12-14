package br.com.acompanhamento.integration.pluggy;

import br.com.acompanhamento.domain.Transaction.Kind;
import br.com.acompanhamento.integration.pluggy.SyntheticDecisionReceipts.Action;
import br.com.acompanhamento.integration.pluggy.SyntheticLoopbackFlow.FlowException;
import br.com.acompanhamento.ledger.IdempotentCaptureRepository.State;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** One statement per page. Availability is a snapshot, never authorization for a later command. */
@Service
@Profile("synthetic-integration & !remote")
@Transactional(propagation = Propagation.NEVER)
public class SyntheticReviewQueries {
    private final JdbcTemplate jdbc;

    public SyntheticReviewQueries(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public enum Reader { PERSONAL, SANDBOX, UNKNOWN }

    public record Page<T>(List<T> entries, UUID next) {
        public Page { entries = List.copyOf(entries); }
        @Override public String toString() { return "Page[redacted]"; }
    }

    public record Origin(UUID source, long currentGeneration, boolean reviewed, boolean priorHistoryUnknown,
                         Long captureGeneration, Reader reader) {
        @Override public String toString() { return "Origin[redacted]"; }
    }

    public record Decision(Long revision, boolean priorHistoryUnknown, boolean rejected, UUID linkedManual,
                           boolean openConflict, boolean acknowledgedConflict, Set<Action> actions) {
        public Decision { actions = Set.copyOf(actions); }
        @Override public String toString() { return "Decision[redacted]"; }
    }

    public record Capture(UUID id, Origin origin, Long amountMinor, String currency, LocalDate date, State state,
                          Decision decision) {
        @Override public String toString() { return "Capture[redacted]"; }
    }

    public record Manual(UUID id, long revision, LocalDate date, long amountMinor, String currency, Kind kind) {
        @Override public String toString() { return "Manual[redacted]"; }
    }

    public Page<Capture> captures(UUID after, int size) {
        String owner = principal(size);
        var rows = jdbc.query("""
                SELECT c.id, c.source_id, c.amount_minor, c.currency, c.occurred_on, c.capture_state,
                       b.item_generation AS current_generation, v.source_id IS NOT NULL AS reviewed,
                       coalesce(h.prior_history_unknown, true) AS binding_history_unknown,
                       p.item_generation AS capture_generation, p.reader, p.decision_revision,
                       coalesce(p.prior_decision_history_unknown, true) AS decision_history_unknown,
                       r.capture_id IS NOT NULL AS rejected, l.manual_transaction_id,
                       m.id IS NOT NULL AS manual_active,
                       EXISTS (SELECT 1 FROM reconciliation_conflicts f WHERE f.owner_id = c.owner_id
                           AND f.capture_id = c.id AND f.review_state = 'OPEN') AS open_conflict,
                       EXISTS (SELECT 1 FROM reconciliation_conflicts f WHERE f.owner_id = c.owner_id
                           AND f.capture_id = c.id AND f.review_state = 'ACKNOWLEDGED') AS acknowledged_conflict
                FROM reconciliation_captures c
                JOIN synthetic_source_bindings b ON b.owner_id = c.owner_id AND b.source_id = c.source_id
                LEFT JOIN synthetic_binding_history h ON h.owner_id = b.owner_id AND h.source_id = b.source_id
                    AND h.item_generation = 1
                LEFT JOIN synthetic_reviewed_bindings v ON v.owner_id = b.owner_id AND v.source_id = b.source_id
                    AND v.item_generation = b.item_generation
                LEFT JOIN synthetic_capture_provenance p ON p.owner_id = c.owner_id AND p.capture_id = c.id
                LEFT JOIN synthetic_capture_rejections r ON r.owner_id = c.owner_id AND r.capture_id = c.id
                LEFT JOIN reconciliation_links l ON l.owner_id = c.owner_id AND l.capture_id = c.id AND l.unlinked_at IS NULL
                LEFT JOIN manual_transactions m ON m.owner_id = l.owner_id AND m.id = l.manual_transaction_id AND m.deleted_at IS NULL
                WHERE c.owner_id = ? AND (?::uuid IS NULL OR c.id > ?)
                ORDER BY c.id LIMIT ?
                """, (rs, index) -> capture(rs), owner, after, after, size + 1);
        return page(rows, size, Capture::id);
    }

    public Page<Manual> manuals(UUID after, int size) {
        String owner = principal(size);
        var rows = jdbc.query("""
                SELECT id, revision, occurred_on, amount_minor, kind FROM manual_transactions
                WHERE owner_id = ? AND deleted_at IS NULL AND (?::uuid IS NULL OR id > ?)
                ORDER BY id LIMIT ?
                """, (rs, index) -> new Manual(rs.getObject("id", UUID.class), rs.getLong("revision"),
                        rs.getObject("occurred_on", LocalDate.class), rs.getLong("amount_minor"), "BRL",
                        Kind.valueOf(rs.getString("kind"))), owner, after, after, size + 1);
        return page(rows, size, Manual::id);
    }

    private static String principal(int size) {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        String owner = authentication == null ? null : authentication.getName();
        SyntheticLoopbackFlow.authorize(owner);
        if (size < 1 || size > 50) throw new FlowException();
        return owner;
    }

    private static <T> Page<T> page(List<T> rows, int size, Function<T, UUID> id) {
        if (rows.size() <= size) return new Page<>(rows, null);
        return new Page<>(rows.subList(0, size), id.apply(rows.get(size - 1)));
    }

    private static Capture capture(ResultSet rs) throws SQLException {
        String reader = rs.getString("reader");
        var origin = new Origin(rs.getObject("source_id", UUID.class), rs.getLong("current_generation"),
                rs.getBoolean("reviewed"), rs.getBoolean("binding_history_unknown"),
                rs.getObject("capture_generation", Long.class), reader == null ? Reader.UNKNOWN : Reader.valueOf(reader));
        var revision = rs.getObject("decision_revision", Long.class);
        var manual = rs.getObject("manual_transaction_id", UUID.class);
        boolean rejected = rs.getBoolean("rejected");
        boolean open = rs.getBoolean("open_conflict");
        var decision = new Decision(revision, rs.getBoolean("decision_history_unknown"), rejected, manual,
                open, rs.getBoolean("acknowledged_conflict"),
                available(origin, revision, rejected, manual, rs.getBoolean("manual_active"), open));
        String state = rs.getString("capture_state");
        return new Capture(rs.getObject("id", UUID.class), origin, rs.getObject("amount_minor", Long.class),
                rs.getString("currency"), rs.getObject("occurred_on", LocalDate.class),
                state == null ? State.UNKNOWN : State.valueOf(state), decision);
    }

    private static Set<Action> available(Origin origin, Long revision, boolean rejected, UUID manual,
                                         boolean manualActive, boolean open) {
        var actions = EnumSet.noneOf(Action.class);
        if (revision == null || revision == Long.MAX_VALUE || origin.reader() == Reader.SANDBOX) return actions;
        if (rejected) actions.add(Action.REOPEN);
        if (manualActive) actions.add(Action.UNLINK);
        if (!rejected && manual == null && origin.reader() == Reader.PERSONAL && origin.reviewed()
                && origin.captureGeneration() == origin.currentGeneration()) {
            actions.add(Action.REJECT);
            if (!open) actions.add(Action.LINK);
        }
        return actions;
    }
}
