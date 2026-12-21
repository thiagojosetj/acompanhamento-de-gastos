package br.com.acompanhamento.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayInputStream;
import java.util.List;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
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

    @Test
    void installationAssetsArePublicAndFinancialRoutesRemainPrivate() throws Exception {
        var page = client.getForEntity("/", String.class);
        assertEquals(HttpStatus.OK, page.getStatusCode());
        assertTrue(page.getBody().contains("rel=\"manifest\" href=\"/manifest.webmanifest\""));
        assertTrue(page.getBody().contains("rel=\"apple-touch-icon\" href=\"/clara-192.png\""));

        var response = client.getForEntity("/manifest.webmanifest", String.class);
        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(MediaType.parseMediaType("application/manifest+json"), response.getHeaders().getContentType());
        assertTrue(response.getHeaders().getCacheControl().contains("no-store"));
        assertFalse(response.getHeaders().containsKey(HttpHeaders.SET_COOKIE));
        var manifest = new ObjectMapper().readTree(response.getBody());
        assertEquals("Clara", manifest.path("short_name").asText());
        assertEquals("pt-BR", manifest.path("lang").asText());
        assertEquals("/", manifest.path("id").asText());
        assertEquals("/", manifest.path("scope").asText());
        assertEquals("/", manifest.path("start_url").asText());
        assertEquals("standalone", manifest.path("display").asText());
        assertTrue(page.getBody().contains("name=\"theme-color\" content=\"" + manifest.path("theme_color").asText() + "\""));

        var icons = manifest.path("icons");
        assertEquals(3, icons.size());
        assertIcon(icons.get(0), "/clara-192.png", 192, "any");
        assertIcon(icons.get(1), "/clara-512.png", 512, "any");
        assertIcon(icons.get(2), "/clara-maskable-512.png", 512, "maskable");

        for (String path : List.of("/clara-other.png", "/another.webmanifest", "/service-worker.js",
                "/api/transactions?month=2026-06", "/api/categories", "/api/accounts")) {
            assertEquals(HttpStatus.UNAUTHORIZED, client.getForEntity(path, String.class).getStatusCode(), path);
        }
    }

    private void assertIcon(com.fasterxml.jackson.databind.JsonNode icon, String path, int size, String purpose)
            throws Exception {
        assertEquals(path, icon.path("src").asText());
        assertEquals(size + "x" + size, icon.path("sizes").asText());
        assertEquals("image/png", icon.path("type").asText());
        assertEquals(purpose, icon.path("purpose").asText());
        var response = client.getForEntity(path, byte[].class);
        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(MediaType.IMAGE_PNG, response.getHeaders().getContentType());
        assertTrue(response.getHeaders().getCacheControl().contains("no-store"));
        var image = ImageIO.read(new ByteArrayInputStream(response.getBody()));
        assertNotNull(image);
        assertEquals(size, image.getWidth());
        assertEquals(size, image.getHeight());
    }
}
