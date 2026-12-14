package br.com.gastosdemo;

import static br.com.gastosdemo.ReviewQueriesContractTest.*;
import static java.util.UUID.randomUUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import br.com.acompanhamento.integration.pluggy.SyntheticDecisionReceipts;
import br.com.acompanhamento.integration.pluggy.SyntheticDecisionReceipts.*;
import br.com.acompanhamento.integration.pluggy.SyntheticLoopbackFlow.FlowException;
import br.com.acompanhamento.integration.pluggy.SyntheticReconciliation.ManualSelection;
import jakarta.servlet.ServletInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

class ReviewDecisionsContractTest {
    private final SyntheticDecisionReceipts receipts = mock(SyntheticDecisionReceipts.class);
    private final ReviewDecisionsApi api = new ReviewDecisionsApi(receipts);
    private final UUID key = randomUUID();
    private final Command command = new Command(Action.REJECT, randomUUID(), 1, randomUUID(), null, 0);
    private final Receipt applied = new Receipt(key, Outcome.APPLIED, Action.REJECT, command.capture(), 1L);
    private final ReviewDecisionsApi.Result expected = new ReviewDecisionsApi.Result(
            key, Outcome.APPLIED, Action.REJECT, command.capture(), "1");
    private final String json = """
            {"action":"REJECT","source":"%s","generation":"1","capture":"%s","revision":"0"}
            """.formatted(command.source(), command.capture());

    private MockHttpServletRequest request(MockHttpServletRequest input, String body) {
        var request = opened(input);
        request.setContentType("application/json");
        request.setContent(body.getBytes(StandardCharsets.UTF_8));
        return request;
    }

    private ReviewDecisionsApi.Result decide(MockHttpServletRequest request) {
        return api.decide(key.toString(), request, USER);
    }

    @Test
    void staleViewStopsBeforeReadingAndBeforeCommit() {
        var unread = request(new MockHttpServletRequest() {
            @Override public ServletInputStream getInputStream() {
                throw new AssertionError("Stale command body read");
            }
        }, json);
        unread.removeHeader("X-Review-Context");
        rejects(412, () -> decide(unread));
        verifyNoInteractions(receipts);
        var expired = request(new MockHttpServletRequest(), json);
        when(receipts.apply(eq("demo"), eq(key), eq(command), any(Runnable.class))).thenAnswer(call -> {
            expired.getSession().invalidate();
            call.getArgument(3, Runnable.class).run();
            return fail("Expired view accepted by the pre-commit check");
        });
        rejects(412, () -> decide(expired));
    }

    @Test
    void linkKeepsBothRevisionsAndRejectsAmbiguousInputBeforeCallingTheService() {
        var manual = new ManualSelection(randomUUID(), 9007199254740993L);
        var link = new Command(Action.LINK, command.source(), 2, command.capture(), manual, 9007199254740994L);
        String body = """
                {"action":"LINK","source":"%s","generation":"2","capture":"%s","revision":"9007199254740994",
                 "manual":"%s","manualRevision":"9007199254740993"}
                """.formatted(link.source(), link.capture(), manual.id());
        for (String invalid : List.of("[]", body + "{}", body.replace("\"2\"", "2"), body.replace("\"2\"", "\"02\""),
                body.replace("LINK", "EDIT"), body.replace("manualRevision", "other"),
                body.replace(manual.id().toString(), "1-1-1-1-1"), body.replace("LINK", "REJECT"))) {
            rejects(400, () -> decide(request(new MockHttpServletRequest(), invalid)));
        }
        verifyNoInteractions(receipts);
        var receipt = new Receipt(key, Outcome.APPLIED, Action.LINK, link.capture(), 9007199254740995L);
        when(receipts.apply(eq("demo"), eq(key), eq(link), any(Runnable.class))).thenReturn(receipt);
        assertEquals(new ReviewDecisionsApi.Result(key, Outcome.APPLIED, Action.LINK, link.capture(), "9007199254740995"),
                decide(request(new MockHttpServletRequest(), body)));
    }

    @Test
    void losingTheSessionWhileReadingTheCommandStopsBeforeTheService() {
        var input = new MockHttpServletRequest() {
            @Override public ServletInputStream getInputStream() {
                getSession().invalidate();
                return super.getInputStream();
            }
        };
        var request = request(input, json);
        rejects(412, () -> decide(request));
        verifyNoInteractions(receipts);
    }

    @Test
    void aChangedSessionTakesPrecedenceOverSuccessAndConflict() {
        var conflict = assertThrows(FlowException.class,
                () -> new Command(Action.REJECT, command.source(), 0, command.capture(), null, 0));
        var success = request(new MockHttpServletRequest(), json);
        var rejected = request(new MockHttpServletRequest(), json);
        when(receipts.apply(eq("demo"), eq(key), eq(command), any(Runnable.class)))
                .thenAnswer(call -> {
                    call.getArgument(3, Runnable.class).run();
                    success.getSession().invalidate();
                    return applied;
                }).thenAnswer(call -> {
                    rejected.getSession().invalidate();
                    throw conflict;
                }).thenThrow(conflict);
        rejects(412, () -> decide(success));
        rejects(412, () -> decide(rejected));
        rejects(409, () -> decide(request(new MockHttpServletRequest(), json)));
    }

    @Test
    void exactLimitAcceptedWithKnownOrUnknownLengthAndNoExtraByteAllowed() {
        String limit = json + " ".repeat(1024 - json.length());
        when(receipts.apply(eq("demo"), eq(key), eq(command), any(Runnable.class))).thenReturn(applied);
        for (boolean chunked : List.of(false, true)) {
            var bounded = request(input(chunked), limit);
            assertEquals(expected, decide(bounded));
            var over = request(input(chunked), limit + " ");
            rejects(400, () -> decide(over));
        }
        verify(receipts, times(2)).apply(eq("demo"), eq(key), eq(command), any(Runnable.class));
    }

    private static MockHttpServletRequest input(boolean chunked) {
        return new MockHttpServletRequest() {
            @Override public long getContentLengthLong() {
                return chunked ? -1 : super.getContentLengthLong();
            }
        };
    }

    @Test
    void unsupportedRepresentationOrQueryNeverReachesTheService() {
        var body = opened(new MockHttpServletRequest());
        body.setContent(json.getBytes(StandardCharsets.UTF_8));
        rejects(400, () -> decide(body));
        var other = request(new MockHttpServletRequest(), json);
        other.setContentType("text/plain");
        rejects(400, () -> decide(other));
        var malformed = request(new MockHttpServletRequest(), json);
        malformed.setContent(new byte[] {(byte) 0xc3, (byte) 0x28});
        rejects(400, () -> decide(malformed));
        var query = request(new MockHttpServletRequest(), json);
        query.setQueryString("owner=other");
        rejects(400, () -> decide(query));
        verifyNoInteractions(receipts);
    }

    @Test
    void lookupChecksTheSessionOnBothSidesOfTheReadAndRejectsBodies() {
        var request = opened(new MockHttpServletRequest());
        var id = key.toString();
        rejects(412, () -> api.find(id, request, () -> "other"));
        request.setQueryString("size=1");
        rejects(400, () -> api.find(id, request, USER));
        request.setQueryString(null);
        request.setContent(new byte[] {1});
        rejects(400, () -> api.find(id, request, USER));
        request.setContent(new byte[0]);
        request.addHeader("Transfer-Encoding", "chunked");
        rejects(400, () -> api.find(id, request, USER));
        request.removeHeader("Transfer-Encoding");
        verifyNoInteractions(receipts);
        when(receipts.find("demo", key)).thenReturn(Optional.empty()).thenReturn(Optional.of(applied))
                .thenAnswer(call -> {
                    request.getSession().invalidate();
                    return Optional.of(applied);
                });
        assertEquals(404, api.find(id, request, USER).getStatusCode().value());
        var result = api.find(id, request, USER).getBody();
        assertEquals(expected, result);
        assertEquals("Result[redacted]", result.toString());
        rejects(412, () -> api.find(id, request, USER));
    }
}
