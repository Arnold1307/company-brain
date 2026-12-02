package dev.openbrain.identity.adapter.in;

import dev.openbrain.identity.CurrentUser;
import dev.openbrain.identity.application.ShowGitLabConnection;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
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
 * Without a valid GitLab connection only sign-in, account and profile, the connection itself, onboarding, initial setup,
 * service endpoints and the administration of accounts are reachable under {@code /api}. Every other API call of a
 * signed-in person answers 403 with the code {@code GITLAB_CONNECTION_REQUIRED}; the session stays. Runs after Spring
 * Security, so requests without a session have already been answered with 401.
 */
class GitLabConnectionFilter extends OncePerRequestFilter {

    /** Paths (and everything below them) that do not need a GitLab connection. */
    static final List<String> OPEN_PATHS = List.of(
            "/api/session",
            "/api/account",
            "/api/gitlab-connection",
            "/api/onboarding",
            "/api/admin",
            "/api/setup",
            "/api/local/pages",
            "/api/reviews/merge-request");

    private static final String CORRELATION_ID = "correlationId";

    /** Registered explicitly, after the Spring Security chain, so web slice tests of other modules do not pull it in. */
    @Configuration(proxyBeanMethods = false)
    static class Registration {
        @Bean
        FilterRegistrationBean<GitLabConnectionFilter> gitLabConnectionFilter(ShowGitLabConnection show, JsonMapper json) {
            FilterRegistrationBean<GitLabConnectionFilter> registration =
                    new FilterRegistrationBean<>(new GitLabConnectionFilter(show, json));
            registration.setOrder(SecurityFilterProperties.DEFAULT_FILTER_ORDER + 1);
            return registration;
        }
    }

    private final ShowGitLabConnection show;
    private final JsonMapper json;

    GitLabConnectionFilter(ShowGitLabConnection show, JsonMapper json) {
        this.show = show;
        this.json = json;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (request.getAttribute(SessionAttributes.CURRENT_USER) instanceof CurrentUser user
                && needsConnection(path(request))
                && !show.show(user.id()).isConnected()) {
            refuse(request, response);
            return;
        }
        chain.doFilter(request, response);
    }

    static boolean needsConnection(String path) {
        if (!path.startsWith("/api/")) {
            return false;
        }
        for (String open : OPEN_PATHS) {
            if (path.equals(open) || path.startsWith(open + "/")) {
                return false;
            }
        }
        return true;
    }

    private static String path(HttpServletRequest request) {
        return request.getRequestURI().substring(request.getContextPath().length());
    }

    private void refuse(HttpServletRequest request, HttpServletResponse response) throws IOException {
        HttpStatus status = HttpStatus.FORBIDDEN;
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", "about:blank");
        body.put("title", status.getReasonPhrase());
        body.put("status", status.value());
        body.put("detail", "Connect your GitLab account first.");
        body.put("instance", request.getRequestURI());
        body.put("code", "GITLAB_CONNECTION_REQUIRED");
        body.put(CORRELATION_ID, MDC.get(CORRELATION_ID));
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        json.writeValue(response.getOutputStream(), body);
    }
}
