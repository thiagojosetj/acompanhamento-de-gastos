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
public class RefundController {
    private static final ObjectMapper JSON = new ObjectMapper(JsonFactory.builder().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build()).enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    private final RefundService service;
    public RefundController(RefundService service) { this.service = service; }
    @GetMapping("/api/refunds/candidates")
    public RefundService.Page candidates(@RequestParam(defaultValue = "0") int offset, Principal principal) {
        if (offset < 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        return service.candidates(principal.getName(), offset);
    }
    @PutMapping(value = "/api/ledger-operations/{id}/refund", consumes = "application/json")
    public ResponseEntity<Void> apply(@PathVariable UUID id, HttpServletRequest request, Principal principal) {
        if (request.getContentLengthLong() > 4096) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE);
        try {
            byte[] bytes = request.getInputStream().readNBytes(4097);
            if (bytes.length > 4096) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE);
            service.apply(id, parse(bytes), principal);
            return ResponseEntity.noContent().build();
        } catch (IOException error) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST); }
    }
    static RefundService.Input parse(byte[] bytes) {
        try {
            String text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
            JsonNode node = JSON.readTree(text);
            if (node == null || !node.isObject() || !node.has("action") || !node.get("action").isTextual()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
            String action = node.get("action").textValue();
            if ("REFUND_DELETE".equals(action) && node.size() == 2) return new RefundService.Input(action, null, null, null, null, id(node, "refundId"));
            if (!"REFUND_CREATE".equals(action) || node.size() != 5) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
            JsonNode date = node.get("date"), amount = node.get("amountMinor"), revision = node.get("revision");
            if (date == null || !date.isTextual() || !date.textValue().matches("[0-9]{4}-[0-9]{2}-[0-9]{2}") || amount == null || !amount.isIntegralNumber() || !amount.canConvertToLong() || amount.longValue() < 1 || amount.longValue() > 99999999999L || revision == null || !revision.isIntegralNumber() || !revision.canConvertToLong() || revision.longValue() < 0 || revision.longValue() == Long.MAX_VALUE) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
            LocalDate when = LocalDate.parse(date.textValue());
            if (when.getYear() < 1 || when.getYear() > 9998) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
            return new RefundService.Input(action, id(node, "originalId"), revision.longValue(), when, amount.longValue(), null);
        } catch (IOException | IllegalArgumentException | java.time.DateTimeException error) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST); }
    }
    private static UUID id(JsonNode node, String field) { JsonNode value = node.get(field); if (value == null || !value.isTextual()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST); return UUID.fromString(value.textValue()); }
}
