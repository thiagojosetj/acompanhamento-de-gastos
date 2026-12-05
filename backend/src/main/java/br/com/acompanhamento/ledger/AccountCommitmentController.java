package br.com.acompanhamento.ledger;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.security.Principal;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class AccountCommitmentController {
    private final AccountCommitmentService service;
    public AccountCommitmentController(AccountCommitmentService service) { this.service = service; }
    public record Commitment(String commitment) { }

    @PutMapping(value = "/api/ledger-operations/{id}/account-commitment", consumes = "application/json")
    public Commitment commitment(@PathVariable UUID id, @RequestParam(defaultValue = "false") boolean createKey, HttpServletRequest request, Principal principal) {
        if (request.getContentLengthLong() > 4096) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE);
        try {
            byte[] bytes = request.getInputStream().readNBytes(4097);
            if (bytes.length > 4096) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE);
            AccountOperationController.parse(bytes);
            return new Commitment(service.commitment(principal.getName(), id, bytes, createKey));
        } catch (IOException error) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST); }
    }

    @PutMapping(value = "/api/ledger-operations/{id}/refund-commitment", consumes = "application/json")
    public Commitment refundCommitment(@PathVariable UUID id, @RequestParam(defaultValue = "false") boolean createKey, HttpServletRequest request, Principal principal) {
        if (request.getContentLengthLong() > 4096) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE);
        try {
            byte[] bytes = request.getInputStream().readNBytes(4097);
            if (bytes.length > 4096) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE);
            RefundController.parse(bytes);
            return new Commitment(service.refundCommitment(principal.getName(), id, bytes, createKey));
        } catch (IOException error) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST); }
    }
    @PutMapping(value = "/api/ledger-operations/{id}/goal-commitment", consumes = "application/json")
    public Commitment goalCommitment(@PathVariable UUID id, @RequestParam(defaultValue = "false") boolean createKey, HttpServletRequest request, Principal principal) {
        try {
            byte[] body = GoalController.read(request);
            GoalController.parse(body);
            return new Commitment(service.goalCommitment(principal.getName(), id, body, createKey));
        } catch (IOException error) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST); }
    }
    @PutMapping(value = "/api/ledger-operations/{id}/budget-commitment", consumes = "application/json")
    public Commitment budgetCommitment(@PathVariable UUID id, @RequestParam(defaultValue = "false") boolean createKey, HttpServletRequest request, Principal principal) {
        try { byte[] body=GoalController.read(request); BudgetOperationController.parse(body); return new Commitment(service.budgetCommitment(principal.getName(), id, body, createKey)); }
        catch (IOException e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST); }
    }
    @PutMapping(value="/api/ledger-operations/{id}/category-commitment",consumes="application/json")
    public Commitment categoryCommitment(@PathVariable UUID id,@RequestParam(defaultValue="false") boolean createKey,HttpServletRequest request,Principal principal){
        try{byte[] body=GoalController.read(request);CategoryOperationController.parse(body);return new Commitment(service.categoryCommitment(principal.getName(),id,body,createKey));}catch(IOException e){throw new ResponseStatusException(HttpStatus.BAD_REQUEST);}
    }
}
