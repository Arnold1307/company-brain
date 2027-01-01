package dev.openbrain.setup.adapter.in;

import dev.openbrain.catalog.SourceKind;
import dev.openbrain.catalog.StoredSource;
import dev.openbrain.catalog.application.SaveSources;
import dev.openbrain.identity.CurrentUser;
import dev.openbrain.identity.Role;
import dev.openbrain.platform.web.ClientAddress;
import dev.openbrain.settings.Setting;
import dev.openbrain.setup.SetupState;
import dev.openbrain.setup.application.CompleteSetup;
import dev.openbrain.setup.application.ListGitLabProjects;
import dev.openbrain.setup.application.ListGitLabProjects.GitLabChecked;
import dev.openbrain.setup.application.ListGitLabProjects.SuggestedProjectPage;
import dev.openbrain.setup.application.ProbeAi;
import dev.openbrain.setup.application.ProbeAi.AiProbeResult;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.time.Clock;
import java.util.ArrayList;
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
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Exposes setup wizard endpoints under {@code /api/setup} and admin source/GitLab/AI endpoints under
 * {@code /api/admin/**}.
 */
@RestController
class SetupController {

    static final String SETUP_CODE_HEADER = "X-Setup-Code";
    static final String AI_KEY_HEADER = "X-AI-Key";

    private final SetupState setupState;
    private final CompleteSetup completeSetup;
    private final ListGitLabProjects gitLabProjects;
    private final ProbeAi probeAi;
    private final Clock clock;
    private final ClientAddress clientAddress;
    private final SecurityContextRepository contexts = new HttpSessionSecurityContextRepository();

    SetupController(
            SetupState setupState,
            CompleteSetup completeSetup,
            ListGitLabProjects gitLabProjects,
            ProbeAi probeAi,
            Clock clock,
            ClientAddress clientAddress) {
        this.setupState = setupState;
        this.completeSetup = completeSetup;
        this.gitLabProjects = gitLabProjects;
        this.probeAi = probeAi;
        this.clock = clock;
        this.clientAddress = clientAddress;
    }

    record SetupStatusJson(
            boolean required,
            boolean adminExists,
            boolean adminAuthenticated,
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

    record GitLabSetupRequest(@Nullable String url, @Nullable String pat) {
        @Override
        public String toString() {
            return "GitLabSetupRequest[url=" + url + ", pat=***]";
        }
    }

    record GitLabCheckedJson(String username, @Nullable String expiresAt, List<String> scopes) {
        static GitLabCheckedJson of(GitLabChecked c) {
            return new GitLabCheckedJson(
                    c.username(), c.expiresAt() == null ? null : c.expiresAt().toString(), c.scopes());
        }
    }

    record VaultRequest(String path, @Nullable String mainBranch, @Nullable List<String> defaultOwners) {
        VaultRequest(String path, @Nullable String mainBranch) {
            this(path, mainBranch, null);
        }
    }

    record ProjectRequest(
            String path,
            @Nullable String displayName,
            @Nullable String developBranch,
            String liveBranch,
            @Nullable List<String> docs,
            @Nullable String changelog,
            @Nullable String readme,
            @Nullable List<String> codePaths,
            @Nullable List<String> owners) {
        ProjectRequest(
                String path,
                @Nullable String displayName,
                @Nullable String developBranch,
                String liveBranch,
                @Nullable List<String> docs,
                @Nullable String changelog,
                @Nullable String readme,
                @Nullable List<String> codePaths) {
            this(path, displayName, developBranch, liveBranch, docs, changelog, readme, codePaths, null);
        }
    }

    record SaveSourcesRequest(@Nullable VaultRequest vault, @Nullable List<ProjectRequest> projects) {}

    record AiSetupRequest(
            @Nullable String baseUrl,
            @Nullable String apiKey,
            @Nullable String chatModel,
            @Nullable String embeddingModel) {
        @Override
        public String toString() {
            return "AiSetupRequest[baseUrl=" + baseUrl + ", chatModel=" + chatModel + ", embeddingModel=" + embeddingModel + "]";
        }
    }

    record AiModelsJson(List<String> models) {}

    @GetMapping("/api/setup")
    SetupStatusJson status(HttpServletRequest request) {
        SetupState.SetupStatus s = setupState.status();
        CurrentUser user = currentUser(request);
        boolean adminAuth = user != null && user.role() == Role.ADMIN;
        List<String> missing = s.missing().stream().map(Setting::name).sorted().toList();
        Map<String, String> sources = s.sources().entrySet().stream()
                .collect(Collectors.toMap(e -> e.getKey().name(), e -> e.getValue().name()));
        return new SetupStatusJson(
                setupState.required(), s.adminExists(), adminAuth, missing, s.vaultChosen(), sources);
    }

    @PostMapping("/api/setup/admin")
    ResponseEntity<AdminCreatedJson> createAdmin(
            @RequestHeader(name = SETUP_CODE_HEADER, required = false) @Nullable String codeHeader,
            @Valid @RequestBody CreateAdminRequest body,
            HttpServletRequest request,
            HttpServletResponse response) {
        CurrentUser admin = completeSetup.createAdmin(
                codeHeader, clientAddress.of(request), body.email(), body.name(), body.password());
        startSession(admin, request, response);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new AdminCreatedJson(admin.id().value(), admin.email(), admin.name(), admin.role().name()));
    }

    @PostMapping("/api/setup/gitlab")
    GitLabCheckedJson verifyAndSaveGitLab(
            @RequestHeader(name = SETUP_CODE_HEADER, required = false) @Nullable String codeHeader,
            @RequestBody GitLabSetupRequest body,
            HttpServletRequest request) {
        completeSetup.verifyCodeOrAdmin(codeHeader, currentUser(request), clientAddress.of(request));
        return GitLabCheckedJson.of(gitLabProjects.verifyAndSave(body.url(), body.pat()));
    }

    @PostMapping("/api/admin/settings/gitlab")
    GitLabCheckedJson verifyAndSaveAdminGitLab(@RequestBody GitLabSetupRequest body) {
        return GitLabCheckedJson.of(gitLabProjects.verifyAndSave(body.url(), body.pat()));
    }

    @GetMapping("/api/setup/gitlab/projects")
    SuggestedProjectPage listSetupGitLabProjects(
            @RequestHeader(name = SETUP_CODE_HEADER, required = false) @Nullable String codeHeader,
            @RequestParam(name = "search", defaultValue = "") String search,
            @RequestParam(name = "page", defaultValue = "1") int page,
            HttpServletRequest request) {
        completeSetup.verifyCodeOrAdmin(codeHeader, currentUser(request), clientAddress.of(request));
        return gitLabProjects.listProjects(search, page);
    }

    @PutMapping("/api/setup/sources")
    ResponseEntity<Void> saveSetupSources(
            @RequestHeader(name = SETUP_CODE_HEADER, required = false) @Nullable String codeHeader,
            @RequestBody SaveSourcesRequest body,
            HttpServletRequest request) {
        completeSetup.verifyCodeOrAdmin(codeHeader, currentUser(request), clientAddress.of(request));
        saveSourcesInternal(body);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/api/setup/ai/models")
    AiModelsJson listSetupAiModels(
            @RequestHeader(name = SETUP_CODE_HEADER, required = false) @Nullable String codeHeader,
            @RequestHeader(name = AI_KEY_HEADER, required = false) @Nullable String aiKeyHeader,
            @RequestParam(name = "baseUrl", defaultValue = "") String baseUrl,
            HttpServletRequest request) {
        completeSetup.verifyCodeOrAdmin(codeHeader, currentUser(request), clientAddress.of(request));
        return new AiModelsJson(probeAi.models(baseUrl, aiKeyHeader));
    }

    @PostMapping("/api/setup/ai")
    AiProbeResult verifyAndSaveSetupAi(
            @RequestHeader(name = SETUP_CODE_HEADER, required = false) @Nullable String codeHeader,
            @RequestBody AiSetupRequest body,
            HttpServletRequest request) {
        completeSetup.verifyCodeOrAdmin(codeHeader, currentUser(request), clientAddress.of(request));
        return probeAi.verifyAndSave(body.baseUrl(), body.apiKey(), body.chatModel(), body.embeddingModel());
    }

    @GetMapping("/api/admin/settings/ai/models")
    AiModelsJson listAdminAiModels(
            @RequestHeader(name = AI_KEY_HEADER, required = false) @Nullable String aiKeyHeader,
            @RequestParam(name = "baseUrl", defaultValue = "") String baseUrl) {
        return new AiModelsJson(probeAi.models(baseUrl, aiKeyHeader));
    }

    @PostMapping("/api/admin/settings/ai")
    AiProbeResult verifyAndSaveAdminAi(@RequestBody AiSetupRequest body) {
        return probeAi.verifyAndSave(body.baseUrl(), body.apiKey(), body.chatModel(), body.embeddingModel());
    }

    @GetMapping("/api/admin/sources/gitlab-projects")
    SuggestedProjectPage listAdminGitLabProjects(
            @RequestParam(name = "search", defaultValue = "") String search,
            @RequestParam(name = "page", defaultValue = "1") int page) {
        return gitLabProjects.listProjects(search, page);
    }

    @GetMapping("/api/admin/sources")
    SaveSourcesRequest getAdminSources() {
        List<StoredSource> active = completeSetup.listActiveSources();
        VaultRequest vault = null;
        List<ProjectRequest> projects = new ArrayList<>();
        for (StoredSource s : active) {
            if (s.kind() == SourceKind.VAULT) {
                Object mainBranch = s.config().get("mainBranch");
                vault = new VaultRequest(
                        s.gitlabPath(),
                        mainBranch == null ? "main" : mainBranch.toString(),
                        stringList(s.config(), "defaultOwners"));
            } else if (s.kind() == SourceKind.PROJECT) {
                Map<String, Object> cfg = s.config();
                String dev = cfg.get("developBranch") instanceof String d ? d : "main";
                String live = cfg.get("liveBranch") instanceof String l ? l : "prod";
                List<String> docs = cfg.get("docs") instanceof List<?> list
                        ? list.stream().map(Object::toString).toList()
                        : List.of("docs/**/*.md");
                String changelog = cfg.get("changelog") instanceof String c ? c : "CHANGELOG.md";
                String readme = cfg.get("readme") instanceof String r ? r : "README.md";
                List<String> codePaths = cfg.get("codePaths") instanceof List<?> cp
                        ? cp.stream().map(Object::toString).toList()
                        : List.of();
                projects.add(new ProjectRequest(
                        s.gitlabPath(), s.displayName(), dev, live, docs, changelog, readme, codePaths,
                        stringList(cfg, "owners")));
            }
        }
        return new SaveSourcesRequest(vault, projects);
    }

    @PutMapping("/api/admin/sources")
    ResponseEntity<Void> saveAdminSources(@RequestBody SaveSourcesRequest body) {
        saveSourcesInternal(body);
        return ResponseEntity.noContent().build();
    }

    private void saveSourcesInternal(SaveSourcesRequest body) {
        SaveSources.VaultInput vault = body.vault() == null
                ? null
                : new SaveSources.VaultInput(
                        body.vault().path(), body.vault().mainBranch(), body.vault().defaultOwners());
        List<SaveSources.ProjectInput> projects = body.projects() == null
                ? List.of()
                : body.projects().stream()
                        .map(p -> new SaveSources.ProjectInput(
                                p.path(),
                                p.displayName(),
                                p.developBranch(),
                                p.liveBranch(),
                                p.docs(),
                                p.changelog(),
                                p.readme(),
                                p.codePaths(),
                                p.owners()))
                        .toList();
        completeSetup.saveSources(vault, projects);
    }

    private static List<String> stringList(Map<String, Object> config, String key) {
        Object value = config.get(key);
        return value instanceof List<?> list
                ? list.stream().filter(String.class::isInstance).map(String.class::cast).toList()
                : List.of();
    }

    private static @Nullable CurrentUser currentUser(HttpServletRequest request) {
        if (request.getAttribute("identity.currentUser") instanceof CurrentUser user) {
            return user;
        }
        return null;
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
