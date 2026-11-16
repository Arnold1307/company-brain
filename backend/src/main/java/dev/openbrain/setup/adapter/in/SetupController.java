package dev.openbrain.setup.adapter.in;

import dev.openbrain.identity.CurrentUser;
import dev.openbrain.settings.Setting;
import dev.openbrain.setup.SetupState;
import dev.openbrain.setup.application.CompleteSetup;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Exposes setup status and first-admin creation under {@code /api/setup}. */
@RestController
@RequestMapping("/api/setup")
class SetupController {

    static final String SETUP_CODE_HEADER = "X-Setup-Code";

    private final SetupState setupState;
    private final CompleteSetup completeSetup;
    private final Clock clock;
    private final SecurityContextRepository contexts = new HttpSessionSecurityContextRepository();

    SetupController(SetupState setupState, CompleteSetup completeSetup, Clock clock) {
        this.setupState = setupState;
        this.completeSetup = completeSetup;
        this.clock = clock;
    }

    record SetupStatusJson(
            boolean required,
            boolean adminExists,
            List<String> missing,
            boolean vaultChosen,
            Map<String, String> sources) {}

    record CreateAdminRequest(@NotNull String email, @NotNull String name, @NotNull String password) {
        @Override
        public String toString() {
            return "CreateAdminRequest[***]";
        }
    }

    record AdminCreatedJson(long id, String email, String name, String role) {}

    @GetMapping
    SetupStatusJson status() {
        SetupState.SetupStatus s = setupState.status();
        List<String> missing = s.missing().stream().map(Setting::name).sorted().toList();
        Map<String, String> sources = s.sources().entrySet().stream()
                .collect(Collectors.toMap(e -> e.getKey().name(), e -> e.getValue().name()));
        return new SetupStatusJson(setupState.required(), s.adminExists(), missing, s.vaultChosen(), sources);
    }

    @PostMapping("/admin")
    ResponseEntity<AdminCreatedJson> createAdmin(
            @RequestHeader(name = SETUP_CODE_HEADER, required = false) @Nullable String codeHeader,
            @Valid @RequestBody CreateAdminRequest body,
            HttpServletRequest request,
            HttpServletResponse response) {
        CurrentUser admin = completeSetup.createAdmin(
                codeHeader, request.getRemoteAddr(), body.email(), body.name(), body.password());
        startSession(admin, request, response);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new AdminCreatedJson(admin.id().value(), admin.email(), admin.name(), admin.role().name()));
    }

    private void startSession(CurrentUser user, HttpServletRequest request, HttpServletResponse response) {
        HttpSession old = request.getSession(false);
        if (old != null) {
            old.invalidate();
        }
        HttpSession session = request.getSession(true);
        long now = clock.millis();
        String principal = Long.toString(user.id().value());
        session.setAttribute(FindByIndexNameSessionRepository.PRINCIPAL_NAME_INDEX_NAME, principal);
        session.setAttribute("identity.userId", user.id().value());
        session.setAttribute("identity.role", user.role().name());
        session.setAttribute("identity.signedInAt", now);
        session.setAttribute("identity.lastSeenAt", now);
        var authentication = UsernamePasswordAuthenticationToken.authenticated(
                principal, null, List.of(new SimpleGrantedAuthority("ROLE_" + user.role().name())));
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        contexts.saveContext(context, request, response);
    }
}
