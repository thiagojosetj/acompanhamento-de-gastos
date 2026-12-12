package br.com.acompanhamento.ledger;

import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Internal synthetic ingestion; not a provider integration or completeness guarantee. */
@Service
@org.springframework.context.annotation.Profile("synthetic-integration & !remote")
public class SyntheticBatchService {
    private static final int MAX_RECORDS = 1000;
    private final LocalConsentRepository consent;
    private final IdempotentCaptureRepository captures;

    public SyntheticBatchService(LocalConsentRepository consent, IdempotentCaptureRepository captures) {
        this.consent = consent;
        this.captures = captures;
    }

    public enum Status { EMPTY_UNCONFIRMED, STORED_UNVERIFIED, REVIEW_REQUIRED }
    public record Result(Status status, int created, int repeated, int conflicts, int unidentified, List<UUID> createdIds) {
        public Result { createdIds = List.copyOf(createdIds); }
        @Override public String toString() { return "Result[redacted]"; }
    }

    @Transactional
    public Result ingest(String owner, UUID source, long revision, List<IdempotentCaptureRepository.Data> records) {
        var authentication = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || authentication instanceof org.springframework.security.authentication.AnonymousAuthenticationToken
                || owner == null || !owner.equals(authentication.getName())) throw new BatchException();
        var copy = snapshot(records);
        if (!consent.lockForUnboundBatch(owner, source, revision)) throw new BatchException();
        var result = collect(copy, data -> captures.save(owner, source, revision, UUID.randomUUID(), data));
        if (!consent.lockForUnboundBatch(owner, source, revision)) throw new BatchException();
        return result;
    }

    /** Aggregate an already bounded snapshot. This helper has no database access or authorization of its own. */
    public static Result collect(List<IdempotentCaptureRepository.Data> copy,
            java.util.function.Function<IdempotentCaptureRepository.Data, IdempotentCaptureRepository.Result> save) {
        if (copy.isEmpty()) return new Result(Status.EMPTY_UNCONFIRMED, 0, 0, 0, 0, List.of());
        int created = 0;
        int repeated = 0;
        int conflicts = 0;
        int unidentified = 0;
        List<UUID> createdIds = new java.util.ArrayList<>();
        for (var data : copy) {
            if (data.accountKey() == null) unidentified++;
            var result = save.apply(data);
            switch (result.outcome()) {
                case CREATED -> { created++; createdIds.add(result.captureId()); }
                case REPEATED -> repeated++;
                case CONFLICT -> {
                    if (result.conflictId() == null) throw new BatchException();
                    conflicts++;
                }
                case DENIED -> throw new BatchException();
                default -> throw new BatchException();
            }
        }
        return new Result(conflicts == 0 && unidentified == 0 ? Status.STORED_UNVERIFIED : Status.REVIEW_REQUIRED,
                created, repeated, conflicts, unidentified, createdIds);
    }

    public static List<IdempotentCaptureRepository.Data> snapshot(List<IdempotentCaptureRepository.Data> records) {
        if (records == null || records.size() > MAX_RECORDS) throw new BatchException();
        List<IdempotentCaptureRepository.Data> copy = new java.util.ArrayList<>();
        for (var data : records) {
            if (data == null || copy.size() == MAX_RECORDS) throw new BatchException();
            copy.add(data);
        }
        return List.copyOf(copy);
    }

    public static final class BatchException extends RuntimeException {
        private static final long serialVersionUID = 1L;
        BatchException() { super("Synthetic batch could not be stored"); }
    }
}
