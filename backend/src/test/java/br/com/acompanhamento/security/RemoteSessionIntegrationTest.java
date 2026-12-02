package br.com.acompanhamento.security;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"APP_USERNAME=synthetic-user", "APP_PASSWORD=synthetic-password", "spring.profiles.active=remote"})
class RemoteSessionIntegrationTest {
    private static final String SCHEMA = "remote_test_" + UUID.randomUUID().toString().replace("-", "");
    @Autowired private TestRestTemplate client;
    @Autowired private org.springframework.context.ApplicationContext context;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        String url = System.getenv("TEST_DB_URL");
        if (url == null || !url.endsWith("/gastos_test")) throw new IllegalStateException("Dedicated test database required");
        registry.add("spring.datasource.url", () -> url + "?currentSchema=" + SCHEMA);
        registry.add("spring.datasource.username", () -> System.getenv("TEST_DB_USERNAME"));
        registry.add("spring.datasource.password", () -> System.getenv("TEST_DB_PASSWORD"));
        registry.add("spring.flyway.schemas", () -> SCHEMA);
        registry.add("spring.flyway.default-schema", () -> SCHEMA);
    }

    @Test
    void remoteProfileDoesNotEnableSyntheticBatchService() {
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.beans.factory.NoSuchBeanDefinitionException.class,
                () -> context.getBean(br.com.acompanhamento.ledger.SyntheticBatchService.class));
    }

    @Test
    void remoteSessionCookieRequiresHttpsAndIsNotReadableFromScripts() {
        var response = client.getForEntity("/api/csrf", String.class);
        String cookie = response.getHeaders().getFirst(HttpHeaders.SET_COOKIE);
        assertNotNull(cookie);
        assertTrue(cookie.contains("Secure"));
        assertTrue(cookie.contains("HttpOnly"));
        assertTrue(cookie.contains("SameSite=Strict"));
    }
}
