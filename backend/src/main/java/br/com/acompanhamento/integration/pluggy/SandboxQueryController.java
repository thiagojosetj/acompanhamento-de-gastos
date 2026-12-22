package br.com.acompanhamento.integration.pluggy;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Explicit, ephemeral permission to inspect one administrator-configured sandbox source. */
@RestController
@RequestMapping("/api/sandbox")
public final class SandboxQueryController {
    private static final String SESSION_CONSENT = SandboxQueryController.class.getName() + ".consent";
    private static final Duration CONSENT_LIFETIME = Duration.ofMinutes(5);
    private final String owner;
    private final Mode mode;
    private final Reader reader;
    private final Clock clock;
    private boolean reading;

    @Autowired
    public SandboxQueryController(Environment environment,
            @Value("${CLARA_SANDBOX_ENABLED:false}") String enabled,
            @Value("${CLARA_SANDBOX_OWNER:}") String owner,
            @Value("${CLARA_SANDBOX_ITEM_ID:}") String item,
            @Value("${CLARA_SANDBOX_CLIENT_ID:}") String clientId,
            @Value("${CLARA_SANDBOX_CLIENT_SECRET:}") String clientSecret) {
        this(owner, configuration(environment, enabled, owner, item, clientId, clientSecret), Clock.systemUTC());
    }

    SandboxQueryController(String owner, Configuration configuration, Clock clock) {
        this.owner = owner;
        this.mode = configuration.mode();
        this.reader = configuration.reader();
        this.clock = clock;
    }

    private static Configuration configuration(Environment environment, String enabled, String owner,
            String item, String clientId, String clientSecret) {
        if (!"true".equals(enabled) || owner.isBlank() || environment.acceptsProfiles(Profiles.of("remote"))) {
            return new Configuration(Mode.DISABLED, null);
        }
        if (environment.acceptsProfiles(Profiles.of("sandbox-demo"))) {
            return new Configuration(Mode.DEMO, SandboxQueryController::demo);
        }
        if (clientId.isBlank() || clientSecret.isBlank()) return new Configuration(Mode.DISABLED, null);
        try {
            UUID itemId = UUID.fromString(item);
            if (!itemId.toString().equalsIgnoreCase(item)) return new Configuration(Mode.DISABLED, null);
            return new Configuration(Mode.SANDBOX, beforeSend -> PluggySandboxClient.create().fetch(itemId, clientId, clientSecret, beforeSend));
        } catch (IllegalArgumentException error) {
            return new Configuration(Mode.DISABLED, null);
        }
    }

    @GetMapping("/status")
    public synchronized ResponseEntity<Status> status(Authentication authentication, HttpServletRequest request) {
        rejectInputs(request);
        authenticated(authentication);
        if (mode == Mode.DISABLED) return response(new Status(false, mode, null));
        authorize(authentication);
        var consent = activeConsent(request.getSession(false));
        return response(new Status(true, mode, consent == null ? null : consent.expiresAt().toString()));
    }

    @PostMapping("/consent")
    public synchronized ResponseEntity<Status> consent(Authentication authentication, HttpServletRequest request) {
        rejectInputs(request);
        authorize(authentication);
        HttpSession session = request.getSession(false);
        if (session == null) throw forbidden();
        try {
            Instant issued = clock.instant();
            var consent = new Consent(owner, session.getId(), issued, issued.plus(CONSENT_LIFETIME));
            session.setAttribute(SESSION_CONSENT, consent);
            return response(new Status(true, mode, consent.expiresAt().toString()));
        } catch (IllegalStateException error) {
            throw forbidden();
        }
    }

    @DeleteMapping("/consent")
    public synchronized ResponseEntity<Status> revoke(Authentication authentication, HttpServletRequest request) {
        rejectInputs(request);
        authorize(authentication);
        HttpSession session = request.getSession(false);
        try {
            if (session != null) session.removeAttribute(SESSION_CONSENT);
        } catch (IllegalStateException ignored) {
            // An invalidated session already has no usable consent.
        }
        return response(new Status(true, mode, null));
    }

    @PostMapping("/query")
    public ResponseEntity<SnapshotView> query(Authentication authentication, HttpServletRequest request) {
        rejectInputs(request);
        authorize(authentication);
        HttpSession session = request.getSession(false);
        Consent consent = begin(session);
        try {
            SnapshotView view;
            try {
                var snapshot = reader.read(() -> requireCurrent(session, consent));
                view = project(snapshot);
            } catch (RuntimeException error) {
                requireCurrent(session, consent);
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY);
            }
            requireCurrent(session, consent);
            return response(view);
        } finally {
            synchronized (this) { reading = false; }
        }
    }

    private synchronized Consent begin(HttpSession session) {
        Consent consent = activeConsent(session);
        if (consent == null) throw forbidden();
        if (reading) throw new ResponseStatusException(HttpStatus.CONFLICT);
        reading = true;
        return consent;
    }

    private synchronized void requireCurrent(HttpSession session, Consent consent) {
        if (activeConsent(session) != consent) throw forbidden();
    }

    private Consent activeConsent(HttpSession session) {
        if (session == null) return null;
        try {
            Instant now = clock.instant();
            if (session.getAttribute(SESSION_CONSENT) instanceof Consent consent
                    && owner.equals(consent.owner()) && session.getId().equals(consent.sessionId())
                    && !now.isBefore(consent.issuedAt()) && now.isBefore(consent.expiresAt())) {
                return consent;
            }
            session.removeAttribute(SESSION_CONSENT);
        } catch (IllegalStateException ignored) {
            // Logout or expiration invalidates a read in progress.
        }
        return null;
    }

    private static void authenticated(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated() || authentication instanceof AnonymousAuthenticationToken) {
            throw forbidden();
        }
    }

    private void authorize(Authentication authentication) {
        authenticated(authentication);
        if (mode == Mode.DISABLED || !owner.equals(authentication.getName())) throw forbidden();
    }

    private static void rejectInputs(HttpServletRequest request) {
        if (request.getQueryString() != null || request.getContentLengthLong() > 0 || request.getHeader("Transfer-Encoding") != null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        // LedgerContextGuard validates the supplied token against the authenticated owner.
        var values = request.getHeaders("X-Ledger-Context");
        if (!values.hasMoreElements() || !values.nextElement().matches("[0-9a-f-]{36}") || values.hasMoreElements()) {
            throw new ResponseStatusException(HttpStatus.PRECONDITION_FAILED);
        }
    }

    private static ResponseStatusException forbidden() {
        return new ResponseStatusException(HttpStatus.FORBIDDEN);
    }

    private static <T> ResponseEntity<T> response(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }

    private SnapshotView project(PluggySandboxClient.Snapshot snapshot) {
        List<AccountView> accounts = new ArrayList<>();
        for (var account : snapshot.accounts()) {
            List<MovementView> movements = account.transactions().stream().map(movement -> new MovementView(
                    cents(movement.amountMinor()), currency(movement.currency()), date(movement.date()), status(movement.status()),
                    movement.type().orElse(null))).toList();
            accounts.add(new AccountView(accounts.size() + 1, cents(account.balanceMinor()), currency(account.currency()), movements,
                    account.type().orElse(null)));
        }
        return new SnapshotView(mode, snapshot.lastUpdatedAt().toString(), List.copyOf(accounts));
    }

    private static String cents(Optional<Long> amount) {
        return amount.map(String::valueOf).orElse(null);
    }

    private static String currency(Optional<String> value) {
        return value.filter("BRL"::equals).orElse(null);
    }

    private static String status(Optional<String> value) {
        return value.filter(state -> "POSTED".equals(state) || "PENDING".equals(state)).orElse(null);
    }

    private static String date(Optional<String> value) {
        if (value.isEmpty()) return null;
        String raw = value.get();
        try {
            if (raw.length() == 10) return LocalDate.parse(raw).toString();
            return Instant.parse(raw).toString();
        } catch (DateTimeParseException ignored) {
            return null;
        }
    }

    private static PluggySandboxClient.Snapshot demo(Runnable beforeSend) {
        beforeSend.run();
        var one = new PluggySandboxClient.Movement(UUID.fromString("00000000-0000-4000-8000-000000000003"),
                Optional.of(-4750L), Optional.of("BRL"), Optional.of("2026-06-12"), Optional.of("POSTED"), Optional.of("DEBIT"));
        var two = new PluggySandboxClient.Movement(UUID.fromString("00000000-0000-4000-8000-000000000004"),
                Optional.of(0L), Optional.of("BRL"), Optional.of("2026-06-13"), Optional.of("PENDING"), Optional.of("CREDIT"));
        var three = new PluggySandboxClient.Movement(UUID.fromString("00000000-0000-4000-8000-000000000005"),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
        var cardPurchase = new PluggySandboxClient.Movement(UUID.fromString("00000000-0000-4000-8000-000000000006"),
                Optional.of(-3500L), Optional.of("BRL"), Optional.of("2026-06-14"), Optional.of("PENDING"), Optional.of("DEBIT"));
        var first = new PluggySandboxClient.Account(UUID.fromString("00000000-0000-4000-8000-000000000001"),
                Optional.of(0L), Optional.of("BRL"), List.of(one, two), Optional.of("BANK"));
        var second = new PluggySandboxClient.Account(UUID.fromString("00000000-0000-4000-8000-000000000002"),
                Optional.empty(), Optional.empty(), List.of(three, cardPurchase), Optional.of("CREDIT"));
        return new PluggySandboxClient.Snapshot(Instant.parse("2026-06-30T12:00:00Z"), List.of(first, second));
    }

    enum Mode { DISABLED, DEMO, SANDBOX }

    @FunctionalInterface
    interface Reader {
        PluggySandboxClient.Snapshot read(Runnable beforeSend);
    }

    record Configuration(Mode mode, Reader reader) {
        @Override public String toString() { return "Configuration[redacted]"; }
    }
    private record Consent(String owner, String sessionId, Instant issuedAt, Instant expiresAt) {
        @Override public String toString() { return "Consent[redacted]"; }
    }
    public record Status(boolean available, Mode mode, String consentExpiresAt) { }
    public record SnapshotView(Mode mode, String lastUpdatedAt, List<AccountView> accounts) {
        @Override public String toString() { return "SnapshotView[redacted]"; }
    }
    public record AccountView(int number, String balanceMinor, String currency, List<MovementView> movements, String type) {
        @Override public String toString() { return "AccountView[redacted]"; }
    }
    public record MovementView(String amountMinor, String currency, String date, String status, String type) {
        @Override public String toString() { return "MovementView[redacted]"; }
    }
}
