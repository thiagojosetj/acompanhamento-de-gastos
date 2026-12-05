package br.com.acompanhamento.ledger;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class AccountOperationController {
    private static final ObjectMapper JSON = new ObjectMapper(JsonFactory.builder().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build()).enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    private final AccountOperationService service;
    public AccountOperationController(AccountOperationService service) { this.service = service; }

    @PutMapping(value = "/api/ledger-operations/{id}/account", consumes = "application/json")
    public ResponseEntity<Void> apply(@PathVariable UUID id, HttpServletRequest request, Principal principal) {
        if (request.getContentLengthLong() > 4096) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE);
        try {
            byte[] bytes = request.getInputStream().readNBytes(4097);
            if (bytes.length > 4096) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE);
            service.apply(id, parse(bytes), principal);
            return ResponseEntity.noContent().build();
        } catch (IOException error) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST); }
    }
    static AccountOperationService.Input parse(byte[] bytes) {
        try {
            String text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
            JsonNode node = JSON.readTree(text);
            if (node == null || !node.isObject() || !node.has("action") || !node.get("action").isTextual()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
            String action = node.get("action").textValue();
            AccountOperationService.Input input;
            switch (action) {
                case "ACCOUNT_CREATE" -> {
                    if (node.size() != 3) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
                    input = new AccountOperationService.Input(action, null, null, null, name(node), kind(node), null, null);
                }
                case "ACCOUNT_EDIT" -> {
                    if (node.size() != 5) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
                    input = new AccountOperationService.Input(action, id(node), revision(node, "revision"), null, name(node), kind(node), null, null);
                }
                case "ACCOUNT_DELETE" -> {
                    if (node.size() != 4) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
                    input = new AccountOperationService.Input(action, id(node), revision(node, "revision"), revision(node, "balanceRevision"), null, null, null, null);
                }
                case "ACCOUNT_BALANCE" -> {
                    if (node.size() != 5 || !node.has("amountMinor") || !node.has("date")) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
                    JsonNode amount = node.get("amountMinor"), date = node.get("date");
                    Long value = null; LocalDate when = null;
                    if (!(amount.isNull() && date.isNull())) {
                        if (!amount.isIntegralNumber() || !amount.canConvertToLong() || !date.isTextual() || !date.textValue().matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
                        value = amount.longValue(); when = LocalDate.parse(date.textValue());
                        if (value < -99999999999L || value > 99999999999L || when.getYear() < 1 || when.getYear() > 9998) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
                    }
                    input = new AccountOperationService.Input(action, id(node), revision(node, "revision"), null, null, null, value, when);
                }
                default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
            }
            return input;
        } catch (IOException | IllegalArgumentException | java.time.DateTimeException error) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST); }
    }
    private static UUID id(JsonNode node) { JsonNode v = node.get("accountId"); if (v == null || !v.isTextual()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST); return UUID.fromString(v.textValue()); }
    private static long revision(JsonNode node, String key) { JsonNode v = node.get(key); if (v == null || !v.isIntegralNumber() || !v.canConvertToLong() || v.longValue() < 0 || v.longValue() == Long.MAX_VALUE) throw new ResponseStatusException(HttpStatus.BAD_REQUEST); return v.longValue(); }
    private static String name(JsonNode node) { JsonNode v = node.get("name"); if (v == null || !v.isTextual() || v.textValue().isBlank() || v.textValue().strip().length() > 80) throw new ResponseStatusException(HttpStatus.BAD_REQUEST); return v.textValue().strip(); }
    private static String kind(JsonNode node) { JsonNode v = node.get("kind"); if (v == null || !v.isTextual() || !("ACCOUNT".equals(v.textValue()) || "WALLET".equals(v.textValue()))) throw new ResponseStatusException(HttpStatus.BAD_REQUEST); return v.textValue(); }
}
