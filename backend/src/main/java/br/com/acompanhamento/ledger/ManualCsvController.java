package br.com.acompanhamento.ledger;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.Principal;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/manual-csv")
public class ManualCsvController {
    private final ManualCsvService service;
    public ManualCsvController(ManualCsvService service) { this.service = service; }

    @PostMapping(value = "/preview", consumes = "text/csv")
    public List<ManualCsvService.Preview> preview(HttpServletRequest request, Principal principal) { return service.preview(principal.getName(), parse(read(request))); }

    @PutMapping(value = "/{id}", consumes = "text/csv")
    public ResponseEntity<Void> apply(@PathVariable UUID id, HttpServletRequest request, Principal principal) {
        byte[] bytes = read(request);
        List<ManualCsv.Row> rows = parse(bytes);
        service.apply(principal.getName(), id, digest(bytes), rows);
        return ResponseEntity.noContent().build();
    }
    private static byte[] read(HttpServletRequest request) {
        if (request.getContentLengthLong() > 65536) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE);
        try {
            byte[] bytes = request.getInputStream().readNBytes(65537);
            if (bytes.length > 65536) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE);
            return bytes;
        } catch (IOException error) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST); }
    }
    private static List<ManualCsv.Row> parse(byte[] bytes) {
        try {
            String csv = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
            return ManualCsv.parse(csv);
        } catch (IllegalArgumentException | java.nio.charset.CharacterCodingException error) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST); }
    }
    private static String digest(byte[] bytes) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
        catch (NoSuchAlgorithmException error) { throw new IllegalStateException(error); }
    }
}
