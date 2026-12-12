package br.com.acompanhamento.ledger;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** The session selects the owner. The optional context can only reject a stale tab. */
@Configuration(proxyBeanMethods = false)
class LedgerContextGuard implements WebMvcConfigurer, HandlerInterceptor {
    private static final String HEADER = "X-Ledger-Context";
    private final JdbcTemplate jdbc;

    LedgerContextGuard(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this).addPathPatterns("/api/**");
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        var values = request.getHeaders(HEADER);
        if (!values.hasMoreElements()) return true;
        String expected = values.nextElement();
        var principal = request.getUserPrincipal();
        if (principal != null && !values.hasMoreElements() && Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM installment_owner_tokens WHERE owner_id = ? AND token::text = ?)",
                Boolean.class, principal.getName(), expected))) {
            return true;
        }
        response.setStatus(HttpServletResponse.SC_PRECONDITION_FAILED);
        return false;
    }
}
