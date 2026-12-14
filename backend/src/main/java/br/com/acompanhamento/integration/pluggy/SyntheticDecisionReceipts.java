package br.com.acompanhamento.integration.pluggy;

import br.com.acompanhamento.integration.pluggy.SyntheticBindings.Binding;
import br.com.acompanhamento.integration.pluggy.SyntheticLoopbackFlow.FlowException;
import br.com.acompanhamento.integration.pluggy.SyntheticReconciliation.ManualSelection;
import java.util.Optional;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/** Durable, owner-scoped results of explicit synthetic decisions. No provider calls. */
@Service
@Profile("synthetic-integration & !remote")
@Transactional(propagation = Propagation.NEVER)
public class SyntheticDecisionReceipts {
    private final JdbcTemplate jdbc;
    private final SyntheticReconciliation decisions;
    private final TransactionTemplate transaction;

    public SyntheticDecisionReceipts(JdbcTemplate jdbc, SyntheticReconciliation decisions, PlatformTransactionManager manager) {
        this.jdbc = jdbc;
        this.decisions = decisions;
        this.transaction = new TransactionTemplate(manager);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    public enum Action { LINK, UNLINK, REJECT, REOPEN }
    public enum Outcome { APPLIED, DECLINED }

    public record Command(Action action, UUID source, long generation, UUID capture, ManualSelection manual, long expectedRevision) {
        public Command {
            if (action == null || source == null || generation < 1 || capture == null || (action == Action.LINK) != (manual != null)
                    || expectedRevision < 0 || expectedRevision == Long.MAX_VALUE) throw new FlowException();
        }
        @Override public String toString() { return "Command[redacted]"; }
    }

    /** Historical result, never a statement about the current capture. A decline discloses no submitted references. */
    public record Receipt(UUID operation, Outcome outcome, Action action, UUID capture, Long revision) {
        @Override public String toString() { return "Receipt[redacted]"; }
    }

    private record Stored(Receipt receipt, Command command) { }

    /** Absence also covers an operation that is still committing. */
    public Optional<Receipt> find(String owner, UUID operation) {
        authorize(owner, operation);
        return lookup(owner, operation).map(Stored::receipt);
    }

    public Receipt apply(String owner, UUID operation, Command command) {
        return apply(owner, operation, command, () -> { });
    }

    /** A caller with a revocable view can abort a new receipt after all lock waits.
     * The check must be local and throw on a stale view. It cannot undo a previous commit. */
    public Receipt apply(String owner, UUID operation, Command command, Runnable verifyBeforeCommit) {
        authorize(owner, operation);
        if (command == null || verifyBeforeCommit == null) throw new FlowException();
        return transaction.execute(status -> {
            // Serialize before acquiring manual or source locks. A hash collision only serializes unrelated requests.
            jdbc.queryForObject("SELECT pg_advisory_xact_lock(hashtextextended(?, 15)) IS NULL",
                    Boolean.class, owner + ":" + operation);
            // A separate READ COMMITTED statement sees any receipt committed while we were waiting.
            var existing = lookup(owner, operation);
            if (existing.isPresent()) {
                var prior = existing.get();
                if (prior.command() != null && !prior.command().equals(command)) throw new FlowException();
                return prior.receipt();
            }
            var receipt = decide(owner, operation, command);
            verifyBeforeCommit.run();
            return receipt;
        });
    }

    private static void authorize(String owner, UUID operation) {
        SyntheticLoopbackFlow.authorize(owner);
        if (operation == null) throw new FlowException();
    }

    private Optional<Stored> lookup(String owner, UUID operation) {
        return jdbc.query("""
                SELECT outcome, action, source_id, item_generation, capture_id, manual_transaction_id, manual_revision, event_revision
                FROM synthetic_decision_receipts WHERE owner_id = ? AND operation_id = ?
                """, (rs, row) -> {
            if (Outcome.DECLINED.name().equals(rs.getString("outcome"))) return new Stored(declined(operation), null);
            var action = Action.valueOf(rs.getString("action"));
            var capture = rs.getObject("capture_id", UUID.class);
            long revision = rs.getLong("event_revision");
            ManualSelection manual = action == Action.LINK
                    ? new ManualSelection(rs.getObject("manual_transaction_id", UUID.class), rs.getLong("manual_revision")) : null;
            var command = new Command(action, rs.getObject("source_id", UUID.class), rs.getLong("item_generation"),
                    capture, manual, revision - 1);
            return new Stored(new Receipt(operation, Outcome.APPLIED, action, capture, revision), command);
        }, owner, operation).stream().findFirst();
    }

    private Receipt decide(String owner, UUID operation, Command command) {
        // Read without locking. The decision service rechecks this binding under its normal lock order.
        var binding = jdbc.query("""
                SELECT item_id FROM synthetic_source_bindings
                WHERE owner_id = ? AND source_id = ? AND item_generation = ?
                """, (rs, row) -> new Binding(rs.getObject(1, UUID.class), command.generation()),
                owner, command.source(), command.generation()).stream().findFirst();
        if (binding.isEmpty() || !execute(owner, binding.get(), command)) {
            // A declined key must remain inert even if the requested revision becomes current later.
            int saved = jdbc.update("INSERT INTO synthetic_decision_receipts (owner_id, operation_id, outcome) "
                    + "VALUES (?, ?, 'DECLINED')", owner, operation);
            if (saved != 1) throw new FlowException();
            return declined(operation);
        }
        long revision = command.expectedRevision() + 1;
        int saved = jdbc.update("""
                INSERT INTO synthetic_decision_receipts
                    (owner_id, operation_id, outcome, action, source_id, item_generation, capture_id, manual_transaction_id, manual_revision, event_revision)
                VALUES (?, ?, 'APPLIED', ?, ?, ?, ?, ?, ?, ?)
                """, owner, operation, command.action().name(), command.source(), command.generation(),
                command.capture(), command.manual() == null ? null : command.manual().id(),
                command.manual() == null ? null : command.manual().revision(), revision);
        if (saved != 1) throw new FlowException();
        return new Receipt(operation, Outcome.APPLIED, command.action(), command.capture(), revision);
    }

    private boolean execute(String owner, Binding binding, Command command) {
        UUID source = command.source(), capture = command.capture();
        long revision = command.expectedRevision();
        return switch (command.action()) {
            case LINK -> decisions.link(owner, source, binding, capture, command.manual(), revision);
            case UNLINK -> decisions.unlink(owner, source, binding, capture, revision);
            case REJECT -> decisions.reject(owner, source, binding, capture, revision);
            case REOPEN -> decisions.reopen(owner, source, binding, capture, revision);
        };
    }

    private static Receipt declined(UUID operation) {
        return new Receipt(operation, Outcome.DECLINED, null, null, null);
    }
}
