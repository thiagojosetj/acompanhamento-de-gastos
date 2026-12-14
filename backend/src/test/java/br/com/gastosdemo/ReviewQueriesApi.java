package br.com.gastosdemo;

import br.com.acompanhamento.domain.Transaction.Kind;
import br.com.acompanhamento.integration.pluggy.SyntheticDecisionReceipts.Action;
import br.com.acompanhamento.integration.pluggy.SyntheticReviewQueries;
import br.com.acompanhamento.integration.pluggy.SyntheticReviewQueries.Capture;
import br.com.acompanhamento.integration.pluggy.SyntheticReviewQueries.Manual;
import br.com.acompanhamento.integration.pluggy.SyntheticReviewQueries.Reader;
import br.com.acompanhamento.ledger.IdempotentCaptureRepository.State;
import jakarta.servlet.http.HttpServletRequest;
import java.security.Principal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Explicit browser fields. All SQL BIGINT values travel as decimal strings or null. */
@RestController
final class ReviewQueriesApi {
    private final SyntheticReviewQueries queries;

    ReviewQueriesApi(SyntheticReviewQueries queries) {
        this.queries = queries;
    }

    record Page<T>(List<T> entries, UUID next) {
        @Override public String toString() { return "Page[redacted]"; }
    }

    record Origin(UUID source, String currentGeneration, boolean reviewed, boolean priorHistoryUnknown,
                  String captureGeneration, Reader reader) {
        @Override public String toString() { return "Origin[redacted]"; }
    }

    record Decision(String revision, boolean priorHistoryUnknown, boolean rejected, UUID linkedManual,
                    boolean openConflict, boolean acknowledgedConflict, Set<Action> actions) {
        @Override public String toString() { return "Decision[redacted]"; }
    }

    record CaptureView(UUID id, Origin origin, String amountMinor, String currency, LocalDate date, State state,
                       Decision decision) {
        static CaptureView of(Capture capture) {
            var source = capture.origin();
            var origin = new Origin(source.source(), Long.toString(source.currentGeneration()), source.reviewed(),
                    source.priorHistoryUnknown(), decimal(source.captureGeneration()), source.reader());
            var choice = capture.decision();
            var decision = new Decision(decimal(choice.revision()), choice.priorHistoryUnknown(), choice.rejected(),
                    choice.linkedManual(), choice.openConflict(), choice.acknowledgedConflict(), choice.actions());
            return new CaptureView(capture.id(), origin, decimal(capture.amountMinor()), capture.currency(),
                    capture.date(), capture.state(), decision);
        }
        @Override public String toString() { return "CaptureView[redacted]"; }
    }

    record ManualView(UUID id, String revision, LocalDate date, String amountMinor, String currency, Kind kind) {
        static ManualView of(Manual row) {
            return new ManualView(row.id(), Long.toString(row.revision()), row.date(), Long.toString(row.amountMinor()),
                    row.currency(), row.kind());
        }
        @Override public String toString() { return "ManualView[redacted]"; }
    }

    private static String decimal(Long value) {
        return value == null ? null : value.toString();
    }

    @GetMapping("/api/revisao/capturas")
    Page<CaptureView> captures(HttpServletRequest request, Principal principal) {
        ReviewSession.require(request, principal);
        var cursor = cursor(request);
        var page = queries.captures(cursor.after(), cursor.size());
        // A different tab can log in or out while this statement waits for PostgreSQL.
        ReviewSession.require(request, principal);
        return new Page<>(page.entries().stream().map(CaptureView::of).toList(), page.next());
    }

    @GetMapping("/api/revisao/manuais")
    Page<ManualView> manuals(HttpServletRequest request, Principal principal) {
        ReviewSession.require(request, principal);
        var cursor = cursor(request);
        var page = queries.manuals(cursor.after(), cursor.size());
        ReviewSession.require(request, principal);
        return new Page<>(page.entries().stream().map(ManualView::of).toList(), page.next());
    }

    private record Cursor(UUID after, int size) { }

    private static Cursor cursor(HttpServletRequest request) {
        if (request.getContentLengthLong() > 0 || request.getHeader("Transfer-Encoding") != null) throw invalid();
        String query = request.getQueryString();
        if (query == null) return new Cursor(null, 5);
        if (query.length() > 50) throw invalid();
        Integer size = null;
        UUID after = null;
        for (String field : query.split("&", -1)) {
            if (size == null && field.matches("size=([1-9]|[1-4][0-9]|50)")) {
                size = Integer.valueOf(field.substring(5));
            } else if (after == null && field.matches("after=[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")) {
                after = UUID.fromString(field.substring(6));
            } else throw invalid();
        }
        return new Cursor(after, size == null ? 5 : size);
    }

    private static ResponseStatusException invalid() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST);
    }
}
