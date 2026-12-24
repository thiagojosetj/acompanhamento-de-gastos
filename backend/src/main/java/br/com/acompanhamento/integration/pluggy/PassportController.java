package br.com.acompanhamento.integration.pluggy;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.dao.DataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** One Windows launch, one local owner. No provider identifiers or credentials from HTTP. */
@RestController
@RequestMapping("/api/passport")
public final class PassportController {
    private static final String LOCAL_OWNER = "clara-local";
    @SuppressWarnings("PMD.AvoidUsingHardCodedIP") // Only the Windows launcher's literal loopback is allowed.
    private static final String LOOPBACK = "127.0.0.1";
    private static final String PREFIX = "CLARA_PASSPORT_";
    private static final String MOBILE_PROFILE = "passport-mobile";
    private static final String LABEL = "[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?";
    private static final String LOCAL_ORIGIN = "http://" + LOOPBACK + ":18181";
    private static final Duration LIFETIME = Duration.ofHours(2);
    private final Clock clock;
    private final Instant start;
    private final Instant end;
    private final Reader reader;
    private final PassportImportHistory history;
    private final String mobileHost;
    private Grant grant;
    private Instant retryAfter;
    private boolean reading;

    @Autowired
    public PassportController(Environment environment, PassportImportHistory history) {
        this(configuration(environment), Clock.systemUTC(), PassportClient.create()::fetch, history);
    }

    PassportController(Grant grant, Clock clock, Reader reader, PassportImportHistory history) {
        this.grant = grant;
        this.mobileHost = grant == null ? null : grant.mobileHost();
        this.clock = clock;
        this.start = clock.instant();
        this.end = start.plus(LIFETIME);
        this.retryAfter = start;
        this.reader = reader;
        this.history = history;
    }

    static Grant configuration(Environment environment) {
        var profiles = List.of(environment.getActiveProfiles());
        String mobile = environment.getProperty(PREFIX + "MOBILE_ENABLED", "false");
        String host = environment.getProperty(PREFIX + "MOBILE_HOST", "");
        boolean combined = profiles.contains(MOBILE_PROFILE) || !"false".equals(mobile) || !host.isEmpty();
        if (combined && (!"true".equals(mobile)
                || profiles.size() != 2 || !profiles.containsAll(Set.of("remote", MOBILE_PROFILE))
                || !host.matches(LABEL + "\\." + LABEL + "\\.ts\\.net")
                || !"none".equals(environment.getProperty("server.forward-headers-strategy"))
                || !"true".equals(environment.getProperty("server.servlet.session.cookie.secure")))) {
            throw invalidMobileConfiguration();
        }
        Grant configured = configuredGrant(environment, combined ? host : null);
        if (combined && configured == null) throw invalidMobileConfiguration();
        return configured;
    }

    private static IllegalStateException invalidMobileConfiguration() {
        return new IllegalStateException("Invalid Passport mobile configuration");
    }

    private static Grant configuredGrant(Environment environment, String host) {
        if (!"true".equals(environment.getProperty(PREFIX + "ENABLED"))
                || !LOCAL_OWNER.equals(environment.getProperty("APP_USERNAME"))
                || !LOOPBACK.equals(environment.getProperty("server.address"))
                || host == null && environment.getActiveProfiles().length != 0
                || !"none".equals(environment.getProperty("server.forward-headers-strategy", "none"))
                || !"false".equals(environment.getProperty("CLARA_SANDBOX_ENABLED", "false"))) return null;
        String client = environment.getProperty(PREFIX + "CLIENT_ID", "");
        String secret = environment.getProperty(PREFIX + "CLIENT_SECRET", "");
        if (!valid(client) || !valid(secret)) return null;
        var sources = new LinkedHashMap<String, UUID>();
        for (String bank : List.of("btg", "rico", "xp")) {
            String value = environment.getProperty(PREFIX + bank.toUpperCase(Locale.ROOT), "");
            if (value.isEmpty()) continue;
            if (!value.matches("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")) return null;
            sources.put(bank, UUID.fromString(value));
        }
        if (sources.isEmpty() || new HashSet<>(sources.values()).size() != sources.size()) return null;
        return new Grant(client, secret, sources, host);
    }

    private static boolean valid(String credential) {
        return credential.matches("[a-zA-Z0-9._~+/=-]{1,512}");
    }

    @GetMapping("/status")
    public synchronized ResponseEntity<Status> status(Authentication auth, HttpServletRequest request) {
        authenticated(auth);
        if (!active()) {
            if (mobileHost != null) authorize(auth, request);
            return response(new Status(false, null, List.of(), false));
        }
        authorize(auth, request);
        return response(new Status(true, end.toString(), List.copyOf(grant.sources().keySet()), mobileHost != null));
    }

    @PostMapping("/revoke")
    public synchronized ResponseEntity<Void> revoke(Authentication auth, HttpServletRequest request) {
        authorize(auth, request);
        grant = null;
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @PostMapping("/read")
    public ResponseEntity<Report> read(Authentication auth, HttpServletRequest request) {
        var session = authorize(auth, request);
        String sessionId = session.getId();
        Grant current = begin(session, sessionId);
        try {
            var sources = new ArrayList<Source>();
            for (var entry : current.sources().entrySet()) {
                String bank = entry.getKey();
                requireCurrent(session, sessionId);
                try {
                    var snapshot = reader.fetch(bank, entry.getValue(), current.client(), current.secret(),
                            () -> requireCurrent(session, sessionId));
                    requireCurrent(session, sessionId);
                    var accounts = withHistory(auth.getName(), snapshot.accounts());
                    requireCurrent(session, sessionId);
                    sources.add(new Source(bank, "OK", accounts, snapshot.updatedAt().toString(),
                            snapshot.from().toString(), snapshot.to().toString(), null));
                } catch (RuntimeException error) {
                    requireCurrent(session, sessionId);
                    PassportClient.NextStep nextStep = error instanceof PassportClient.ReadFailure failure ? failure.nextStep() : null;
                    sources.add(new Source(bank, "UNAVAILABLE", List.of(), null, null, null, nextStep));
                }
            }
            synchronized (this) {
                requireCurrent(session, sessionId);
                return response(new Report(clock.instant().toString(), end.toString(), List.copyOf(sources)));
            }
        } finally {
            synchronized (this) { reading = false; }
        }
    }

    private List<Account> withHistory(String owner, List<PassportClient.Account> accounts) {
        Map<String, PassportImportHistory.State> comparison;
        try {
            comparison = history.compare(owner, accounts);
        } catch (DataAccessException unavailable) {
            comparison = Map.of();
        }
        var states = comparison;
        return accounts.stream().map(account -> new Account(account.key(), account.card(),
                account.movements().stream().map(movement -> new Movement(movement.id(), movement.date(),
                        movement.description(), movement.amountMinor(), movement.type(),
                        states.getOrDefault(movement.id(), PassportImportHistory.State.UNKNOWN))).toList(),
                account.pending())).toList();
    }

    private synchronized Grant begin(HttpSession session, String sessionId) {
        requireCurrent(session, sessionId);
        Instant now = clock.instant();
        if (reading || now.isBefore(retryAfter)) throw new ResponseStatusException(HttpStatus.CONFLICT);
        reading = true;
        retryAfter = now.plusSeconds(60);
        return grant;
    }

    private boolean active() {
        Instant now = clock.instant();
        if (now.isBefore(start) || !now.isBefore(end)) grant = null;
        return grant != null;
    }

    private synchronized void requireCurrent(HttpSession session, String sessionId) {
        if (!active()) throw new ResponseStatusException(HttpStatus.GONE);
        try {
            session.getCreationTime(); // Fails after invalidation, even if the container retains the ID.
            if (sessionId.equals(session.getId())) return;
        } catch (IllegalStateException ignored) {
            // Logout during an outbound call.
        }
        throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
    }

    private static void authenticated(Authentication auth) {
        if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
    }

    private HttpSession authorize(Authentication auth, HttpServletRequest request) {
        authenticated(auth);
        HttpSession session = request.getSession(false);
        if (!LOCAL_OWNER.equals(auth.getName()) || !LOOPBACK.equals(request.getRemoteAddr())
                || !LOOPBACK.equals(request.getLocalAddr()) || session == null) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        validateTransport(request);
        if (request.getQueryString() != null || request.getContentLengthLong() > 0
                || request.getHeader("Transfer-Encoding") != null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        // LedgerContextGuard checks the token against the authenticated owner's database row.
        var values = request.getHeaders("X-Ledger-Context");
        if (!values.hasMoreElements() || !values.nextElement().matches("[0-9a-f-]{36}") || values.hasMoreElements()) {
            throw new ResponseStatusException(HttpStatus.PRECONDITION_FAILED);
        }
        return session;
    }

    private void validateTransport(HttpServletRequest request) {
        var origin = request.getHeaders("Origin");
        String expectedOrigin = mobileHost == null ? LOCAL_ORIGIN : "https://" + mobileHost;
        if (origin.hasMoreElements()) {
            if (!expectedOrigin.equals(origin.nextElement()) || origin.hasMoreElements())
                throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        } else if (mobileHost != null && "POST".equals(request.getMethod())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        if (mobileHost != null) {
            if (!singleHeader(request, "X-Forwarded-Proto", "https")
                    || !singleHeader(request, "X-Forwarded-Host", mobileHost)
                    || request.getHeader("Forwarded") != null) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN);
            }
        } else {
            var names = request.getHeaderNames();
            while (names.hasMoreElements()) {
                String name = names.nextElement().toLowerCase(Locale.ROOT);
                if (name.equals("forwarded") || name.startsWith("x-forwarded-"))
                    throw new ResponseStatusException(HttpStatus.FORBIDDEN);
            }
        }
    }

    private static boolean singleHeader(HttpServletRequest request, String name, String expected) {
        var values = request.getHeaders(name);
        return values.hasMoreElements() && expected.equals(values.nextElement()) && !values.hasMoreElements();
    }

    private static <T> ResponseEntity<T> response(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }

    @FunctionalInterface
    interface Reader {
        PassportClient.Snapshot fetch(String bank, UUID item, String client, String secret, Runnable check);
    }

    record Grant(String client, String secret, Map<String, UUID> sources, String mobileHost) {
        @Override public String toString() { return "Grant[redacted]"; }
    }
    public record Status(boolean active, String expiresAt, List<String> sources, boolean mobile) { }
    public record Report(String checkedAt, String expiresAt, List<Source> sources) {
        @Override public String toString() { return "Report[redacted]"; }
    }
    public record Account(String key, boolean card, List<Movement> movements, int pending) {
        @Override public String toString() { return "Account[redacted]"; }
    }
    public record Movement(String id, String date, String description, String amountMinor, String type,
            PassportImportHistory.State history) {
        @Override public String toString() { return "Movement[redacted]"; }
    }
    public record Source(String bank, String state, List<Account> accounts,
            String updatedAt, String from, String to, PassportClient.NextStep nextStep) {
        @Override public String toString() { return "Source[redacted]"; }
    }
}
