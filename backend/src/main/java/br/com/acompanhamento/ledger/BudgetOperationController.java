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
import java.time.YearMonth;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class BudgetOperationController {
    private static final ObjectMapper JSON = new ObjectMapper(JsonFactory.builder().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build()).enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    private final BudgetOperationService service;
    public BudgetOperationController(BudgetOperationService service) { this.service=service; }
    @PutMapping(value="/api/ledger-operations/{id}/budget", consumes="application/json")
    public ResponseEntity<Void> apply(@PathVariable UUID id, HttpServletRequest request, Principal principal) {
        try { service.apply(id, parse(GoalController.read(request)), principal); return ResponseEntity.noContent().build(); }
        catch (IOException e) { throw bad(); }
    }
    @PutMapping(value="/api/ledger-operations/{id}/budget-reservation", consumes="application/json")
    public ResponseEntity<Void> reserve(@PathVariable UUID id, HttpServletRequest request, Principal principal) {
        try { service.reserve(id, parse(GoalController.read(request)), principal); return ResponseEntity.noContent().build(); }
        catch (IOException e) { throw bad(); }
    }
    @GetMapping("/api/ledger-operations/{id}/budget-reservation")
    public BudgetOperationService.Input reserved(@PathVariable UUID id, Principal principal) { return service.reserved(id, principal); }
    static BudgetOperationService.Input parse(byte[] bytes) {
        try {
            String text=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
            JsonNode n=JSON.readTree(text);
            if(n==null || !n.isObject() || n.size()!=4 || !n.has("month") || !n.get("month").isTextual() || !n.has("categoryId") || !n.get("categoryId").isTextual()) throw bad();
            String month=n.get("month").textValue(); YearMonth period=YearMonth.parse(month);
            if(period.getYear()<1 || period.getYear()>9998 || !period.toString().equals(month)) throw bad();
            UUID category=UUID.fromString(n.get("categoryId").textValue());
            Long amount=number(n,"amountMinor"), revision=number(n,"revision");
            if ((amount!=null && amount>99999999999L) || (revision!=null && revision==Long.MAX_VALUE) || (amount==null && revision==null)) throw bad();
            return new BudgetOperationService.Input(month,category,amount,revision);
        } catch (IOException | IllegalArgumentException | java.time.DateTimeException e) { throw bad(); }
    }
    private static Long number(JsonNode node,String key) { JsonNode value=node.get(key); if(value==null) throw bad(); if(value.isNull()) return null; if(!value.isIntegralNumber() || !value.canConvertToLong() || value.longValue()<0) throw bad(); return value.longValue(); }
    private static ResponseStatusException bad() { return new ResponseStatusException(HttpStatus.BAD_REQUEST); }
}
