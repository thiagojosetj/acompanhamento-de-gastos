package br.com.gastosdemo;

import jakarta.servlet.http.HttpServletRequest;
import java.security.Principal;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** A stale-tab precondition, separate from Spring Security authentication and CSRF. */
@RestController
final class ReviewSession {
    private static final String KEY = ReviewSession.class.getName();
    // A browser storage partition per user of this disposable server. It grants no access.
    private final Map<String, String> receiptScopes = new ConcurrentHashMap<>();

    private record View(String session, String owner, String context) {
        @Override public String toString() { return "View[redacted]"; }
    }

    @GetMapping("/api/revisao/contexto")
    Map<String, String> current(HttpServletRequest request, Principal principal) {
        if (request.getQueryString() != null || request.getContentLengthLong() > 0
                || request.getHeader("Transfer-Encoding") != null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var current = view(request, principal, true);
        return Map.of("context", current.context(), "receiptScope",
                receiptScopes.computeIfAbsent(current.owner(), ignored -> UUID.randomUUID().toString()));
    }

    static void require(HttpServletRequest request, Principal principal) {
        var supplied = Collections.list(request.getHeaders("X-Review-Context"));
        if (!supplied.equals(List.of(view(request, principal, false).context()))) throw stale();
    }

    private static View view(HttpServletRequest request, Principal principal, boolean create) {
        var session = request.getSession(false);
        if (principal == null || session == null) throw stale();
        try {
            synchronized (session) {
                if (session.getAttribute(KEY) instanceof View known && known.session().equals(session.getId())
                        && known.owner().equals(principal.getName())) return known;
                if (!create) throw stale();
                var current = new View(session.getId(), principal.getName(), UUID.randomUUID().toString());
                session.setAttribute(KEY, current);
                return current;
            }
        } catch (IllegalStateException expired) {
            throw stale();
        }
    }

    private static ResponseStatusException stale() {
        return new ResponseStatusException(HttpStatus.PRECONDITION_FAILED);
    }
}
