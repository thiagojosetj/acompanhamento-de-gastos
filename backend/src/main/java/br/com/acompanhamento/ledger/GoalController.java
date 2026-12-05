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
public class GoalController {
    private static final ObjectMapper JSON = new ObjectMapper(JsonFactory.builder().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build()).enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    private final GoalOperationService service;
    public GoalController(GoalOperationService service) { this.service = service; }
    @PutMapping(value="/api/ledger-operations/{id}/goal", consumes="application/json")
    public ResponseEntity<Void> apply(@PathVariable UUID id, HttpServletRequest request, Principal principal) {
        try { service.apply(id, parse(read(request)), principal); return ResponseEntity.noContent().build(); }
        catch (IOException e) { throw bad(); }
    }
    static byte[] read(HttpServletRequest request) throws IOException {
        if (request.getContentLengthLong() > 4096) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE);
        byte[] bytes = request.getInputStream().readNBytes(4097);
        if (bytes.length > 4096) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE);
        return bytes;
    }
    static GoalOperationService.Input parse(byte[] bytes) {
        try {
            String text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
            JsonNode n = JSON.readTree(text);
            if (n == null || !n.isObject() || !n.has("action") || !n.get("action").isTextual()) throw bad();
            String action = n.get("action").textValue(); boolean create = "GOAL_CREATE".equals(action);
            if ((!create && !"GOAL_UPDATE".equals(action)) || n.size() != (create ? 7 : 9)) throw bad();
            UUID id = create ? null : UUID.fromString(text(n, "goalId"));
            Long revision = create ? null : number(n, "revision", false);
            if (revision != null && revision == Long.MAX_VALUE) throw bad();
            String name = text(n, "name").strip(); if (name.isEmpty() || name.length() > 120) throw bad();
            long target = number(n, "targetMinor", false); if (target == 0) throw bad();
            LocalDate deadline = date(n, "deadline"), progressDate = date(n, "progressDate");
            Long progress = number(n, "progressMinor", true);
            if ((progress == null) != (progressDate == null)) throw bad();
            JsonNode archived = n.get("archived"); if (archived == null || !archived.isBoolean()) throw bad();
            return new GoalOperationService.Input(action,id,revision,name,target,deadline,progress,progressDate,archived.booleanValue());
        } catch (IOException | IllegalArgumentException | java.time.DateTimeException e) { throw bad(); }
    }
    private static String text(JsonNode n, String key) { JsonNode v=n.get(key); if(v==null || !v.isTextual()) throw bad(); return v.textValue(); }
    private static Long number(JsonNode n, String key, boolean nullable) { JsonNode v=n.get(key); if (v == null) throw bad(); if (nullable && v.isNull()) return null; if (!v.isTextual() || !v.textValue().matches("0|[1-9][0-9]{0,18}")) throw bad(); return Long.parseLong(v.textValue()); }
    private static LocalDate date(JsonNode n, String key) { JsonNode v=n.get(key); if(v==null) throw bad(); if(v.isNull()) return null; String s=text(n,key); if(!s.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) throw bad(); LocalDate d=LocalDate.parse(s); if(d.getYear()<1 || d.getYear()>9998) throw bad(); return d; }
    private static ResponseStatusException bad() { return new ResponseStatusException(HttpStatus.BAD_REQUEST); }
}
