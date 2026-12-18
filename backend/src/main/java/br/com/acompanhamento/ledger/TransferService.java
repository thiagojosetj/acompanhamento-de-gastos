package br.com.acompanhamento.ledger;

import java.security.Principal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class TransferService {
    private final JdbcTemplate jdbc;
    public TransferService(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    public record Input(String action, UUID firstId, Long firstRevision, UUID secondId, Long secondRevision, UUID linkId) { }
    public record Link(UUID id, UUID firstId, UUID secondId) { }
    public record Candidate(UUID id, String date, String description, long amountMinor, String accountName, long revision) { }
    public record DisplayLink(UUID id, UUID firstId, String firstDescription, String firstAccount, String firstDate, UUID secondId, String secondDescription, String secondAccount, String secondDate, long amountMinor) { }
    public record Snapshot(List<Candidate> candidates, List<DisplayLink> links, boolean moreCandidates, boolean moreLinks) { }
    private record Entry(UUID id, long revision, String kind, long amount, UUID account) { }

    @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public Snapshot list(String owner, int candidateOffset, int linkOffset) {
        List<Candidate> candidates = jdbc.query("SELECT t.id, t.occurred_on, t.description, t.amount_minor, a.name, t.revision FROM manual_transactions t JOIN manual_accounts a ON a.owner_id = t.owner_id AND a.id = t.account_id WHERE t.owner_id = ? AND t.kind = 'OWN_TRANSFER' AND t.deleted_at IS NULL AND NOT EXISTS (SELECT 1 FROM transfer_members m WHERE m.owner_id = t.owner_id AND m.transaction_id = t.id AND m.unlinked_at IS NULL) ORDER BY t.occurred_on DESC, t.id LIMIT 201 OFFSET ?", (rs, n) -> new Candidate(rs.getObject(1, UUID.class), rs.getObject(2, LocalDate.class).toString(), rs.getString(3), rs.getLong(4), rs.getString(5), rs.getLong(6)), owner, candidateOffset);
        List<DisplayLink> links = jdbc.query("SELECT l.id, x.id, x.description, ax.name, x.occurred_on, y.id, y.description, ay.name, y.occurred_on, x.amount_minor FROM transfer_links l JOIN manual_transactions x ON x.owner_id = l.owner_id AND x.id = l.first_id JOIN manual_accounts ax ON ax.owner_id = x.owner_id AND ax.id = x.account_id JOIN manual_transactions y ON y.owner_id = l.owner_id AND y.id = l.second_id JOIN manual_accounts ay ON ay.owner_id = y.owner_id AND ay.id = y.account_id WHERE l.owner_id = ? AND l.unlinked_at IS NULL ORDER BY l.linked_at DESC, l.id LIMIT 201 OFFSET ?", (rs, n) -> new DisplayLink(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3), rs.getString(4), rs.getObject(5, LocalDate.class).toString(), rs.getObject(6, UUID.class), rs.getString(7), rs.getString(8), rs.getObject(9, LocalDate.class).toString(), rs.getLong(10)), owner, linkOffset);
        return new Snapshot(candidates.subList(0, Math.min(200, candidates.size())), links.subList(0, Math.min(200, links.size())), candidates.size() > 200, links.size() > 200);
    }

    @Transactional
    public void apply(UUID operation, Input input, Principal principal) {
        String owner = principal.getName();
        LedgerOperationController.lock(jdbc, owner, operation);
        LedgerOperationController.rejectOtherReservations(jdbc, owner, operation, "none");
        var existing = jdbc.query("SELECT status, action, payload = jsonb_build_object('first', ?::text, 'firstRevision', ?::bigint, 'second', ?::text, 'secondRevision', ?::bigint, 'link', ?::text) FROM ledger_operations WHERE owner_id = ? AND id = ?",
                (rs, n) -> "APPLIED".equals(rs.getString(1)) && input.action().equals(rs.getString(2)) && rs.getBoolean(3), text(input.firstId()), input.firstRevision(), text(input.secondId()), input.secondRevision(), text(input.linkId()), owner, operation);
        if (!existing.isEmpty()) { if (!existing.get(0)) throw new ResponseStatusException(HttpStatus.CONFLICT); return; }
        if (Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM manual_transactions WHERE owner_id = ? AND request_id = ?)", Boolean.class, owner, operation))) throw new ResponseStatusException(HttpStatus.CONFLICT);
        UUID first, second;
        if ("TRANSFER_LINK".equals(input.action())) { first = input.firstId(); second = input.secondId(); }
        else {
            var links = jdbc.query("SELECT first_id, second_id FROM transfer_links WHERE owner_id = ? AND id = ?", (rs, n) -> new Link(input.linkId(), rs.getObject(1, UUID.class), rs.getObject(2, UUID.class)), owner, input.linkId());
            if (links.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
            first = links.get(0).firstId(); second = links.get(0).secondId();
        }
        List<Entry> locked = jdbc.query("SELECT id, revision, kind, amount_minor, account_id FROM manual_transactions WHERE owner_id = ? AND id IN (?, ?) AND deleted_at IS NULL ORDER BY id FOR UPDATE",
                (rs, n) -> new Entry(rs.getObject(1, UUID.class), rs.getLong(2), rs.getString(3), rs.getLong(4), rs.getObject(5, UUID.class)), owner, first, second);
        if (locked.size() != 2) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        if ("TRANSFER_LINK".equals(input.action())) {
            Entry a = locked.stream().filter(row -> row.id().equals(first)).findFirst().orElseThrow();
            Entry b = locked.stream().filter(row -> row.id().equals(second)).findFirst().orElseThrow();
            if (a.revision() != input.firstRevision() || b.revision() != input.secondRevision() || !"OWN_TRANSFER".equals(a.kind()) || !"OWN_TRANSFER".equals(b.kind()) || a.amount() != b.amount() || a.account() == null || b.account() == null || a.account().equals(b.account())) throw new ResponseStatusException(HttpStatus.CONFLICT);
            Boolean used = jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM transfer_members WHERE owner_id = ? AND transaction_id IN (?, ?) AND unlinked_at IS NULL)", Boolean.class, owner, first, second);
            if (Boolean.TRUE.equals(used)) throw new ResponseStatusException(HttpStatus.CONFLICT);
            jdbc.update("INSERT INTO transfer_links (owner_id, id, first_id, second_id) VALUES (?, ?, ?, ?)", owner, operation, first, second);
            jdbc.update("INSERT INTO transfer_members (owner_id, link_id, transaction_id) VALUES (?, ?, ?), (?, ?, ?)", owner, operation, first, owner, operation, second);
        } else {
            int updated = jdbc.update("UPDATE transfer_links SET unlinked_at = GREATEST(linked_at, clock_timestamp()) WHERE owner_id = ? AND id = ? AND unlinked_at IS NULL", owner, input.linkId());
            if (updated != 1) throw new ResponseStatusException(HttpStatus.CONFLICT);
            jdbc.update("UPDATE transfer_members SET unlinked_at = clock_timestamp() WHERE owner_id = ? AND link_id = ? AND unlinked_at IS NULL", owner, input.linkId());
        }
        jdbc.update("INSERT INTO ledger_operations (owner_id, id, status, action, transaction_id, payload) VALUES (?, ?, 'APPLIED', ?, ?, jsonb_build_object('first', ?::text, 'firstRevision', ?::bigint, 'second', ?::text, 'secondRevision', ?::bigint, 'link', ?::text))", owner, operation, input.action(), first, text(input.firstId()), input.firstRevision(), text(input.secondId()), input.secondRevision(), text(input.linkId()));
    }
    private static String text(UUID value) { return value == null ? null : value.toString(); }
}
