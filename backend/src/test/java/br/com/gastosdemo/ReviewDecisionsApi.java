package br.com.gastosdemo;

import br.com.acompanhamento.integration.pluggy.SyntheticDecisionReceipts;
import br.com.acompanhamento.integration.pluggy.SyntheticDecisionReceipts.Action;
import br.com.acompanhamento.integration.pluggy.SyntheticDecisionReceipts.Command;
import br.com.acompanhamento.integration.pluggy.SyntheticDecisionReceipts.Outcome;
import br.com.acompanhamento.integration.pluggy.SyntheticDecisionReceipts.Receipt;
import br.com.acompanhamento.integration.pluggy.SyntheticLoopbackFlow.FlowException;
import br.com.acompanhamento.integration.pluggy.SyntheticReconciliation.ManualSelection;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.util.Collections;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Only installed by the standalone test server. The caller never supplies the owner or item. */
@RestController
@RequestMapping("/api/revisao/decisoes/{operation}")
final class ReviewDecisionsApi {
    private static final int MAX_BYTES = 1024;
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();
    private final SyntheticDecisionReceipts receipts;

    ReviewDecisionsApi(SyntheticDecisionReceipts receipts) {
        this.receipts = receipts;
    }

    record Result(UUID operation, Outcome outcome, Action action, UUID capture, String revision) {
        static Result of(Receipt receipt) {
            return new Result(receipt.operation(), receipt.outcome(), receipt.action(), receipt.capture(),
                    receipt.revision() == null ? null : receipt.revision().toString());
        }
        @Override public String toString() { return "Result[redacted]"; }
    }

    @GetMapping
    ResponseEntity<Result> find(@PathVariable String operation, HttpServletRequest request, Principal principal) {
        ReviewSession.require(request, principal);
        if (request.getQueryString() != null || request.getContentLengthLong() > 0
                || request.getHeader("Transfer-Encoding") != null) throw invalid();
        var prior = receipts.find(principal.getName(), uuid(operation));
        ReviewSession.require(request, principal);
        return ResponseEntity.of(prior.map(Result::of));
    }

    @PutMapping
    Result decide(@PathVariable String operation, HttpServletRequest request, Principal principal) {
        ReviewSession.require(request, principal);
        UUID id = uuid(operation);
        var command = read(request);
        // Reading the body or waiting for a database lock can outlive this view.
        ReviewSession.require(request, principal);
        try {
            var receipt = receipts.apply(principal.getName(), id, command,
                    () -> ReviewSession.require(request, principal));
            ReviewSession.require(request, principal);
            return Result.of(receipt);
        } catch (FlowException conflict) {
            ReviewSession.require(request, principal);
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
    }

    private static Command read(HttpServletRequest request) {
        var types = Collections.list(request.getHeaders("Content-Type"));
        if (request.getQueryString() != null || request.getContentLengthLong() > MAX_BYTES || types.size() != 1
                || !types.getFirst().matches("(?i)application/json(?: *; *charset=utf-8)?")) throw invalid();
        try {
            byte[] bytes = request.getInputStream().readNBytes(MAX_BYTES + 1);
            if (bytes.length > MAX_BYTES) throw invalid();
            var node = JSON.readTree(StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString());
            if (!node.isObject()) throw invalid();
            Action action = Action.valueOf(text(node, "action"));
            // Each field below is mandatory. Together with strict duplicate detection, the
            // exact size rules out extra fields such as owner, item and unused manual IDs.
            if (node.size() != (action == Action.LINK ? 7 : 5)) throw invalid();
            var manual = action == Action.LINK
                    ? new ManualSelection(uuid(text(node, "manual")), number(node, "manualRevision")) : null;
            return new Command(action, uuid(text(node, "source")), number(node, "generation"),
                    uuid(text(node, "capture")), manual, number(node, "revision"));
        } catch (IOException | IllegalArgumentException | FlowException malformed) {
            throw invalid();
        }
    }

    private static String text(JsonNode node, String field) {
        var value = node.path(field);
        if (!value.isTextual()) throw invalid();
        return value.textValue();
    }

    private static long number(JsonNode node, String field) {
        var value = text(node, field);
        if (!value.matches("0|[1-9][0-9]{0,18}")) throw invalid();
        return Long.parseLong(value);
    }

    private static UUID uuid(String value) {
        if (!value.matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")) throw invalid();
        return UUID.fromString(value);
    }

    private static ResponseStatusException invalid() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST);
    }
}
