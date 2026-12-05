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
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class TransferController {
    private static final ObjectMapper JSON = new ObjectMapper(JsonFactory.builder().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build()).enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    private final TransferService transfers;
    public TransferController(TransferService transfers) { this.transfers = transfers; }
    @GetMapping("/api/transfers")
    public TransferService.Snapshot list(@RequestParam(defaultValue = "0") int candidateOffset, @RequestParam(defaultValue = "0") int linkOffset, Principal principal) {
        if (candidateOffset < 0 || linkOffset < 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        return transfers.list(principal.getName(), candidateOffset, linkOffset);
    }

    @PutMapping(value = "/api/ledger-operations/{id}/transfer", consumes = "application/json")
    public ResponseEntity<Void> apply(@PathVariable UUID id, HttpServletRequest request, Principal principal) {
        if (request.getContentLengthLong() > 4096) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE);
        try {
            byte[] bytes = request.getInputStream().readNBytes(4097);
            if (bytes.length > 4096) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE);
            String text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
            JsonNode json = JSON.readTree(text);
            if (json == null || !json.isObject() || !json.has("action") || !json.get("action").isTextual()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
            String action = json.get("action").textValue();
            TransferService.Input input;
            if ("TRANSFER_LINK".equals(action) && json.size() == 5) {
                UUID first = id(json, "firstId"), second = id(json, "secondId");
                if (first.equals(second)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
                input = new TransferService.Input(action, first, revision(json, "firstRevision"), second, revision(json, "secondRevision"), null);
            } else if ("TRANSFER_UNLINK".equals(action) && json.size() == 2) input = new TransferService.Input(action, null, null, null, null, id(json, "linkId"));
            else throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
            transfers.apply(id, input, principal);
            return ResponseEntity.noContent().build();
        } catch (IOException | IllegalArgumentException error) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST); }
    }
    private static UUID id(JsonNode json, String field) {
        JsonNode value = json.get(field);
        if (value == null || !value.isTextual()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        return UUID.fromString(value.textValue());
    }
    private static long revision(JsonNode json, String field) {
        JsonNode value = json.get(field);
        if (value == null || !value.isIntegralNumber() || !value.canConvertToLong() || value.longValue() < 0 || value.longValue() == Long.MAX_VALUE) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        return value.longValue();
    }
}
