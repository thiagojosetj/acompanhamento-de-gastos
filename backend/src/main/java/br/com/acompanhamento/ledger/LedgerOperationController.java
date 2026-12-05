package br.com.acompanhamento.ledger;

import br.com.acompanhamento.domain.Transaction;
import java.security.Principal;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/ledger-operations")
public class LedgerOperationController {
    private static final com.fasterxml.jackson.databind.ObjectMapper STRICT_ASSIGNMENT_MAPPER = new com.fasterxml.jackson.databind.ObjectMapper(
            com.fasterxml.jackson.core.JsonFactory.builder().enable(com.fasterxml.jackson.core.StreamReadFeature.STRICT_DUPLICATE_DETECTION).build())
            .enable(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    private final JdbcTemplate jdbc;
    private final LedgerRepository ledger;
    private final CategoryController categories;
    private final AccountController accounts;
    public LedgerOperationController(JdbcTemplate jdbc, LedgerRepository ledger, CategoryController categories, AccountController accounts) { this.jdbc = jdbc; this.ledger = ledger; this.categories = categories; this.accounts = accounts; }

    @GetMapping("/context")
    public Context context(Principal principal) {
        String owner = principal.getName();
        jdbc.update("INSERT INTO installment_owner_tokens (owner_id, token) VALUES (?, ?) ON CONFLICT (owner_id) DO NOTHING", owner, UUID.randomUUID());
        return new Context(jdbc.queryForObject("SELECT token FROM installment_owner_tokens WHERE owner_id = ?", UUID.class, owner));
    }

    @GetMapping("/{id}")
    public Receipt receipt(@PathVariable UUID id, Principal principal) {
        String owner = principal.getName();
        var result = jdbc.query("SELECT status, action, transaction_id FROM ledger_operations WHERE owner_id = ? AND id = ?", (rs, row) -> new Receipt(rs.getString(1), rs.getString(2), rs.getObject(3, UUID.class)), owner, id);
        if (!result.isEmpty()) return result.get(0);
        var legacy = jdbc.query("SELECT id FROM manual_transactions WHERE owner_id = ? AND request_id = ?", (rs, row) -> rs.getObject(1, UUID.class), owner, id);
        if (!legacy.isEmpty()) return new Receipt("APPLIED", "CREATE", legacy.get(0));
        throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }

    @PutMapping("/{id}/cancel")
    @Transactional
    public ResponseEntity<Void> cancel(@PathVariable UUID id, Principal principal) {
        String owner = principal.getName(); lock(jdbc, owner, id);
        Boolean legacy = jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM manual_transactions WHERE owner_id = ? AND request_id = ?)", Boolean.class, owner, id);
        if (Boolean.TRUE.equals(legacy)) throw new ResponseStatusException(HttpStatus.CONFLICT);
        jdbc.update("INSERT INTO ledger_operations (owner_id, id, status) VALUES (?, ?, 'CANCELED') ON CONFLICT (owner_id, id) DO NOTHING", owner, id);
        String status = jdbc.queryForObject("SELECT status FROM ledger_operations WHERE owner_id = ? AND id = ?", String.class, owner, id);
        if (!"CANCELED".equals(status)) throw new ResponseStatusException(HttpStatus.CONFLICT);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/{id}")
    @Transactional
    public ResponseEntity<Void> apply(@PathVariable UUID id, @RequestBody Input input, Principal principal) {
        if (input == null || input.targetId() == null || input.revision() == null || input.revision() < 0 || input.revision() == Long.MAX_VALUE || !("EDIT".equals(input.action()) || "DELETE".equals(input.action()))) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        if ("EDIT".equals(input.action()) && (input.date() == null || input.date().getYear() < 1 || input.date().getYear() > 9998 || input.description() == null || input.description().isBlank() || input.description().strip().length() > 120 || input.amountMinor() == null || input.amountMinor() < 1 || input.amountMinor() > 99999999999L || input.kind() == null)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        if ("DELETE".equals(input.action()) && (input.date() != null || input.description() != null || input.amountMinor() != null || input.kind() != null)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        String owner = principal.getName(); lock(jdbc, owner, id);
        var existing = jdbc.query("SELECT status, action, transaction_id, payload = jsonb_build_object('action', ?::text, 'target', ?::text, 'revision', ?::bigint, 'date', ?::text, 'description', ?::text, 'amount', ?::bigint, 'kind', ?::text) FROM ledger_operations WHERE owner_id = ? AND id = ?",
                (rs, row) -> "APPLIED".equals(rs.getString(1)) && input.action().equals(rs.getString(2)) && input.targetId().equals(rs.getObject(3, UUID.class)) && rs.getBoolean(4),
                input.action(), input.targetId().toString(), input.revision(), input.date() == null ? null : input.date().toString(), input.description() == null ? null : input.description().strip(), input.amountMinor(), input.kind() == null ? null : input.kind().name(), owner, id);
        if (!existing.isEmpty()) { if (!existing.get(0)) throw new ResponseStatusException(HttpStatus.CONFLICT); return ResponseEntity.noContent().build(); }
        Boolean legacy = jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM manual_transactions WHERE owner_id = ? AND request_id = ?)", Boolean.class, owner, id);
        if (Boolean.TRUE.equals(legacy)) throw new ResponseStatusException(HttpStatus.CONFLICT);
        if ("EDIT".equals(input.action())) {
            if (!ledger.update(input.targetId(), owner, input.revision(), input.date(), input.description().strip(), input.amountMinor(), input.kind())) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        } else {
            var versions = jdbc.query("SELECT revision FROM manual_transactions WHERE owner_id = ? AND id = ? AND deleted_at IS NULL FOR UPDATE", (rs, row) -> rs.getLong(1), owner, input.targetId());
            if (versions.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
            if (versions.get(0) != input.revision()) throw new ResponseStatusException(HttpStatus.CONFLICT);
            if (!ledger.delete(input.targetId(), owner)) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        jdbc.update("INSERT INTO ledger_operations (owner_id, id, status, action, transaction_id, payload) VALUES (?, ?, 'APPLIED', ?, ?, jsonb_build_object('action', ?::text, 'target', ?::text, 'revision', ?::bigint, 'date', ?::text, 'description', ?::text, 'amount', ?::bigint, 'kind', ?::text))",
                owner, id, input.action(), input.targetId(), input.action(), input.targetId().toString(), input.revision(), input.date() == null ? null : input.date().toString(), input.description() == null ? null : input.description().strip(), input.amountMinor(), input.kind() == null ? null : input.kind().name());
        return ResponseEntity.noContent().build();
    }

    @PutMapping(value = "/{id}/assignment", consumes = "application/json")
    @Transactional
    public ResponseEntity<Void> assign(@PathVariable UUID id, jakarta.servlet.http.HttpServletRequest request, Principal principal) {
        if (request.getContentLengthLong() > 4096) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE);
        String raw;
        try {
            byte[] bytes = request.getInputStream().readNBytes(4097);
            if (bytes.length > 4096) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE);
            raw = java.nio.charset.StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                    .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
                    .decode(java.nio.ByteBuffer.wrap(bytes)).toString();
        } catch (java.io.IOException error) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST); }
        com.fasterxml.jackson.databind.JsonNode input;
        try { input = STRICT_ASSIGNMENT_MAPPER.readTree(raw); }
        catch (com.fasterxml.jackson.core.JsonProcessingException error) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST); }
        if (input == null || !input.isObject() || input.size() != 4 || !input.has("action") || !input.has("targetId") || !input.has("revision") || !input.has("value")
                || !input.get("action").isTextual() || !input.get("targetId").isTextual() || !input.get("revision").isIntegralNumber() || !input.get("revision").canConvertToLong()
                || !(input.get("value").isNull() || input.get("value").isTextual())) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        String action = input.get("action").textValue(); long revision = input.get("revision").longValue();
        if (!("CATEGORY".equals(action) || "ACCOUNT".equals(action)) || revision < 0 || revision == Long.MAX_VALUE) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        UUID target, value;
        try { target = UUID.fromString(input.get("targetId").textValue()); value = input.get("value").isNull() ? null : UUID.fromString(input.get("value").textValue()); }
        catch (IllegalArgumentException error) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST); }
        String owner = principal.getName(); lock(jdbc, owner, id);
        var existing = jdbc.query("SELECT status, action, transaction_id, payload = jsonb_build_object('action', ?::text, 'target', ?::text, 'revision', ?::bigint, 'value', ?::text) FROM ledger_operations WHERE owner_id = ? AND id = ?",
                (rs, row) -> "APPLIED".equals(rs.getString(1)) && action.equals(rs.getString(2)) && target.equals(rs.getObject(3, UUID.class)) && rs.getBoolean(4),
                action, target.toString(), revision, value == null ? null : value.toString(), owner, id);
        if (!existing.isEmpty()) { if (!existing.get(0)) throw new ResponseStatusException(HttpStatus.CONFLICT); return ResponseEntity.noContent().build(); }
        Boolean legacy = jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM manual_transactions WHERE owner_id = ? AND request_id = ?)", Boolean.class, owner, id);
        if (Boolean.TRUE.equals(legacy)) throw new ResponseStatusException(HttpStatus.CONFLICT);
        if ("CATEGORY".equals(action)) categories.assign(target, new CategoryController.Assignment(value, revision), principal);
        else accounts.assign(target, new AccountController.Assignment(value, revision), principal);
        jdbc.update("INSERT INTO ledger_operations (owner_id, id, status, action, transaction_id, payload) VALUES (?, ?, 'APPLIED', ?, ?, jsonb_build_object('action', ?::text, 'target', ?::text, 'revision', ?::bigint, 'value', ?::text))",
                owner, id, action, target, action, target.toString(), revision, value == null ? null : value.toString());
        return ResponseEntity.noContent().build();
    }

    static void lock(JdbcTemplate jdbc, String owner, UUID id) { jdbc.queryForObject("SELECT pg_advisory_xact_lock(hashtextextended(?, 2)) IS NULL", Boolean.class, owner + ":" + id); }
    record Context(UUID ownerToken) { }
    record Receipt(String status, String action, UUID transactionId) { }
    public record Input(String action, UUID targetId,
            @com.fasterxml.jackson.databind.annotation.JsonDeserialize(using = AccountController.StrictLongDeserializer.class) Long revision,
            LocalDate date, String description,
            @com.fasterxml.jackson.databind.annotation.JsonDeserialize(using = AccountController.StrictLongDeserializer.class) Long amountMinor, Transaction.Kind kind) { }
}
