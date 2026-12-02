package br.com.acompanhamento.ledger;

import java.sql.Date;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Internal synthetic preparation: caller must authenticate owner and validate external identity scope. */
@Repository
public class IdempotentCaptureRepository {
    private final JdbcTemplate jdbc;

    public IdempotentCaptureRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public enum State { CONFIRMED, PENDING, UNKNOWN }
    public enum Outcome { CREATED, REPEATED, CONFLICT, DENIED }

    public record Data(String accountKey, String recordKey, Long amountMinor, String currency,
                       LocalDate occurredOn, State state) {
        public Data {
            if ((accountKey == null) != (recordKey == null) || invalidKey(accountKey) || invalidKey(recordKey)
                    || (currency != null && !"BRL".equals(currency)) || (amountMinor != null && !"BRL".equals(currency))
                    || state == null || (occurredOn != null && (occurredOn.getYear() < 1 || occurredOn.getYear() > 9998))) {
                throw new IllegalArgumentException("Invalid capture data");
            }
        }
        private static boolean invalidKey(String key) { return key != null && (key.isBlank() || key.length() > 128); }
        @Override public String toString() { return "Data[redacted]"; }
    }

    public record Result(Outcome outcome, UUID captureId) {
        @Override public String toString() { return "Result[redacted]"; }
    }

    @Transactional
    public Result save(String owner, UUID source, long revision, UUID captureId, Data data) {
        if (owner == null || owner.isBlank() || source == null || captureId == null || data == null || revision < 0) {
            throw new IllegalArgumentException("Invalid capture request");
        }
        var locked = jdbc.query("SELECT id FROM reconciliation_sources WHERE owner_id = ? AND id = ? "
                + "AND local_consent_revision = ? AND local_consent_active AND local_consent_expires_at > clock_timestamp() FOR UPDATE",
                (rs, row) -> rs.getObject(1, UUID.class), owner, source, revision);
        if (locked.isEmpty()) return new Result(Outcome.DENIED, null);
        var inserted = jdbc.query("INSERT INTO reconciliation_captures (id, owner_id, source_id, external_account_key, external_record_key, "
                + "amount_minor, currency, occurred_on, capture_state) SELECT ?, owner_id, id, ?, ?, ?, ?, ?, ? "
                + "FROM reconciliation_sources WHERE owner_id = ? AND id = ? AND local_consent_revision = ? "
                + "AND local_consent_active AND local_consent_expires_at > clock_timestamp() ON CONFLICT DO NOTHING RETURNING id",
                (rs, row) -> rs.getObject(1, UUID.class), captureId, data.accountKey(), data.recordKey(), data.amountMinor(),
                data.currency(), data.occurredOn() == null ? null : Date.valueOf(data.occurredOn()), data.state().name(), owner, source, revision);
        if (!inserted.isEmpty()) return new Result(Outcome.CREATED, inserted.getFirst());
        Integer valid = jdbc.queryForObject("SELECT count(*) FROM reconciliation_sources WHERE owner_id = ? AND id = ? "
                + "AND local_consent_revision = ? AND local_consent_active AND local_consent_expires_at > clock_timestamp()",
                Integer.class, owner, source, revision);
        if (valid == null || valid == 0) return new Result(Outcome.DENIED, null);
        if (data.accountKey() == null) return new Result(Outcome.CONFLICT, null);
        var existing = jdbc.query("SELECT id, amount_minor, currency, occurred_on, capture_state FROM reconciliation_captures "
                + "WHERE owner_id = ? AND source_id = ? AND external_account_key = ? AND external_record_key = ?",
                (rs, row) -> new Stored(rs.getObject("id", UUID.class), rs.getObject("amount_minor", Long.class),
                        rs.getString("currency"), rs.getObject("occurred_on", LocalDate.class), State.valueOf(rs.getString("capture_state"))),
                owner, source, data.accountKey(), data.recordKey());
        if (existing.isEmpty()) return new Result(Outcome.CONFLICT, null);
        Stored record = existing.getFirst();
        if (!java.util.Objects.equals(record.amountMinor(), data.amountMinor())
                || !java.util.Objects.equals(record.currency(), data.currency())
                || !java.util.Objects.equals(record.occurredOn(), data.occurredOn()) || record.state() != data.state()) {
            return new Result(Outcome.CONFLICT, null);
        }
        return new Result(Outcome.REPEATED, record.id());
    }

    private record Stored(UUID id, Long amountMinor, String currency, LocalDate occurredOn, State state) {
        @Override public String toString() { return "Stored[redacted]"; }
    }
}
