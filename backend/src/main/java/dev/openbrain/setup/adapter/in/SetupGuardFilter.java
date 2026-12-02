package dev.openbrain.setup.adapter.in;

import dev.openbrain.platform.web.CorrelationFilter;
import dev.openbrain.setup.SetupState;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.MDC;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.json.JsonMapper;

/**
 * Blocks {@code /api/**} (except {@code /api/setup/**}) with 503 {@code SETUP_REQUIRED} and {@code /hooks/gitlab} with
 * 503 empty body while initial setup is incomplete. Service calls to {@code /api/local/pages} and
 * {@code /api/reviews/merge-request} stay open and authenticate with {@code X-Company-Brain-Token}.
 * Runs before Spring Security so unauthenticated API requests also receive {@code SETUP_REQUIRED}.
 */
public class SetupGuardFilter extends OncePerRequestFilter {

    /** Runs right before Spring Security (-100) and after SessionPolicyFilter (-101). */
    public static final int ORDER = SecurityFilterProperties.DEFAULT_FILTER_ORDER - 1;

    @Configuration(proxyBeanMethods = false)
    static class Registration {
        @Bean
        FilterRegistrationBean<SetupGuardFilter> setupGuardFilter(SetupState setupState, JsonMapper json) {
            FilterRegistrationBean<SetupGuardFilter> registration =
                    new FilterRegistrationBean<>(new SetupGuardFilter(setupState, json));
            registration.setOrder(ORDER);
            return registration;
        }
    }

    private final SetupState setupState;
    private final JsonMapper json;

    public SetupGuardFilter(SetupState setupState, JsonMapper json) {
        this.setupState = setupState;
        this.json = json;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String path = path(request);
        if ((path.equals("/hooks/gitlab") || path.startsWith("/hooks/agents/")) && setupState.required()) {
            response.setStatus(HttpStatus.SERVICE_UNAVAILABLE.value());
            return;
        }
        if (isGuardedApiPath(path) && setupState.required()) {
            refuse(request, response);
            return;
        }
        chain.doFilter(request, response);
    }

    static boolean isGuardedApiPath(String path) {
        if (!path.startsWith("/api/") && !path.equals("/api")) {
            return false;
        }
        if (path.equals("/api/local/pages") || path.startsWith("/api/local/pages/")) {
            return false;
        }
        if (path.equals("/api/reviews/merge-request")) {
            return false;
        }
        return !path.equals("/api/setup") && !path.startsWith("/api/setup/");
    }

    private static String path(HttpServletRequest request) {
        return request.getRequestURI().substring(request.getContextPath().length());
    }

    private void refuse(HttpServletRequest request, HttpServletResponse response) throws IOException {
        HttpStatus status = HttpStatus.SERVICE_UNAVAILABLE;
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", "about:blank");
        body.put("title", status.getReasonPhrase());
        body.put("status", status.value());
        body.put("detail", "Open Brain muss zuerst eingerichtet werden.");
        body.put("instance", request.getRequestURI());
        body.put("code", "SETUP_REQUIRED");
        body.put(CorrelationFilter.MDC_KEY, MDC.get(CorrelationFilter.MDC_KEY));
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        json.writeValue(response.getOutputStream(), body);
    }
}
