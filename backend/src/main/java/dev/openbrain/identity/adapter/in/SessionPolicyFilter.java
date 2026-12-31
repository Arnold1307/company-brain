package dev.openbrain.identity.adapter.in;

import dev.openbrain.identity.CurrentUser;
import dev.openbrain.identity.Role;
import dev.openbrain.identity.UserId;
import dev.openbrain.identity.application.ResumeSession;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Runs after the session is loaded and before Spring Security reads it. A session that is past its limits, belongs to
 * an account that is no longer active, or lacks the identity attributes is discarded, so Spring Security sees an
 * anonymous request. A valid session is marked as used and its {@link CurrentUser} is put on the request.
 */
class SessionPolicyFilter extends OncePerRequestFilter {

    /** Spring Session's filter runs at Integer.MIN_VALUE + 50, the Spring Security chain at -100. */
    static final int ORDER = -102;

    /** Registered explicitly (not as a scanned filter) so web slice tests of other modules do not pull it in. */
    @Configuration(proxyBeanMethods = false)
    static class Registration {
        @Bean
        FilterRegistrationBean<SessionPolicyFilter> sessionPolicyFilter(ResumeSession resume, Clock clock) {
            FilterRegistrationBean<SessionPolicyFilter> registration =
                    new FilterRegistrationBean<>(new SessionPolicyFilter(resume, clock));
            registration.setOrder(ORDER);
            return registration;
        }
    }

    private final ResumeSession resume;
    private final Clock clock;

    SessionPolicyFilter(ResumeSession resume, Clock clock) {
        this.resume = resume;
        this.clock = clock;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        HttpSession session = request.getSession(false);
        if (session != null) {
            Optional<CurrentUser> user = resumeFrom(session);
            if (user.isPresent()) {
                session.setAttribute(SessionAttributes.LAST_SEEN_AT, clock.millis());
                request.setAttribute(SessionAttributes.CURRENT_USER, user.get());
            } else if (holdsSignIn(session)) {
                session.invalidate();
            }
        }
        chain.doFilter(request, response);
    }

    private Optional<CurrentUser> resumeFrom(HttpSession session) {
        if (session.getAttribute(SessionAttributes.USER_ID) instanceof Long id
                && session.getAttribute(SessionAttributes.ROLE) instanceof String role
                && session.getAttribute(SessionAttributes.SIGNED_IN_AT) instanceof Long signedInAt
                && session.getAttribute(SessionAttributes.LAST_SEEN_AT) instanceof Long lastSeenAt) {
            Role parsed = role(role);
            if (parsed == null) {
                return Optional.empty();
            }
            return resume.resume(
                    new UserId(id), parsed, Instant.ofEpochMilli(signedInAt), Instant.ofEpochMilli(lastSeenAt));
        }
        return Optional.empty();
    }

    private static boolean holdsSignIn(HttpSession session) {
        return session.getAttribute(SessionAttributes.USER_ID) != null
                || session.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY) != null;
    }

    private static @Nullable Role role(String name) {
        for (Role r : Role.values()) {
            if (r.name().equals(name)) {
                return r;
            }
        }
        return null;
    }
}
