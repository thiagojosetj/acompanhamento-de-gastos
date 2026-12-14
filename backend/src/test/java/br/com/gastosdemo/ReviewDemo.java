package br.com.gastosdemo;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.CookieManager;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.boot.web.servlet.context.AnnotationConfigServletWebServerApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.support.StandardServletEnvironment;

/** Test-classpath entry point only. No SpringApplication, component scan or installation properties. */
public final class ReviewDemo {
    private static final Set<String> ALLOWED = Set.of("SystemRoot", "Path", "TEMP", "TMP",
            "REVIEW_PORT", "REVIEW_GATE", "REVIEW_DB_SECRET", "REVIEW_PASSWORD", "REVIEW_SMOKE");

    private ReviewDemo() { }

    record Settings(int port, String gate, String dbSecret, String password, boolean smoke) {
        @Override public String toString() { return "Settings[redacted]"; }
    }

    public static void main(String[] args) {
        try {
            launch(args, System.getenv(), settings -> {
                try (var server = open(settings)) {
                    if (settings.smoke()) {
                        probe(address(server), settings.password());
                        System.out.println("Ensaio local verificado.");
                    } else {
                        System.out.println("Revisão de capturas fictícias. Abra no navegador local " + address(server));
                        System.out.println("Entre como demo com a senha temporária do ensaio.");
                        System.out.println("Pressione ENTER para encerrar e descartar o ensaio.");
                        new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8)).readLine();
                    }
                } catch (IOException e) {
                    throw new IllegalStateException("Local I/O failed");
                }
                return true;
            });
        } catch (RuntimeException e) {
            System.err.println("Não foi possível validar ou iniciar o ensaio local.");
            System.exit(1);
        }
    }

    static <T> T launch(String[] args, Map<String, String> env, Function<Settings, T> start) {
        String port = env.getOrDefault("REVIEW_PORT", "");
        String gate = env.getOrDefault("REVIEW_GATE", "");
        String dbSecret = env.getOrDefault("REVIEW_DB_SECRET", "");
        String password = env.getOrDefault("REVIEW_PASSWORD", "");
        String smoke = env.getOrDefault("REVIEW_SMOKE", "");
        if (args.length != 0 || !ALLOWED.containsAll(env.keySet()) || !port.matches("[1-9][0-9]{0,4}")
                || Integer.parseInt(port) > 65535 || !gate.matches("[0-9a-f]{32}")
                || dbSecret.isBlank() || dbSecret.length() < 16 || !Set.of("true", "false").contains(smoke)
                || password.isBlank() || password.length() < 12 || password.getBytes(StandardCharsets.UTF_8).length > 72
                || password.contains("${") || password.contains("#{")) {
            throw new IllegalArgumentException("Invalid demo environment");
        }
        return start.apply(new Settings(Integer.parseInt(port), gate, dbSecret, password, Boolean.parseBoolean(smoke)));
    }

    private static String unique() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    static AnnotationConfigServletWebServerApplicationContext open(Settings settings) {
        var data = ReviewDatabase.migrate(settings);
        new TransactionTemplate(new DataSourceTransactionManager(data))
                .executeWithoutResult(ignored -> ReviewFixtures.seed(new JdbcTemplate(data)));
        var environment = new StandardServletEnvironment();
        var sources = environment.getPropertySources();
        sources.stream().map(source -> source.getName()).toList().forEach(sources::remove);
        environment.setActiveProfiles("synthetic-review", "synthetic-integration");
        Map<String, Object> options = new HashMap<>();
        options.put("server.address", "127.0.0.1");
        options.put("server.port", "0");
        options.put("server.forward-headers-strategy", "none");
        options.put("server.servlet.context-path", "/ensaio/" + unique());
        options.put("server.servlet.session.cookie.name", "GASTOSDEMO" + unique());
        options.put("server.servlet.session.cookie.http-only", "true");
        options.put("server.servlet.session.cookie.same-site", "strict");
        options.put("server.servlet.session.timeout", "15m");
        options.put("spring.web.resources.add-mappings", "false");
        options.put("spring.web.resources.static-locations", "classpath:/no-default-panel/");
        options.put("spring.sql.init.mode", "never");
        options.put("spring.flyway.enabled", "false");
        options.put("spring.jmx.enabled", "false");
        options.put("APP_USERNAME", "demo");
        options.put("APP_PASSWORD", settings.password());
        sources.addFirst(new MapPropertySource("demo", options));
        var server = new AnnotationConfigServletWebServerApplicationContext();
        try {
            server.setEnvironment(environment);
            server.getBeanFactory().registerSingleton("dataSource", data);
            server.register(ReviewWeb.class);
            server.refresh();
            return server;
        } catch (RuntimeException | Error e) {
            server.close();
            throw e;
        }
    }

    static URI address(AnnotationConfigServletWebServerApplicationContext server) {
        return URI.create("http://127.0.0.1:" + server.getWebServer().getPort()
                + server.getServletContext().getContextPath() + "/");
    }

    private static void probe(URI base, String password) throws IOException {
        try (var client = HttpClient.newBuilder().cookieHandler(new CookieManager()).build()) {
            var page = HttpRequest.newBuilder(base).timeout(Duration.ofSeconds(10)).header("Accept", "text/html").build();
            if (!expect(client, page, 200).contains("Revisão de capturas")) {
                throw new IllegalStateException("Unexpected demo page");
            }
            var status = HttpRequest.newBuilder(base.resolve("api/revisao/status")).timeout(Duration.ofSeconds(10)).build();
            expect(client, status, 401);
            var csrf = HttpRequest.newBuilder(base.resolve("api/csrf")).timeout(Duration.ofSeconds(10)).build();
            var json = new ObjectMapper();
            String token = json.readTree(expect(client, csrf, 200)).required("token").asText();
            var login = HttpRequest.newBuilder(base.resolve("login")).timeout(Duration.ofSeconds(10))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .header("X-CSRF-TOKEN", token).POST(HttpRequest.BodyPublishers.ofString(
                            "username=demo&password=" + URLEncoder.encode(password, StandardCharsets.UTF_8))).build();
            expect(client, login, 204);
            if (!json.readTree(expect(client, status, 200)).required("synthetic").equals(json.getNodeFactory().booleanNode(true))) {
                throw new IllegalStateException("Unexpected demo status");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Demo interrupted");
        }
    }

    private static String expect(HttpClient client, HttpRequest request, int code) throws IOException, InterruptedException {
        var response = client.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != code || !response.headers().firstValue("Cache-Control").orElse("").contains("no-store")) {
            throw new IllegalStateException("Unexpected demo response");
        }
        return response.body();
    }
}
