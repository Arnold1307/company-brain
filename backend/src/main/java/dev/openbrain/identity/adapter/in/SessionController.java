package dev.openbrain.identity.adapter.in;

import dev.openbrain.identity.CurrentUser;
import dev.openbrain.identity.UserId;
import dev.openbrain.identity.application.GitLabConnectionView;
import dev.openbrain.identity.application.ShowGitLabConnection;
import dev.openbrain.identity.application.SignIn;
import dev.openbrain.identity.application.SignOut;
import dev.openbrain.identity.application.UpdateOnboarding;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.time.Clock;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Sign in, session status, sign out. Each sign-in starts a fresh session (new id, against session fixation). */
@RestController
@RequestMapping("/api/session")
class SessionController {

    private final SignIn signIn;
    private final SignOut signOut;
    private final ShowGitLabConnection gitlab;
    private final UpdateOnboarding onboarding;
    /** Where Spring Security reads the sign-in from on later requests: the session. */
    private final SecurityContextRepository contexts = new HttpSessionSecurityContextRepository();

    private final Clock clock;
    private final ClientAddress clientAddress;

    SessionController(
            SignIn signIn,
            SignOut signOut,
            ShowGitLabConnection gitlab,
            UpdateOnboarding onboarding,
            Clock clock,
            @Value("${open-brain.server.trusted-proxies:}") List<String> trustedProxies) {
        this.signIn = signIn;
        this.signOut = signOut;
        this.gitlab = gitlab;
        this.onboarding = onboarding;
        this.clock = clock;
        this.clientAddress = new ClientAddress(trustedProxies);
    }

    record SignInRequest(@NotNull String email, @NotNull String password) {
        @Override
        public String toString() {
            return "SignInRequest[***]";
        }
    }

    record GitLabJson(String state, @Nullable String username, @Nullable String expiresAt, boolean canPropose) {
        static GitLabJson of(GitLabConnectionView v) {
            return new GitLabJson(
                    v.state().name(),
                    v.username(),
                    v.expiresAt() == null ? null : v.expiresAt().toString(),
                    v.canPropose());
        }
    }

    record OnboardingJson(boolean completed, int step) {}

    record SsoJson(String displayName) {}

    record SessionJson(
            long id,
            String name,
            String email,
            String role,
            GitLabJson gitlab,
            OnboardingJson onboarding,
            @Nullable SsoJson sso) {

        static SessionJson of(CurrentUser user, GitLabConnectionView connection, UpdateOnboarding onboarding) {
            var settings = onboarding.get(user);
            return new SessionJson(
                    user.id().value(),
                    user.name(),
                    user.email(),
                    user.role().name(),
                    GitLabJson.of(connection),
                    new OnboardingJson(settings.completed(), settings.step()),
                    null);
        }
    }

    @PostMapping
    SessionJson signIn(
            @Valid @RequestBody SignInRequest body, HttpServletRequest request, HttpServletResponse response) {
        CurrentUser user = signIn.signIn(body.email(), body.password(), clientAddress.of(request));
        start(user, request, response);
        return SessionJson.of(user, gitlab.show(user.id()), onboarding);
    }

    @GetMapping
    SessionJson current(CurrentUser user) {
        return SessionJson.of(user, gitlab.show(user.id()), onboarding);
    }

    @DeleteMapping
    ResponseEntity<Void> signOut(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session != null) {
            Object id = session.getAttribute(SessionAttributes.USER_ID);
            session.invalidate();
            if (id instanceof Long userId) {
                signOut.signOut(new UserId(userId));
            }
        }
        SecurityContextHolder.clearContext();
        return ResponseEntity.noContent().build();
    }

    private void start(CurrentUser user, HttpServletRequest request, HttpServletResponse response) {
        HttpSession old = request.getSession(false);
        if (old != null) {
            old.invalidate();
        }
        HttpSession session = request.getSession(true);
        long now = clock.millis();
        String principal = Long.toString(user.id().value());
        session.setAttribute(FindByIndexNameSessionRepository.PRINCIPAL_NAME_INDEX_NAME, principal);
        session.setAttribute(SessionAttributes.USER_ID, user.id().value());
        session.setAttribute(SessionAttributes.ROLE, user.role().name());
        session.setAttribute(SessionAttributes.SIGNED_IN_AT, now);
        session.setAttribute(SessionAttributes.LAST_SEEN_AT, now);
        var authentication = UsernamePasswordAuthenticationToken.authenticated(
                principal, null, List.of(new SimpleGrantedAuthority("ROLE_" + user.role().name())));
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        contexts.saveContext(context, request, response);
    }
}
