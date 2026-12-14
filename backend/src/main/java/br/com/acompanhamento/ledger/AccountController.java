package br.com.acompanhamento.ledger;

import java.security.Principal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/accounts")
public class AccountController {
    private final JdbcTemplate jdbc;

    public AccountController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping
    public List<Account> list(Principal principal) {
        return jdbc.query("SELECT id, name, kind, balance_minor, balance_date, balance_revision, metadata_revision FROM manual_accounts WHERE owner_id = ? ORDER BY name, id",
                (rs, row) -> {
                    Long balance = rs.getObject("balance_minor", Long.class);
                    java.sql.Date date = rs.getDate("balance_date");
                    return new Account(rs.getObject("id", UUID.class), rs.getString("name"), rs.getString("kind"),
                            balance == null ? "UNKNOWN" : "MANUAL", balance, date == null ? null : date.toLocalDate(), "BRL", rs.getLong("balance_revision"), rs.getLong("metadata_revision"));
                },
                principal.getName());
    }

    @PostMapping
    public ResponseEntity<Account> create(@RequestBody AccountInput input, Principal principal) {
        String name = validate(input);
        UUID id = UUID.randomUUID();
        try {
            jdbc.update("INSERT INTO manual_accounts (id, owner_id, name, kind) VALUES (?, ?, ?, ?)",
                    id, principal.getName(), name, input.kind());
        } catch (DataIntegrityViolationException error) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(new Account(id, name, input.kind(), "UNKNOWN", null, null, "BRL", 0, 0));
    }

    @PutMapping("/{id}")
    public ResponseEntity<Void> edit(@PathVariable UUID id, @RequestBody AccountInput input, Principal principal) {
        String name = validate(input);
        try {
            if (jdbc.update("UPDATE manual_accounts SET name = ?, kind = ?, metadata_revision = metadata_revision + 1 WHERE id = ? AND owner_id = ? AND metadata_revision < 9223372036854775807",
                    name, input.kind(), id, principal.getName()) == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        } catch (DataIntegrityViolationException error) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable UUID id, Principal principal) {
        try {
            if (jdbc.update("DELETE FROM manual_accounts WHERE id = ? AND owner_id = ?", id, principal.getName()) == 0) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND);
            }
        } catch (DataIntegrityViolationException error) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/{id}/balance")
    @Transactional
    public ResponseEntity<Void> updateBalance(@PathVariable UUID id, @RequestBody BalanceInput input, Principal principal) {
        if (input == null || input.revision() == null || input.revision() < 0 || input.revision() == Long.MAX_VALUE
                || (input.amountMinor() == null) != (input.date() == null)
                || (input.amountMinor() != null && (input.amountMinor() < -99999999999L || input.amountMinor() > 99999999999L
                    || input.date().getYear() < 1 || input.date().getYear() > 9998))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        int updated = jdbc.update("UPDATE manual_accounts SET balance_minor = ?, balance_date = ?, balance_revision = balance_revision + 1 "
                        + "WHERE id = ? AND owner_id = ? AND balance_revision = ?",
                input.amountMinor(), input.date() == null ? null : java.sql.Date.valueOf(input.date()), id, principal.getName(), input.revision());
        if (updated == 0) {
            Long count = jdbc.queryForObject("SELECT count(*) FROM manual_accounts WHERE id = ? AND owner_id = ?", Long.class, id, principal.getName());
            throw new ResponseStatusException(count == 0 ? HttpStatus.NOT_FOUND : HttpStatus.CONFLICT);
        }
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/transaction/{id}")
    @Transactional
    public ResponseEntity<Void> assign(@PathVariable UUID id, @RequestBody Assignment input, Principal principal) {
        LedgerWriteIsolation.requireFreshStatements(jdbc);
        if (input == null || input.revision() == null || input.revision() < 0 || input.revision() == Long.MAX_VALUE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        String owner = principal.getName();
        List<Long> revisions = jdbc.query("SELECT revision FROM manual_transactions WHERE id = ? AND owner_id = ? AND deleted_at IS NULL FOR UPDATE",
                (rs, row) -> rs.getLong("revision"), id, owner);
        if (revisions.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        if (!revisions.get(0).equals(input.revision())) throw new ResponseStatusException(HttpStatus.CONFLICT);
        if (Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM manual_refunds WHERE owner_id = ? AND original_id = ? AND voided_at IS NULL)", Boolean.class, owner, id))) throw new ResponseStatusException(HttpStatus.CONFLICT);
        if (Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM transfer_members WHERE owner_id = ? AND transaction_id = ? AND unlinked_at IS NULL)", Boolean.class, owner, id))) throw new ResponseStatusException(HttpStatus.CONFLICT);
        if (input.accountId() != null && jdbc.queryForObject(
                "SELECT count(*) FROM manual_accounts WHERE id = ? AND owner_id = ?", Long.class, input.accountId(), owner) == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        try {
            jdbc.update("UPDATE manual_transactions SET account_id = ?, revision = revision + 1 WHERE id = ? AND owner_id = ?",
                    input.accountId(), id, owner);
        } catch (DataIntegrityViolationException error) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        return ResponseEntity.noContent().build();
    }

    private String validate(AccountInput input) {
        if (input == null || input.name() == null || input.name().isBlank() || input.name().strip().length() > 80
                || !("ACCOUNT".equals(input.kind()) || "WALLET".equals(input.kind()))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        return input.name().strip();
    }

    public record Account(UUID id, String name, String kind, String balanceStatus, Long balanceMinor,
            LocalDate balanceDate, String currency, long balanceRevision, long metadataRevision) { }
    public record AccountInput(String name, String kind) { }
    public record BalanceInput(@com.fasterxml.jackson.annotation.JsonProperty(value = "amountMinor", required = true)
            @com.fasterxml.jackson.databind.annotation.JsonDeserialize(using = StrictLongDeserializer.class) Long amountMinor,
            @com.fasterxml.jackson.annotation.JsonProperty(value = "date", required = true) LocalDate date,
            @com.fasterxml.jackson.databind.annotation.JsonDeserialize(using = StrictLongDeserializer.class) Long revision) { }
    public static class StrictLongDeserializer extends com.fasterxml.jackson.databind.JsonDeserializer<Long> {
        @Override
        public Long deserialize(com.fasterxml.jackson.core.JsonParser parser, com.fasterxml.jackson.databind.DeserializationContext context)
                throws java.io.IOException {
            if (!parser.hasToken(com.fasterxml.jackson.core.JsonToken.VALUE_NUMBER_INT)) {
                return (Long) context.handleUnexpectedToken(Long.class, parser);
            }
            return parser.getLongValue();
        }
    }
    public record Assignment(@com.fasterxml.jackson.annotation.JsonProperty(value = "accountId", required = true) UUID accountId,
            @com.fasterxml.jackson.databind.annotation.JsonDeserialize(using = StrictLongDeserializer.class) Long revision) { }
}
