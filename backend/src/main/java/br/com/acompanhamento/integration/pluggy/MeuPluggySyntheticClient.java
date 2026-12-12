package br.com.acompanhamento.integration.pluggy;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Flow;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Synthetic personal contract, restricted to literal loopback and fixed fictitious credentials. */
final class MeuPluggySyntheticClient {
    private static final int MAX_BYTES = 1_048_576;
    private static final int MAX_PAGES = 100;
    private static final int MAX_ITEMS = 10000;
    private static final int MAX_REQUESTS = 500;
    private final URI base;
    private final HttpClient http;
    private final Duration requestTimeout;
    private final java.time.Clock clock;
    private final int itemLimit;
    private final int requestLimit;
    private final ObjectMapper mapper = new ObjectMapper().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .enable(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    private MeuPluggySyntheticClient(URI base, Duration requestTimeout, int itemLimit, int requestLimit, java.time.Clock clock) {
        this.base = base;
        this.clock = clock;
        this.requestTimeout = requestTimeout;
        this.itemLimit = itemLimit;
        this.requestLimit = requestLimit;
        var builder = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NEVER);
        if ("http".equals(base.getScheme())) builder.proxy(java.net.ProxySelector.of(null));
        this.http = builder.build();
    }

    @SuppressWarnings("PMD.AvoidUsingHardCodedIP") // Literal loopback prevents DNS and remote access.
    static MeuPluggySyntheticClient forLoopbackTest(URI base, Duration timeout, java.time.Clock clock) {
        return forLoopbackTest(base, timeout, clock, MAX_ITEMS, MAX_REQUESTS);
    }

    @SuppressWarnings("PMD.AvoidUsingHardCodedIP") // Literal loopback prevents DNS and remote access.
    static MeuPluggySyntheticClient forLoopbackTest(URI base, Duration timeout, java.time.Clock clock,
                                                    int itemLimit, int requestLimit) {
        if (base == null || !"http".equals(base.getScheme()) || !"127.0.0.1".equals(base.getHost())
                || base.getPort() < 1 || base.getUserInfo() != null || !base.getPath().isEmpty()
                || base.getQuery() != null || base.getFragment() != null || clock == null
                || itemLimit < 1 || itemLimit > MAX_ITEMS || requestLimit < 1 || requestLimit > MAX_REQUESTS
                || timeout == null || timeout.isZero() || timeout.isNegative() || timeout.compareTo(Duration.ofSeconds(10)) > 0) {
            throw new IllegalArgumentException("Synthetic server must be literal loopback");
        }
        return new MeuPluggySyntheticClient(base, timeout, itemLimit, requestLimit, clock);
    }

    public Snapshot fetch(UUID itemId, String clientId, String clientSecret) {
        return fetch(itemId, clientId, clientSecret, () -> { });
    }

    Snapshot fetch(UUID itemId, String clientId, String clientSecret, Runnable beforeSend) {
        if (itemId == null || !"synthetic-id".equals(clientId) || !"synthetic-secret".equals(clientSecret)) {
            throw new PluggyException("Missing configuration");
        }
        try {
            Budget budget = new Budget(itemLimit, requestLimit, beforeSend);
            String credentials = mapper.writeValueAsString(java.util.Map.of("clientId", clientId, "clientSecret", clientSecret));
            JsonNode auth = request("POST", "/auth", null, credentials, budget);
            String apiKey = requiredText(auth, "apiKey");
            JsonNode item = request("GET", "/items/" + itemId, apiKey, null, budget);
            if (!itemId.equals(requiredUuid(item, "id"))) throw new PluggyException("Invalid provider identity");
            if ("USER_AUTHORIZATION_EXPIRED".equals(item.path("executionStatus").asText())) {
                throw new PluggyException("Personal authorization expired");
            }
            if (!"UPDATED".equals(requiredText(item, "status"))
                    || !"SUCCESS".equals(requiredText(item, "executionStatus"))) {
                throw new PluggyException("Personal item is not ready");
            }
            Instant expires = Instant.parse(requiredText(item, "consentExpiresAt"));
            if (!clock.instant().isBefore(expires)) throw new PluggyException("Personal authorization unavailable");
            budget.expires = expires;
            Instant updated = Instant.parse(requiredText(item, "lastUpdatedAt"));
            List<Account> accounts = accounts(itemId, apiKey, budget);
            if (!clock.instant().isBefore(expires)) throw new PluggyException("Personal authorization unavailable");
            return new Snapshot(updated, expires, false, accounts);
        } catch (PluggyException | SyntheticLoopbackFlow.FlowException ex) {
            throw ex;
        } catch (Exception ex) {
            if (ex instanceof InterruptedException) Thread.currentThread().interrupt();
            throw new PluggyException("Provider request or response failed");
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
                accounts.add(new Account(accountId, optionalText(entry, "type"), amount(entry, "balance"), optionalText(entry, "currencyCode"),
                        transactions(accountId, apiKey, budget)));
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
                        optionalText(entry, "date"), optionalText(entry, "status")));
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
        if (budget.expires != null && !clock.instant().isBefore(budget.expires)) {
            throw new PluggyException("Personal authorization unavailable");
        }
        var pending = http.sendAsync(request, ignored -> new BoundedBody());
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
        if ("USER_AUTHORIZATION_EXPIRED".equals(json.path("error").path("code").asText())) {
            throw new PluggyException("Personal authorization expired");
        }
        if (json.hasNonNull("error")) throw new PluggyException("Provider reported an error");
        return json;
    }

    private static final class Budget {
        private final int itemLimit;
        private final int requestLimit;
        private int items;
        private int requests;
        private final Runnable beforeSend;
        private Instant expires;
        Budget(int itemLimit, int requestLimit, Runnable beforeSend) {
            this.itemLimit = itemLimit;
            this.requestLimit = requestLimit;
            this.beforeSend = java.util.Objects.requireNonNull(beforeSend);
        }
        void item() { if (++items > itemLimit) throw new PluggyException("Item limit exceeded"); }
        void request() { if (++requests > requestLimit) throw new PluggyException("Request limit exceeded"); }
    }

    private static final class BoundedBody implements HttpResponse.BodySubscriber<byte[]> {
        private final CompletableFuture<byte[]> result = new CompletableFuture<>();
        private final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        private Flow.Subscription subscription;

        @Override public CompletionStage<byte[]> getBody() { return result; }
        @Override public void onSubscribe(Flow.Subscription value) {
            subscription = value;
            value.request(1);
        }
        @Override public void onNext(List<ByteBuffer> buffers) {
            for (ByteBuffer part : buffers) {
                if (part.remaining() > MAX_BYTES - buffer.size()) {
                    subscription.cancel();
                    result.completeExceptionally(new IOException("Provider response too large"));
                    return;
                }
                byte[] bytes = new byte[part.remaining()];
                part.get(bytes);
                buffer.writeBytes(bytes);
            }
            subscription.request(1);
        }
        @Override public void onError(Throwable error) { result.completeExceptionally(error); }
        @Override public void onComplete() { result.complete(buffer.toByteArray()); }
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

    record Snapshot(Instant lastUpdatedAt, Instant consentExpiresAt, boolean complete, List<Account> accounts) {
        public Snapshot { accounts = List.copyOf(accounts); }
        @Override public String toString() { return "Snapshot[redacted]"; }
    }
    record Account(UUID id, Optional<String> type, Optional<Long> balanceMinor, Optional<String> currency, List<Movement> transactions) {
        public Account { transactions = List.copyOf(transactions); }
        @Override public String toString() { return "Account[redacted]"; }
    }
    record Movement(UUID id, Optional<Long> amountMinor, Optional<String> currency, Optional<String> date, Optional<String> status) {
        @Override public String toString() { return "Movement[redacted]"; }
    }
    static final class PluggyException extends RuntimeException {
        private static final long serialVersionUID = 1L;
        PluggyException(String reason) { super(reason); }
    }
}
