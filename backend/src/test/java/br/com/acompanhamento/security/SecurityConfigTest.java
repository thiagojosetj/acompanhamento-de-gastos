package br.com.acompanhamento.security;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.MapPropertySource;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

class SecurityConfigTest {
    private AnnotationConfigWebApplicationContext context;
    private MockMvc mvc;

    @BeforeEach
    void setup() {
        context = new AnnotationConfigWebApplicationContext();
        context.setServletContext(new MockServletContext());
        context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test", Map.of(
                "APP_USERNAME", "test-user", "APP_PASSWORD", "synthetic-password")));
        context.register(TestWebConfiguration.class, SecurityConfig.class, CsrfController.class, PrivateController.class);
        context.refresh();
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(SecurityMockMvcConfigurers.springSecurity()).build();
    }

    @AfterEach
    void cleanup() {
        context.close();
    }

    @Test
    void publicCsrfEndpointAndPrivateDataHaveNoStoreAndSecurityHeaders() throws Exception {
        mvc.perform(get("/api/csrf")).andExpect(status().isOk())
                .andExpect(jsonPath("$.headerName").isNotEmpty()).andExpect(jsonPath("$.token").isNotEmpty())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
                .andExpect(header().exists("Content-Security-Policy"));
        mvc.perform(get("/api/private")).andExpect(status().isUnauthorized());
    }

    @Test
    void installationAssetPermissionsAreLimitedToGet() throws Exception {
        for (String path : List.of("/manifest.webmanifest", "/clara-192.png", "/clara-512.png",
                "/clara-maskable-512.png")) {
            mvc.perform(head(path)).andExpect(status().isUnauthorized());
            mvc.perform(post(path).with(csrf())).andExpect(status().isUnauthorized());
        }
    }

    @Test
    void offlineAssetsPermitOnlyExactPublicGetRoutes() throws Exception {
        for (String path : List.of("/clara-worker.js", "/bolso.html", "/bolso.css", "/bolso.js", "/clara-pocket-store.js")) {
            mvc.perform(get(path)).andExpect(status().isNoContent());
            mvc.perform(head(path)).andExpect(status().isUnauthorized());
            mvc.perform(post(path).with(csrf())).andExpect(status().isUnauthorized());
            mvc.perform(get(path + "/private")).andExpect(status().isUnauthorized());
        }
        for (String path : List.of("/bolso", "/bolso-backup.js", "/clara-pocket-store.json", "/api/bolso", "/ofx.js")) {
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
        }
    }

    @Test
    void loginAndLogoutRequireCsrfAndProtectSession() throws Exception {
        mvc.perform(post("/login").param("username", "test-user").param("password", "synthetic-password"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/login").with(csrf()).param("username", "test-user").param("password", "wrong"))
                .andExpect(status().isUnauthorized());
        var login = mvc.perform(post("/login").with(csrf()).param("username", "test-user").param("password", "synthetic-password"))
                .andExpect(status().isNoContent()).andReturn();
        MockHttpSession session = (MockHttpSession) login.getRequest().getSession(false);
        mvc.perform(get("/api/private").session(session)).andExpect(status().isOk());
        mvc.perform(post("/logout").session(session)).andExpect(status().isForbidden());
        mvc.perform(post("/logout").session(session).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(get("/api/private").session(session)).andExpect(status().isUnauthorized());
    }

    @Test
    void credentialsMustBeConfiguredAndAreEncodedInMemory() {
        var config = new SecurityConfig();
        var encoder = new BCryptPasswordEncoder();
        assertThrows(IllegalStateException.class, () -> config.users("", "synthetic-password", encoder));
        assertThrows(IllegalStateException.class, () -> config.users("test", "short", encoder));
        assertThrows(IllegalStateException.class, () -> config.users("test", "x".repeat(73), encoder));
        var password = config.users("test", "synthetic-password", encoder).loadUserByUsername("test").getPassword();
        assertTrue(encoder.matches("synthetic-password", password));
        org.junit.jupiter.api.Assertions.assertNotEquals("synthetic-password", password);
    }

    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    static class TestWebConfiguration { }

    @RestController
    static class PrivateController {
        @GetMapping({"/clara-worker.js", "/bolso.html", "/bolso.css", "/bolso.js", "/clara-pocket-store.js"})
        ResponseEntity<Void> offlineAsset() {
            return ResponseEntity.noContent().build();
        }

        @GetMapping("/api/private")
        ResponseEntity<Void> privateRoute() {
            return ResponseEntity.ok().build();
        }
    }
}
