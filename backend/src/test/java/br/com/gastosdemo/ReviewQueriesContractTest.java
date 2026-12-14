package br.com.gastosdemo;

import static java.util.UUID.randomUUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import br.com.acompanhamento.domain.Transaction.Kind;
import br.com.acompanhamento.integration.pluggy.SyntheticDecisionReceipts.Action;
import br.com.acompanhamento.integration.pluggy.SyntheticReviewQueries;
import br.com.acompanhamento.integration.pluggy.SyntheticReviewQueries.*;
import br.com.acompanhamento.ledger.IdempotentCaptureRepository.State;
import java.security.Principal;
import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.server.ResponseStatusException;

/** Small adapter tests complement the real loopback and PostgreSQL scenarios. */
class ReviewQueriesContractTest {
    static final Principal USER = () -> "demo";
    private final SyntheticReviewQueries queries = mock(SyntheticReviewQueries.class);
    private final ReviewQueriesApi api = new ReviewQueriesApi(queries);

    static <T extends MockHttpServletRequest> T opened(T request) {
        request.getSession();
        String view = new ReviewSession().current(request, USER).get("context");
        request.addHeader("X-Review-Context", view);
        return request;
    }

    static void rejects(int expected, Executable attempt) {
        var failure = assertThrows(ResponseStatusException.class, attempt);
        assertEquals(expected, failure.getStatusCode().value());
    }

    @Test
    void theReceiptPartitionBelongsToTheOwnerAndDisposableServerOnly() {
        var request = new MockHttpServletRequest();
        request.getSession();
        var session = new ReviewSession();
        var first = session.current(request, USER);
        String scope = first.get("receiptScope");
        assertEquals(scope, java.util.UUID.fromString(scope).toString());
        assertNotEquals(first.get("context"), scope);
        request.changeSessionId();
        var next = session.current(request, USER);
        assertNotEquals(first.get("context"), next.get("context"));
        assertEquals(scope, next.get("receiptScope"));
        assertNotEquals(scope, session.current(request, () -> "other").get("receiptScope"));
        assertNotEquals(scope, new ReviewSession().current(request, USER).get("receiptScope"));
    }

    @Test
    void aSessionCannotBeCreatedByAListRequestOrReusedByAnotherPrincipal() {
        var missing = new MockHttpServletRequest();
        rejects(412, () -> new ReviewSession().current(missing, USER));
        rejects(412, () -> api.captures(missing, USER));
        rejects(412, () -> api.manuals(missing, USER));
        assertNull(missing.getSession(false));
        var request = opened(new MockHttpServletRequest());
        rejects(412, () -> api.manuals(request, null));
        rejects(412, () -> api.captures(request, () -> "other"));
        request.changeSessionId();
        rejects(412, () -> api.manuals(request, USER));
        verifyNoInteractions(queries);
    }

    @Test
    void contextAndListsRefuseBodiesAndUnexpectedParametersBeforeReading() {
        var session = new ReviewSession();
        var request = opened(new MockHttpServletRequest());
        request.setContent(new byte[] {1});
        rejects(400, () -> session.current(request, USER));
        rejects(400, () -> api.captures(request, USER));
        request.setContent(new byte[0]);
        assertEquals(request.getHeader("X-Review-Context"), session.current(request, USER).get("context"));
        var stored = request.getSession(false);
        assertTrue(Collections.list(stored.getAttributeNames()).stream()
                .map(stored::getAttribute).map(Object::toString).anyMatch("View[redacted]"::equals));
        request.addHeader("Transfer-Encoding", "chunked");
        rejects(400, () -> session.current(request, USER));
        rejects(400, () -> api.manuals(request, USER));
        request.removeHeader("Transfer-Encoding");
        for (String bad : List.of("size=1&size=2", "after=x", "owner=demo", "size=0", "size=51",
                "size=10&after=" + randomUUID() + "x")) {
            request.setQueryString(bad);
            rejects(400, () -> session.current(request, USER));
            rejects(400, () -> api.captures(request, USER));
        }
        verifyNoInteractions(queries);
    }

    @Test
    void longestCursorAndDefaultSizeKeepExactValuesAndUnknowns() {
        var request = opened(new MockHttpServletRequest());
        request.setContent(new byte[0]);
        var cursor = randomUUID();
        var manual = new Manual(randomUUID(), Long.MAX_VALUE, LocalDate.of(2026, 12, 1), 9007199254740993L,
                "BRL", Kind.OWN_TRANSFER);
        when(queries.manuals(null, 5)).thenReturn(new Page<>(List.of(manual), manual.id()));
        var manuals = api.manuals(request, USER);
        assertEquals(manual.id(), manuals.next());
        assertEquals(new ReviewQueriesApi.ManualView(manual.id(), "9223372036854775807", manual.date(),
                "9007199254740993", "BRL", Kind.OWN_TRANSFER), manuals.entries().getFirst());
        request.setQueryString("size=50&after=" + cursor);
        assertEquals(50, request.getQueryString().length());
        var origin = new Origin(randomUUID(), Long.MAX_VALUE, true, false, 1L, Reader.PERSONAL);
        var decision = new Decision(2L, true, false, manual.id(), false, true, Set.of(Action.UNLINK));
        var capture = new Capture(randomUUID(), origin, null, null, null, State.UNKNOWN, decision);
        when(queries.captures(cursor, 50)).thenReturn(new Page<>(List.of(capture), null));
        var captures = api.captures(request, USER);
        assertNull(captures.next());
        var expectedOrigin = new ReviewQueriesApi.Origin(origin.source(), "9223372036854775807", true, false, "1", Reader.PERSONAL);
        var expectedDecision = new ReviewQueriesApi.Decision("2", true, false, manual.id(), false, true, Set.of(Action.UNLINK));
        assertEquals(new ReviewQueriesApi.CaptureView(capture.id(), expectedOrigin, null, null, null,
                State.UNKNOWN, expectedDecision), captures.entries().getFirst());
        assertEquals("Page[redacted]", captures.toString());
        assertEquals("CaptureView[redacted]", captures.entries().getFirst().toString());
        assertEquals("Origin[redacted]", expectedOrigin.toString());
        assertEquals("Decision[redacted]", expectedDecision.toString());
        assertEquals("ManualView[redacted]", manuals.entries().getFirst().toString());
    }

    @Test
    void losingTheViewInsideEitherReadDiscardsTheResult() {
        var captures = opened(new MockHttpServletRequest());
        when(queries.captures(null, 5)).thenAnswer(call -> {
            captures.getSession().invalidate();
            return new Page<Capture>(List.of(), null);
        });
        rejects(412, () -> api.captures(captures, USER));
        var manuals = opened(new MockHttpServletRequest());
        when(queries.manuals(null, 5)).thenAnswer(call -> {
            manuals.getSession().invalidate();
            return new Page<Manual>(List.of(), null);
        });
        rejects(412, () -> api.manuals(manuals, USER));
    }
}
