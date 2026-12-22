package br.com.acompanhamento.integration.pluggy;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Backend-only sandbox reader. No persistence, Spring registration or client-facing endpoint. */
public final class PluggySandboxClient {
    private static final int MAX_PAGES = 100;
    private static final int MAX_ITEMS = 10000;
    private static final int MAX_REQUESTS = 500;
    private final URI base;
    private final HttpClient http;
    private final Duration requestTimeout;
    private final int itemLimit;
    private final int requestLimit;
    private final Clock clock;
    private final ObjectMapper mapper = new ObjectMapper().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .enable(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    private PluggySandboxClient(URI base, Duration requestTimeout, int itemLimit, int requestLimit, Clock clock) {
        this.base = base;
        this.requestTimeout = requestTimeout;
        this.itemLimit = itemLimit;
        this.requestLimit = requestLimit;
        this.clock = clock;
        var builder = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NEVER);
        if ("http".equals(base.getScheme())) builder.proxy(java.net.ProxySelector.of(null));
        this.http = builder.build();
    }

    public static PluggySandboxClient create() {
        return new PluggySandboxClient(URI.create("https://api.pluggy.ai"), Duration.ofSeconds(10), MAX_ITEMS, MAX_REQUESTS, Clock.systemUTC());
    }

    static PluggySandboxClient forLoopbackTest(URI base) {
        return forLoopbackTest(base, Duration.ofSeconds(10));
    }

    static PluggySandboxClient forLoopbackTest(URI base, Duration timeout) {
        return forLoopbackTest(base, timeout, MAX_ITEMS, MAX_REQUESTS);
    }

    static PluggySandboxClient forLoopbackTest(URI base, Duration timeout, int itemLimit, int requestLimit) {
        return forLoopbackTest(base, timeout, itemLimit, requestLimit, Clock.systemUTC());
    }

    @SuppressWarnings("PMD.AvoidUsingHardCodedIP") // Literal loopback avoids DNS ambiguity in synthetic tests.
    static PluggySandboxClient forLoopbackTest(URI base, Duration timeout, int itemLimit, int requestLimit, Clock clock) {
        if (!"http".equals(base.getScheme()) || !("localhost".equals(base.getHost()) || "127.0.0.1".equals(base.getHost()))
                || base.getPort() < 1 || base.getUserInfo() != null || !base.getPath().isEmpty() || base.getQuery() != null || base.getFragment() != null
                || timeout == null || timeout.isZero() || timeout.isNegative() || itemLimit < 1 || itemLimit > MAX_ITEMS
                || requestLimit < 1 || requestLimit > MAX_REQUESTS) {
            throw new IllegalArgumentException("Test server must be a loopback origin");
        }
        return new PluggySandboxClient(base, timeout, itemLimit, requestLimit, java.util.Objects.requireNonNull(clock));
    }

    public Snapshot fetch(UUID itemId, String clientId, String clientSecret) {
        return fetch(itemId, clientId, clientSecret, () -> { });
    }

    Snapshot fetch(UUID itemId, String clientId, String clientSecret, Runnable beforeSend) {
        if (itemId == null || clientId == null || clientSecret == null || clientId.isBlank() || clientSecret.isBlank()) {
            throw new PluggyException("Missing configuration");
        }
        try {
            Budget budget = new Budget(itemLimit, requestLimit, beforeSend);
            String credentials = mapper.writeValueAsString(java.util.Map.of("clientId", clientId, "clientSecret", clientSecret));
            JsonNode auth = request("POST", "/auth", null, credentials, budget);
            String apiKey = requiredText(auth, "apiKey");
            JsonNode item = request("GET", "/items/" + itemId, apiKey, null, budget);
            if (!itemId.equals(requiredUuid(item, "id")) || !item.path("connector").path("isSandbox").isBoolean()
                    || !item.path("connector").path("isSandbox").booleanValue()
                    || !"UPDATED".equals(requiredText(item, "status"))
                    || !"SUCCESS".equals(requiredText(item, "executionStatus"))) {
                throw new PluggyException("Sandbox item is not ready");
            }
            Instant updated = Instant.parse(requiredText(item, "lastUpdatedAt"));
            budget.consentExpiresAt = optionalText(item, "consentExpiresAt").map(Instant::parse).orElse(null);
            requireConsentValid(budget);
            validateProducts(item);
            List<Account> accounts = accounts(itemId, apiKey, budget);
            requireConsentValid(budget);
            return new Snapshot(updated, accounts);
        } catch (PluggyException | SyntheticLoopbackFlow.FlowException ex) {
            throw ex;
        } catch (Exception ex) {
            if (ex instanceof InterruptedException) Thread.currentThread().interrupt();
            throw new PluggyException("Provider request or response failed");
        }
    }

    private void requireConsentValid(Budget budget) {
        if (budget.consentExpiresAt != null && !clock.instant().isBefore(budget.consentExpiresAt)) {
            throw new PluggyException("Sandbox consent expired");
        }
    }

    private static void validateProducts(JsonNode item) {
        Set<String> products = new HashSet<>();
        boolean declared = item.hasNonNull("products");
        if (declared) {
            for (JsonNode product : requiredArray(item, "products")) {
                if (!product.isTextual() || product.textValue().isBlank()) {
                    throw new PluggyException("Invalid product list");
                }
                products.add(product.textValue());
            }
            if (!products.contains("TRANSACTIONS") || !(products.contains("ACCOUNTS") || products.contains("CREDIT_CARDS"))) {
                throw new PluggyException("Required sandbox products unavailable");
            }
        }
        JsonNode details = item.get("statusDetail");
        if (details == null || details.isNull()) return;
        if (!details.isObject()) throw new PluggyException("Invalid product details");
        // /accounts covers both bank accounts and credit accounts. A card-only item is valid.
        boolean bankRequired = declared ? products.contains("ACCOUNTS") : !details.path("creditCards").isObject();
        validateProduct(details, "accounts", bankRequired);
        validateProduct(details, "creditCards", products.contains("CREDIT_CARDS"));
        validateProduct(details, "transactions", true);
    }

    private static void validateProduct(JsonNode details, String field, boolean required) {
        JsonNode product = details.get(field);
        if (product == null) return;
        if (product.isNull() && !required) return;
        if (!product.isObject()) throw new PluggyException("Sandbox product unavailable");
        JsonNode updated = product.get("isUpdated");
        if (updated != null && (!updated.isBoolean() || !updated.booleanValue())) {
            throw new PluggyException("Sandbox product not updated");
        }
        if (product.hasNonNull("warnings")) {
            for (JsonNode warning : requiredArray(product, "warnings")) {
                String code = optionalText(warning, "code").orElse("");
                if ("004".equals(code) || "005".equals(code)) {
                    throw new PluggyException("Sandbox product not updated");
                }
            }
        }
    }

    private List<Account> accounts(UUID itemId, String apiKey, Budget budget) throws IOException, InterruptedException {
        List<Account> accounts = new ArrayList<>();
        Set<UUID> seen = new HashSet<>();
        int page = 1;
        int expectedPages = -1;
        int expectedTotal = -1;
        do {
            JsonNode response = request("GET", "/accounts?itemId=" + itemId + "&page=" + page, apiKey, null, budget);
            int receivedPage = requiredInt(response, "page");
            int pages = requiredInt(response, "totalPages");
            int total = requiredInt(response, "total");
            if (receivedPage != page || pages < 0 || pages > MAX_PAGES || total < 0 || total > 50000
                    || (total > 0 && pages == 0) || (total == 0 && pages > 1)
                    || (page > 1 && (expectedPages != pages || expectedTotal != total))) {
                throw new PluggyException("Inconsistent account pagination");
            }
            expectedPages = pages;
            expectedTotal = total;
            for (JsonNode entry : requiredArray(response, "results")) {
                budget.item();
                UUID accountId = requiredUuid(entry, "id");
                if (!itemId.equals(requiredUuid(entry, "itemId")) || !seen.add(accountId)) {
                    throw new PluggyException("Invalid account identity");
                }
                accounts.add(new Account(accountId, amount(entry, "balance"), optionalText(entry, "currencyCode"),
                        transactions(accountId, apiKey, budget), optionalText(entry, "type")));
            }
            page++;
        } while (page <= expectedPages);
        if (accounts.size() != expectedTotal) throw new PluggyException("Incomplete account list");
        return List.copyOf(accounts);
    }

    private List<Movement> transactions(UUID accountId, String apiKey, Budget budget) throws IOException, InterruptedException {
        List<Movement> movements = new ArrayList<>();
        Set<String> cursors = new HashSet<>();
        Set<UUID> ids = new HashSet<>();
        String query = "?accountId=" + accountId;
        do {
            if (!cursors.add(query) || cursors.size() > MAX_PAGES) throw new PluggyException("Invalid pagination cursor");
            JsonNode response = request("GET", "/v2/transactions" + query, apiKey, null, budget);
            for (JsonNode entry : requiredArray(response, "results")) {
                budget.item();
                UUID id = requiredUuid(entry, "id");
                if (!accountId.equals(requiredUuid(entry, "accountId")) || !ids.add(id) || movements.size() >= 50000) {
                    throw new PluggyException("Invalid transaction identity");
                }
                movements.add(new Movement(id, amount(entry, "amount"), optionalText(entry, "currencyCode"),
                        optionalText(entry, "date"), optionalText(entry, "status"), optionalText(entry, "type")));
            }
            JsonNode next = response.get("next");
            if (next == null || (!next.isNull() && !next.isTextual())) throw new PluggyException("Missing pagination cursor");
            query = next.isNull() ? null : validateCursor(next.textValue(), accountId);
        } while (query != null);
        return List.copyOf(movements);
    }

    private static String validateCursor(String query, UUID accountId) {
        if (query.length() > 4096 || !query.startsWith("?") || query.contains("#")) {
            throw new PluggyException("Invalid pagination cursor");
        }
        String[] parts = query.substring(1).split("&", -1);
        boolean account = false;
        boolean after = false;
        for (String part : parts) {
            if (part.equals("accountId=" + accountId) && !account) account = true;
            else if (part.startsWith("after=") && part.length() > 6 && !after) after = true;
            else throw new PluggyException("Invalid pagination cursor");
        }
        if (!account || !after) throw new PluggyException("Invalid pagination cursor");
        return query;
    }

    private JsonNode request(String method, String path, String apiKey, String body, Budget budget) throws IOException, InterruptedException {
        budget.request();
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(base.toString() + path))
                .timeout(requestTimeout).header("Accept", "application/json");
        if (apiKey != null) builder.header("X-API-KEY", apiKey);
        if ("POST".equals(method)) builder.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body));
        else builder.GET();
        var request = builder.build();
        budget.beforeSend.run();
        requireConsentValid(budget);
        var pending = http.sendAsync(request, ignored -> new BoundedResponseBody());
        final HttpResponse<byte[]> response;
        try {
            response = pending.get(requestTimeout.toMillis(), java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (java.util.concurrent.TimeoutException | java.util.concurrent.ExecutionException error) {
            pending.cancel(true);
            throw new IOException("Provider request failed");
        } catch (InterruptedException error) {
            pending.cancel(true);
            throw error;
        }
        if (response.statusCode() != 200) throw new PluggyException("Provider rejected request");
        JsonNode json = mapper.readTree(response.body());
        if (json == null || !json.isObject()) throw new PluggyException("Invalid provider response");
        if (json.hasNonNull("error")) throw new PluggyException("Provider reported an error");
        return json;
    }

    private static final class Budget {
        private final int itemLimit;
        private final int requestLimit;
        private int items;
        private int requests;
        private Instant consentExpiresAt;
        private final Runnable beforeSend;
        Budget(int itemLimit, int requestLimit, Runnable beforeSend) {
            this.itemLimit = itemLimit;
            this.requestLimit = requestLimit;
            this.beforeSend = java.util.Objects.requireNonNull(beforeSend);
        }
        void item() { if (++items > itemLimit) throw new PluggyException("Item limit exceeded"); }
        void request() { if (++requests > requestLimit) throw new PluggyException("Request limit exceeded"); }
    }

    private static Iterable<JsonNode> requiredArray(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isArray()) throw new PluggyException("Incomplete provider response");
        return value;
    }

    private static String requiredText(JsonNode node, String field) {
        return optionalText(node, field).filter(value -> !value.isBlank()).orElseThrow(() -> new PluggyException("Incomplete provider response"));
    }

    private static Optional<String> optionalText(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) return Optional.empty();
        if (!value.isTextual()) throw new PluggyException("Invalid provider response");
        return Optional.of(value.textValue());
    }

    private static UUID requiredUuid(JsonNode node, String field) {
        try { return UUID.fromString(requiredText(node, field)); }
        catch (IllegalArgumentException ex) { throw new PluggyException("Invalid provider identity"); }
    }

    private static int requiredInt(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isIntegralNumber() || !value.canConvertToInt()) throw new PluggyException("Invalid provider response");
        return value.intValue();
    }

    private static Optional<Long> amount(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) return Optional.empty();
        if (!value.isNumber() || !"BRL".equals(optionalText(node, "currencyCode").orElse(null))) {
            throw new PluggyException("Amount requires explicit BRL currency");
        }
        try { return Optional.of(value.decimalValue().movePointRight(2).longValueExact()); }
        catch (ArithmeticException ex) { throw new PluggyException("Invalid monetary amount"); }
    }

    public record Snapshot(Instant lastUpdatedAt, List<Account> accounts) {
        public Snapshot { accounts = List.copyOf(accounts); }
        @Override public String toString() { return "Snapshot[redacted]"; }
    }
    public record Account(UUID id, Optional<Long> balanceMinor, Optional<String> currency, List<Movement> transactions,
            Optional<String> type) {
        public Account {
            transactions = List.copyOf(transactions);
            type = type.filter(value -> "BANK".equals(value) || "CREDIT".equals(value));
        }
        public Account(UUID id, Optional<Long> balanceMinor, Optional<String> currency, List<Movement> transactions) {
            this(id, balanceMinor, currency, transactions, Optional.empty());
        }
        @Override public String toString() { return "Account[redacted]"; }
    }
    public record Movement(UUID id, Optional<Long> amountMinor, Optional<String> currency, Optional<String> date, Optional<String> status,
            Optional<String> type) {
        public Movement {
            type = type.filter(value -> "DEBIT".equals(value) || "CREDIT".equals(value));
        }
        public Movement(UUID id, Optional<Long> amountMinor, Optional<String> currency, Optional<String> date, Optional<String> status) {
            this(id, amountMinor, currency, date, status, Optional.empty());
        }
        @Override public String toString() { return "Movement[redacted]"; }
    }
    public static final class PluggyException extends RuntimeException {
        private static final long serialVersionUID = 1L;
        PluggyException(String reason) { super(reason); }
    }
}
