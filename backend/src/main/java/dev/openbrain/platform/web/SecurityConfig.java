package dev.openbrain.platform.web;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.session.web.http.CookieSerializer;
import org.springframework.session.web.http.DefaultCookieSerializer;
import tools.jackson.databind.json.JsonMapper;

/**
 * Web security. Sessions live in PostgreSQL (Spring Session JDBC) behind an HttpOnly, Secure, SameSite=Lax cookie;
 * every writing call needs the CSRF token from the {@code XSRF-TOKEN} cookie in the {@code X-XSRF-TOKEN} header,
 * sign-in included. {@code /api/**} needs a session except sign-in, sign-out and setting a password by link;
 * {@code /api/admin/**} needs the role ADMIN. Refusals are problem details without internals.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
class SecurityConfig {

    /**
     * Everything comes from this server. {@code img-src} without foreign hosts matters most: model answers and vault
     * text are rendered as Markdown, and an injected image URL would otherwise carry content to another server.
     */
    static final String CONTENT_SECURITY_POLICY = "default-src 'self'; img-src 'self' data:; font-src 'self' data:; "
            + "style-src 'self' 'unsafe-inline'; object-src 'none'; base-uri 'self'; form-action 'self'; "
            + "frame-ancestors 'none'";

    /** The session cookie: HttpOnly, Secure, SameSite=Lax, set here so it does not depend on the container. */
    @Bean
    CookieSerializer cookieSerializer() {
        DefaultCookieSerializer serializer = new DefaultCookieSerializer();
        serializer.setCookieName("SESSION");
        serializer.setCookiePath("/");
        serializer.setUseHttpOnlyCookie(true);
        serializer.setUseSecureCookie(true);
        serializer.setSameSite("Lax");
        return serializer;
    }

    /** The CSRF cookie must be readable by the SPA (not HttpOnly); it is Secure and SameSite=Lax as well. */
    private static CookieCsrfTokenRepository csrfTokens() {
        CookieCsrfTokenRepository tokens = CookieCsrfTokenRepository.withHttpOnlyFalse();
        tokens.setCookieCustomizer(cookie -> cookie.secure(true).sameSite("Lax").path("/"));
        return tokens;
    }

    @Bean
    @Order(2)
    SecurityFilterChain securityFilterChain(HttpSecurity http, JsonMapper json)
            throws Exception {
        http.csrf(c -> c.spa()
                        .csrfTokenRepository(csrfTokens())
                        // GitLab cannot hold a browser session; setup uses X-Setup-Code or Admin session;
                        // /api/local/pages and /api/reviews/merge-request authenticate via X-Company-Brain-Token.
                        .ignoringRequestMatchers(
                                "/hooks/gitlab",
                                "/hooks/agents/*",
                                "/api/setup",
                                "/api/setup/**",
                                "/api/local/pages",
                                "/api/reviews/merge-request"))
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .headers(h -> h.referrerPolicy(r -> r.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN))
                        .contentSecurityPolicy(c -> c.policyDirectives(CONTENT_SECURITY_POLICY))
                        .permissionsPolicyHeader(p -> p.policy("camera=(), microphone=(), geolocation=()")))
                .authorizeHttpRequests(a -> a.requestMatchers("/api/setup", "/api/setup/**")
                        .permitAll()
                        .requestMatchers("/api/local/pages")
                        .permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/reviews/merge-request")
                        .permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/session")
                        .permitAll()
                        .requestMatchers(HttpMethod.POST, "/hooks/gitlab", "/hooks/agents/*")
                        .permitAll()
                        .requestMatchers(HttpMethod.DELETE, "/api/session")
                        .permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/account/activate")
                        .permitAll()
                        .requestMatchers("/api/admin/**")
                        .hasRole("ADMIN")
                        .requestMatchers("/api/**", "/mcp", "/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html")
                        .authenticated()
                        .requestMatchers("/actuator/health", "/actuator/health/**")
                        .permitAll()
                        // SLO metrics (sdlc-plattform/observability); scraping needs an admin session.
                        .requestMatchers("/actuator/prometheus")
                        .hasRole("ADMIN")
                        .requestMatchers("/actuator/**")
                        .denyAll()
                        .requestMatchers("/error")
                        .permitAll()
                        .requestMatchers(HttpMethod.GET, "/**")
                        .permitAll()
                        .anyRequest()
                        .denyAll())
                .exceptionHandling(e -> e.authenticationEntryPoint((request, response, ex) ->
                                problem(json, request, response, HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED"))
                        .accessDeniedHandler((request, response, ex) -> problem(
                                json,
                                request,
                                response,
                                HttpStatus.FORBIDDEN,
                                ex instanceof CsrfException ? "CSRF_TOKEN_INVALID" : "NOT_ALLOWED")));
        return http.build();
    }

    private static void problem(
            JsonMapper json, HttpServletRequest request, HttpServletResponse response, HttpStatus status, String code)
            throws IOException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", "about:blank");
        body.put("title", status.getReasonPhrase());
        body.put("status", status.value());
        body.put("instance", request.getRequestURI());
        body.put("code", code);
        body.put(CorrelationFilter.MDC_KEY, MDC.get(CorrelationFilter.MDC_KEY));
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        json.writeValue(response.getOutputStream(), body);
    }
}
