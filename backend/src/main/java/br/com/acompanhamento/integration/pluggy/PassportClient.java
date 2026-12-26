package br.com.acompanhamento.integration.pluggy;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.LongSupplier;

/** Reads one explicitly selected Open Finance item, without changing it or persisting data. */
public final class PassportClient {
    private static final Map<String, Integer> CONNECTORS = Map.of("btg", 675, "rico", 605, "xp", 602);
    private static final int MAX_ACCOUNTS = 10;
    private static final int MAX_PER_ACCOUNT = 200;
    private static final int MAX_MOVEMENTS = 1000;
    private static final int MAX_PAGES = 20;
    private static final int MAX_REQUESTS = 120;
    private static final long MAX_SOURCE_NANOS = Duration.ofSeconds(25).toNanos();
    private final URI base;
    private final Duration timeout;
    private final Clock clock;
    private final LongSupplier nanoTime;
    private final HttpClient http;
    private final ObjectMapper mapper = new ObjectMapper().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .enable(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    private PassportClient(URI base, Duration timeout, Clock clock, LongSupplier nanoTime) {
        this.base = base;
        this.timeout = timeout;
        this.clock = clock;
        this.nanoTime = nanoTime;
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
                .proxy(ProxySelector.of(null)).followRedirects(HttpClient.Redirect.NEVER).build();
    }

    public static PassportClient create() {
        return new PassportClient(URI.create("https://api.pluggy.ai"), Duration.ofSeconds(10), Clock.systemUTC(), System::nanoTime);
    }

    static PassportClient forLoopbackTest(URI base, Duration timeout, Clock clock) {
        return forLoopbackTest(base, timeout, clock, System::nanoTime);
    }

    @SuppressWarnings("PMD.AvoidUsingHardCodedIP") // Only the literal loopback can exercise the test transport.
    static PassportClient forLoopbackTest(URI base, Duration timeout, Clock clock, LongSupplier nanoTime) {
        if (base == null || !"http".equals(base.getScheme()) || !"127.0.0.1".equals(base.getHost())
                || base.getPort() < 1 || base.getUserInfo() != null || !base.getPath().isEmpty()
                || base.getQuery() != null || base.getFragment() != null || timeout == null || timeout.isNegative()
                || timeout.isZero() || timeout.compareTo(Duration.ofSeconds(10)) > 0 || clock == null || nanoTime == null) {
            throw new IllegalArgumentException("Test origin must be literal loopback");
        }
        return new PassportClient(base, timeout, clock, nanoTime);
    }

    public Snapshot fetch(String bank, UUID itemId, String clientId, String clientSecret, Runnable check) {
        if (check == null) throw failure("Missing configuration");
        requireConfiguration(bank, itemId, clientId, clientSecret);
        try {
            Budget budget = new Budget(check, nanoTime);
            String apiKey = authenticate(clientId, clientSecret, budget);
            Authorization before = authorization(bank, itemId, apiKey, budget);
            budget.expiresAt = before.expiresAt();
            LocalDate end = LocalDate.now(clock.withZone(ZoneId.of("America/Sao_Paulo")));
            LocalDate start = end.minusDays(29);
            List<Account> accounts = accounts(bank, itemId, apiKey, budget, before.products(), start, end);
            if (!before.equals(authorization(bank, itemId, apiKey, budget))) throw failure("Authorization or item changed");
            check.run();
            requireValid(budget.expiresAt);
            Snapshot snapshot = new Snapshot(before.updatedAt(), start, end, accounts);
            budget.remainingNanos();
            return snapshot;
        } catch (ReadFailure error) {
            throw error;
        } catch (Exception error) {
            if (error instanceof InterruptedException) Thread.currentThread().interrupt();
            throw failure("Read unavailable");
        }
    }

    /** Checks current provider metadata without retrieving accounts or transactions. */
    Access checkAccess(String bank, UUID itemId, String clientId, String clientSecret) {
        try {
            requireConfiguration(bank, itemId, clientId, clientSecret);
            Budget budget = new Budget(() -> { }, nanoTime);
            String apiKey = authenticate(clientId, clientSecret, budget);
            Authorization current = authorization(bank, itemId, apiKey, budget);
            budget.remainingNanos();
            requireValid(current.expiresAt());
            Set<String> products = current.products();
            if (products.contains("ACCOUNTS") && products.contains("CREDIT_CARDS")) return Access.BOTH;
            return products.contains("ACCOUNTS") ? Access.ACCOUNT : Access.CARD;
        } catch (ReadFailure error) {
            return switch (error.nextStep()) {
                case CONSENT -> Access.CONSENT;
                case CONNECTION -> Access.CONNECTION;
                case TRY_LATER -> Access.TRY_LATER;
                case null -> Access.UNAVAILABLE;
            };
        } catch (Exception error) {
            if (error instanceof InterruptedException) Thread.currentThread().interrupt();
            return Access.UNAVAILABLE;
        }
    }

    private void requireConfiguration(String bank, UUID itemId, String clientId, String clientSecret) {
        if (bank == null || !CONNECTORS.containsKey(bank) || itemId == null || !credential(clientId)
                || !credential(clientSecret)) throw failure("Missing configuration");
        if ("http".equals(base.getScheme()) && (!"synthetic-id".equals(clientId) || !"synthetic-secret".equals(clientSecret))) {
            throw failure("Test configuration must be synthetic");
        }
    }

    private String authenticate(String clientId, String clientSecret, Budget budget) throws IOException, InterruptedException {
        String credentials = mapper.writeValueAsString(Map.of("clientId", clientId, "clientSecret", clientSecret));
        return text(request("/auth", null, credentials, budget), "apiKey");
    }

    private static boolean credential(String value) {
        return value != null && !value.isBlank() && value.length() <= 512;
    }

    private Authorization authorization(String bank, UUID itemId, String apiKey, Budget budget) throws IOException, InterruptedException {
        JsonNode item = request("/items/" + itemId, apiKey, null, budget);
        JsonNode connector = item.path("connector");
        if (!itemId.equals(uuid(item, "id")) || !connector.path("isOpenFinance").isBoolean()
                || !connector.path("isSandbox").isBoolean()) {
            throw failure("Invalid item");
        }
        int connectorId = integer(connector, "id");
        String status = text(item, "status"), executionStatus = text(item, "executionStatus");
        if (connectorId != CONNECTORS.get(bank) || !connector.path("isOpenFinance").booleanValue()
                || connector.path("isSandbox").booleanValue()) {
            throw failure("Item unavailable", NextStep.CONNECTION);
        }
        if ("LOGIN_ERROR".equals(status) && "USER_AUTHORIZATION_EXPIRED".equals(executionStatus)) {
            throw failure("Consent expired", NextStep.CONSENT);
        }
        if (!"UPDATED".equals(status) || !"SUCCESS".equals(executionStatus)) {
            throw failure("Item unavailable", NextStep.CONNECTION);
        }
        JsonNode pending = item.get("hasResourcesPendingAuthorization");
        if (pending != null && !pending.isNull()) {
            if (!pending.isBoolean()) throw failure("Invalid resource authorization");
            if (pending.booleanValue()) throw failure("Resource authorization incomplete", NextStep.CONSENT);
        }
        Instant updatedAt = Instant.parse(text(item, "lastUpdatedAt"));
        if (updatedAt.isAfter(clock.instant())) throw failure("Invalid item update date");
        Instant itemExpiry = optionalInstant(item, "consentExpiresAt");
        requireValid(itemExpiry);
        budget.expiresAt = earliest(budget.expiresAt, itemExpiry);
        Set<String> itemProducts = products(item);
        requireAccountProducts(itemProducts);
        checkProductDetails(item, itemProducts);

        List<JsonNode> records = numberedPages("/consents?itemId=" + itemId, apiKey, budget, 200);
        Consent latest = latestConsent(records, itemId);
        requireValid(latest.expiresAt());
        budget.expiresAt = earliest(budget.expiresAt, latest.expiresAt());
        requireValid(budget.expiresAt);
        Set<String> allowed = new HashSet<>(itemProducts);
        allowed.retainAll(latest.products());
        requireAccountProducts(allowed);
        if (allowed.contains("ACCOUNTS") && !permitsAccounts(latest.permissions(), "ACCOUNTS")
                || allowed.contains("CREDIT_CARDS") && !permitsAccounts(latest.permissions(), "CREDIT_CARDS")) {
            throw failure("Consent permissions unavailable", NextStep.CONSENT);
        }
        return new Authorization(updatedAt, latest.id(), latest.createdAt(), itemExpiry, latest.expiresAt(),
                itemProducts, latest.products(), latest.permissions(), Set.copyOf(allowed));
    }

    private static boolean permitsAccounts(Set<String> permissions, String group) {
        return permissions.contains(group + "_ALL")
                || permissions.contains(group + "_LIST") && permissions.contains(group + "_TRANSACTIONS");
    }

    private Consent latestConsent(List<JsonNode> records, UUID itemId) {
        Consent latest = null;
        Set<UUID> ids = new HashSet<>();
        Set<Instant> dates = new HashSet<>();
        for (JsonNode entry : records) {
            UUID id = uuid(entry, "id");
            if (!itemId.equals(uuid(entry, "itemId")) || !ids.add(id)
                    || !entry.has("expiresAt") || !entry.has("revokedAt")) throw failure("Invalid consent");
            Instant createdAt = Instant.parse(text(entry, "createdAt"));
            if (createdAt.isAfter(clock.instant())) throw failure("Invalid consent date");
            if (!dates.add(createdAt)) throw failure("Ambiguous consent");
            Consent candidate = new Consent(id, createdAt, optionalInstant(entry, "expiresAt"),
                    optionalInstant(entry, "revokedAt"), products(entry),
                    entry.hasNonNull("openFinancePermissionsGranted") ? strings(entry, "openFinancePermissionsGranted") : Set.of());
            if (latest == null || createdAt.isAfter(latest.createdAt())) latest = candidate;
        }
        if (latest == null || latest.revokedAt() != null) throw failure("Consent unavailable", NextStep.CONSENT);
        return latest;
    }

    private static Set<String> products(JsonNode value) {
        return strings(value, "products");
    }

    private static Set<String> strings(JsonNode value, String field) {
        Set<String> result = new HashSet<>();
        for (JsonNode entry : array(value, field)) {
            if (!entry.isTextual() || entry.textValue().isBlank() || !result.add(entry.textValue())) throw failure("Invalid product scope");
        }
        return Set.copyOf(result);
    }

    private static void requireAccountProducts(Set<String> products) {
        if (!products.contains("TRANSACTIONS") || !(products.contains("ACCOUNTS") || products.contains("CREDIT_CARDS"))) {
            throw failure("Financial products unavailable", NextStep.CONSENT);
        }
    }

    private static void checkProductDetails(JsonNode item, Set<String> products) {
        JsonNode details = item.get("statusDetail");
        if (details == null || details.isNull()) return;
        if (!details.isObject()) throw failure("Invalid product details");
        checkProduct(details, "transactions", true);
        checkProduct(details, "accounts", products.contains("ACCOUNTS"));
        checkProduct(details, "creditCards", products.contains("CREDIT_CARDS"));
    }

    private static void checkProduct(JsonNode details, String field, boolean applicable) {
        JsonNode product = details.get(field);
        if (product == null || product.isNull() && !applicable) return;
        if (!product.isObject() || product.has("isUpdated") && (!product.path("isUpdated").isBoolean()
                || !product.path("isUpdated").booleanValue())) throw failure("Product unavailable");
        JsonNode warnings = product.get("warnings");
        if (warnings != null && !warnings.isNull() && (!warnings.isArray() || !warnings.isEmpty())) {
            throw failure("Product warnings require review");
        }
    }

    private List<Account> accounts(String bank, UUID itemId, String apiKey, Budget budget, Set<String> products,
            LocalDate start, LocalDate end) throws IOException, InterruptedException, NoSuchAlgorithmException {
        List<JsonNode> entries = numberedPages("/accounts?itemId=" + itemId, apiKey, budget, MAX_ACCOUNTS);
        Set<UUID> seen = new HashSet<>();
        Set<String> keys = new HashSet<>();
        List<Account> accounts = new ArrayList<>();
        for (JsonNode entry : entries) {
            UUID id = uuid(entry, "id");
            if (!itemId.equals(uuid(entry, "itemId")) || !seen.add(id) || !"BRL".equals(text(entry, "currencyCode"))) {
                throw failure("Invalid account");
            }
            boolean card = switch (text(entry, "type")) {
                case "BANK" -> false;
                case "CREDIT" -> true;
                default -> throw failure("Account type unavailable");
            };
            String subtype = text(entry, "subtype");
            if (card ? !"CREDIT_CARD".equals(subtype) : !Set.of("CHECKING_ACCOUNT", "SAVINGS_ACCOUNT").contains(subtype)) {
                throw failure("Account subtype unavailable");
            }
            if (!products.contains(card ? "CREDIT_CARDS" : "ACCOUNTS")) {
                throw failure("Account consent unavailable", NextStep.CONSENT);
            }
            String key = "account_" + hash("clara-passport-account-v1", bank, id.toString());
            if (!keys.add(key)) throw failure("Repeated account");
            accounts.add(transactions(bank, key, id, card, apiKey, budget, start, end));
        }
        return accounts;
    }

    private List<JsonNode> numberedPages(String path, String apiKey, Budget budget, int limit) throws IOException, InterruptedException {
        List<JsonNode> rows = new ArrayList<>();
        int pages = 1;
        int total = -1;
        for (int page = 1; page <= Math.max(1, pages); page++) {
            JsonNode response = request(path + (page == 1 ? "" : "&page=" + page), apiKey, null, budget);
            int receivedPages = integer(response, "totalPages"), receivedTotal = integer(response, "total");
            if (integer(response, "page") != page || receivedPages < 0 || receivedPages > MAX_PAGES
                    || receivedTotal < 0 || receivedTotal > limit || receivedTotal > 0 && receivedPages == 0
                    || receivedTotal == 0 && receivedPages > 1 || page > 1 && (pages != receivedPages || total != receivedTotal)) {
                throw failure("Incomplete page sequence");
            }
            pages = receivedPages;
            total = receivedTotal;
            for (JsonNode entry : array(response, "results")) {
                if (rows.size() >= total) throw failure("Item limit exceeded");
                rows.add(entry);
            }
        }
        if (rows.size() != total) throw failure("Incomplete item list");
        return rows;
    }

    private Account transactions(String bank, String key, UUID accountId, boolean card, String apiKey, Budget budget,
            LocalDate start, LocalDate end) throws IOException, InterruptedException, NoSuchAlgorithmException {
        List<Movement> movements = new ArrayList<>();
        Set<String> cursors = new HashSet<>();
        Set<UUID> seen = new HashSet<>();
        int pending = 0;
        String filters = "accountId=" + accountId + "&dateFrom=" + start + "&dateTo=" + end;
        String query = "?" + filters;
        while (query != null) {
            if (!cursors.add(query) || cursors.size() > MAX_PAGES) throw failure("Invalid transaction pagination");
            JsonNode response = request("/v2/transactions" + query, apiKey, null, budget);
            for (JsonNode entry : array(response, "results")) {
                UUID id = uuid(entry, "id");
                if (!accountId.equals(uuid(entry, "accountId")) || !seen.add(id) || seen.size() > MAX_PER_ACCOUNT
                        || ++budget.movements > MAX_MOVEMENTS || !"BRL".equals(text(entry, "currencyCode"))) {
                    throw failure("Invalid transaction or limit exceeded");
                }
                LocalDate date = date(text(entry, "date"));
                if (date.isBefore(start) || date.isAfter(end)) throw failure("Transaction outside requested dates");
                switch (text(entry, "status")) {
                    case "PENDING" -> pending++;
                    case "POSTED" -> movements.add(movement(bank, accountId, card, id, date, entry));
                    default -> throw failure("Unknown transaction status");
                }
            }
            JsonNode next = response.get("next");
            if (next == null || !next.isNull() && !next.isTextual()) throw failure("Invalid cursor");
            query = next.isNull() ? null : cursor(next.textValue(), filters);
        }
        return new Account(key, card, movements, pending);
    }

    private static Movement movement(String bank, UUID accountId, boolean card, UUID id, LocalDate date, JsonNode entry) throws NoSuchAlgorithmException {
        String type = text(entry, "type");
        if (!"DEBIT".equals(type) && !"CREDIT".equals(type)) throw failure("Unknown movement type");
        String rawDescription = text(entry, "description");
        String description = rawDescription.replace(',', ' ').replace('"', '\'').strip();
        if (description.isBlank() || description.length() > 120 || rawDescription.chars()
                .anyMatch(character -> character < 32 || character >= 127 && character <= 159)) {
            throw failure("Description unavailable for review");
        }
        JsonNode value = entry.get("amount");
        if (value == null || !value.isNumber()) throw failure("Invalid amount");
        int sign = value.decimalValue().signum();
        boolean positive = card ? "DEBIT".equals(type) : "CREDIT".equals(type);
        if (sign == 0 || (sign > 0) != positive) throw failure("Amount direction inconsistent");
        long minor = value.decimalValue().abs().movePointRight(2).longValueExact();
        if (minor < 1 || minor > 99_999_999_999L) throw failure("Amount outside supported range");
        String key = (card ? "ofx_card_" : "ofx_") + hash("clara-passport-movement-v1", bank, accountId.toString(), id.toString());
        return new Movement(key, date.toString(), description, ("DEBIT".equals(type) ? "-" : "") + minor, type);
    }

    private static LocalDate date(String value) {
        LocalDate result = value.length() == 10 ? LocalDate.parse(value) : OffsetDateTime.parse(value).toLocalDate();
        if (result.getYear() < 1 || result.getYear() > 9998) throw failure("Invalid transaction date");
        return result;
    }

    private static String cursor(String query, String expectedFilters) {
        if (query.length() > 4096 || !query.startsWith("?") || query.contains("#")) throw failure("Invalid cursor");
        String[] scope = expectedFilters.split("&");
        Set<String> missing = new HashSet<>(List.of(scope));
        String after = null;
        for (String part : query.substring(1).split("&", -1)) {
            if (missing.remove(part)) continue;
            if (after == null && part.startsWith("after=") && part.substring(6).matches("[A-Za-z0-9._%+/=-]+")) {
                after = part;
            } else throw failure("Invalid cursor filters");
        }
        // A compact cursor repeats the account but neither date. Always rebuild from the original scope.
        if (after == null || !missing.isEmpty() && !missing.equals(Set.of(scope[1], scope[2]))) {
            throw failure("Incomplete cursor");
        }
        String next = "?" + expectedFilters + "&" + after;
        if (next.length() > 4096) throw failure("Invalid cursor");
        return next;
    }

    private JsonNode request(String path, String apiKey, String credentials, Budget budget) throws IOException, InterruptedException {
        if (++budget.requests > MAX_REQUESTS) throw failure("Request limit exceeded");
        var builder = HttpRequest.newBuilder(URI.create(base.toString() + path)).header("Accept", "application/json");
        if (credentials != null) builder.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(credentials));
        else builder.header("X-API-KEY", apiKey).GET();
        budget.check.run();
        requireValid(budget.expiresAt);
        var request = builder.timeout(Duration.ofNanos(requestNanos(budget))).build();
        budget.remainingNanos();
        var future = http.sendAsync(request, ignored -> new BoundedResponseBody());
        HttpResponse<byte[]> response;
        try {
            response = future.get(requestNanos(budget), TimeUnit.NANOSECONDS);
        } catch (TimeoutException | ExecutionException error) {
            future.cancel(true);
            throw failure("Provider request failed");
        } catch (InterruptedException | ReadFailure error) {
            future.cancel(true);
            throw error;
        }
        budget.remainingNanos();
        if (response.statusCode() != 200) throw rejectedRequest(path, response.statusCode());
        JsonNode body = mapper.readTree(response.body());
        if (body == null || !body.isObject() || body.hasNonNull("error")) throw failure("Invalid provider response");
        budget.remainingNanos();
        return body;
    }

    private long requestNanos(Budget budget) {
        return Math.min(timeout.toNanos(), budget.remainingNanos());
    }

    private void requireValid(Instant expiresAt) {
        if (expiresAt != null && !clock.instant().isBefore(expiresAt)) throw failure("Consent expired", NextStep.CONSENT);
    }

    private static ReadFailure rejectedRequest(String path, int status) {
        if (status == 429 || status >= 500 && status < 600) return failure("Provider request rejected", NextStep.TRY_LATER);
        if (status == 404 && path.startsWith("/items/")) return failure("Provider request rejected", NextStep.CONNECTION);
        return failure("Provider request rejected");
    }

    private static Instant earliest(Instant first, Instant second) {
        if (first == null) return second;
        if (second == null) return first;
        return first.isBefore(second) ? first : second;
    }

    private static Instant optionalInstant(JsonNode value, String field) {
        return value.hasNonNull(field) ? Instant.parse(text(value, field)) : null;
    }

    private static Iterable<JsonNode> array(JsonNode value, String field) {
        if (!value.path(field).isArray()) throw failure("Missing provider list");
        return value.path(field);
    }

    private static String text(JsonNode value, String field) {
        JsonNode entry = value.get(field);
        if (entry == null || !entry.isTextual() || entry.textValue().isBlank()) throw failure("Missing provider field");
        return entry.textValue();
    }

    private static UUID uuid(JsonNode value, String field) {
        String raw = text(value, field);
        UUID id = UUID.fromString(raw);
        if (!id.toString().equalsIgnoreCase(raw)) throw failure("Invalid provider identity");
        return id;
    }

    private static int integer(JsonNode value, String field) {
        JsonNode entry = value.get(field);
        if (entry == null || !entry.isIntegralNumber() || !entry.canConvertToInt()) throw failure("Invalid provider number");
        return entry.intValue();
    }

    private static String hash(String... parts) throws NoSuchAlgorithmException {
        byte[] bytes = MessageDigest.getInstance("SHA-256").digest(String.join("\0", parts).getBytes(StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(bytes, 0, 16);
    }

    private record Consent(UUID id, Instant createdAt, Instant expiresAt, Instant revokedAt, Set<String> products,
            Set<String> permissions) {
        @Override public String toString() { return "Consent[redacted]"; }
    }
    private record Authorization(Instant updatedAt, UUID consentId, Instant createdAt, Instant itemExpiry, Instant consentExpiry,
            Set<String> itemProducts, Set<String> consentProducts, Set<String> permissions, Set<String> products) {
        Instant expiresAt() { return earliest(itemExpiry, consentExpiry); }
        @Override public String toString() { return "Authorization[redacted]"; }
    }
    private static final class Budget {
        private final Runnable check;
        private final LongSupplier nanoTime;
        private final long startedAt;
        private int requests;
        private int movements;
        private Instant expiresAt;
        Budget(Runnable check, LongSupplier nanoTime) {
            this.check = Objects.requireNonNull(check);
            this.nanoTime = nanoTime;
            this.startedAt = nanoTime.getAsLong();
        }

        long remainingNanos() {
            long elapsed = nanoTime.getAsLong() - startedAt;
            if (elapsed >= MAX_SOURCE_NANOS) throw failure("Source duration exceeded");
            return MAX_SOURCE_NANOS - elapsed;
        }
    }

    public record Snapshot(Instant updatedAt, LocalDate from, LocalDate to, List<Account> accounts) {
        public Snapshot {
            Objects.requireNonNull(updatedAt);
            Objects.requireNonNull(from);
            Objects.requireNonNull(to);
            accounts = List.copyOf(accounts);
        }
        @Override public String toString() { return "Snapshot[redacted]"; }
    }
    public record Account(String key, boolean card, List<Movement> movements, int pending) {
        public Account { movements = List.copyOf(movements); }
        @Override public String toString() { return "Account[redacted]"; }
    }
    public record Movement(String id, String date, String description, String amountMinor, String type) {
        @Override public String toString() { return "Movement[redacted]"; }
    }
    public enum NextStep { CONSENT, CONNECTION, TRY_LATER }
    enum Access { ACCOUNT, CARD, BOTH, CONSENT, CONNECTION, TRY_LATER, UNAVAILABLE }

    static final class ReadFailure extends RuntimeException {
        private static final long serialVersionUID = 1L;
        private final NextStep nextStep;
        ReadFailure(String message, NextStep nextStep) {
            super(message);
            this.nextStep = nextStep;
        }
        NextStep nextStep() { return nextStep; }
    }
    private static ReadFailure failure(String reason) { return new ReadFailure(reason, null); }
    private static ReadFailure failure(String reason, NextStep nextStep) { return new ReadFailure(reason, nextStep); }
}
