package br.com.gastosdemo;

import br.com.acompanhamento.integration.pluggy.SyntheticDecisionReceipts;
import br.com.acompanhamento.integration.pluggy.SyntheticReconciliation;
import br.com.acompanhamento.integration.pluggy.SyntheticReviewQueries;
import br.com.acompanhamento.ledger.ReconciliationRepository;
import br.com.acompanhamento.security.CsrfController;
import br.com.acompanhamento.security.SecurityConfig;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Profile;
import org.springframework.core.Ordered;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.filter.OncePerRequestFilter;

@Configuration(proxyBeanMethods = false)
@Profile("synthetic-review & synthetic-integration & !remote")
@EnableAutoConfiguration
@Import({SecurityConfig.class, CsrfController.class, ReconciliationRepository.class,
        SyntheticReconciliation.class, SyntheticDecisionReceipts.class, SyntheticReviewQueries.class,
        ReviewWeb.Assets.class, ReviewWeb.Status.class, ReviewSession.class, ReviewQueriesApi.class, ReviewDecisionsApi.class})
class ReviewWeb {
    // Only these three test resources are public. Keep Spring's static resource mappings disabled.
    @RestController
    static class Assets {
        @GetMapping("/")
        ResponseEntity<byte[]> index() throws IOException {
            return asset("index.html", "html");
        }

        @GetMapping("/app.js")
        ResponseEntity<byte[]> script() throws IOException {
            return asset("review.js", "javascript");
        }

        @GetMapping("/styles.css")
        ResponseEntity<byte[]> stylesheet() throws IOException {
            return asset("styles.css", "css");
        }

        private static ResponseEntity<byte[]> asset(String name, String subtype) throws IOException {
            var resource = new ClassPathResource("review-demo/" + name);
            return ResponseEntity.ok().contentType(new MediaType("text", subtype, StandardCharsets.UTF_8))
                    .body(resource.getContentAsByteArray());
        }
    }

    @RestController
    static class Status {
        @GetMapping("/api/revisao/status")
        Map<String, Boolean> status() {
            return Map.of("synthetic", true);
        }
    }

    @Bean
    FilterRegistrationBean<OncePerRequestFilter> loopback() {
        var registration = new FilterRegistrationBean<OncePerRequestFilter>();
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        registration.setFilter(new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                    throws ServletException, IOException {
                response.setHeader("Cache-Control", "no-store");
                response.setHeader("Referrer-Policy", "no-referrer");
                if (!local(request)) {
                    response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                    return;
                }
                chain.doFilter(request, response);
            }
        });
        return registration;
    }

    static boolean local(HttpServletRequest request) {
        if (!"127.0.0.1".equals(request.getRemoteAddr()) || !"127.0.0.1".equals(request.getLocalAddr())) return false;
        String host = "127.0.0.1:" + request.getLocalPort();
        if (!Collections.list(request.getHeaders("Host")).equals(List.of(host))) return false;
        var origins = Collections.list(request.getHeaders("Origin"));
        if (!origins.isEmpty() && !origins.equals(List.of("http://" + host))) return false;
        var sites = Collections.list(request.getHeaders("Sec-Fetch-Site"));
        if (!sites.isEmpty() && (sites.size() != 1 || !Set.of("same-origin", "none").contains(sites.getFirst()))) return false;
        for (String header : Collections.list(request.getHeaderNames())) {
            String name = header.toLowerCase(Locale.ROOT);
            if (name.startsWith("x-forwarded-") || Set.of("forwarded", "via", "x-real-ip").contains(name)) return false;
        }
        return true;
    }
}
