package dev.openbrain.setup.application;

import dev.openbrain.identity.application.port.PatGateway;
import dev.openbrain.identity.application.port.PatGateway.Failure;
import dev.openbrain.identity.application.port.PatGateway.GitLabAccount;
import dev.openbrain.identity.application.port.PatGateway.GitLabCallFailed;
import dev.openbrain.identity.application.port.PatGateway.GitLabProject;
import dev.openbrain.identity.application.port.PatGateway.ProjectPage;
import dev.openbrain.identity.application.port.PatGateway.TokenInfo;
import dev.openbrain.settings.Setting;
import dev.openbrain.settings.SettingSource;
import dev.openbrain.settings.application.SettingsService;
import dev.openbrain.setup.application.SetupException.Code;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * Verifies the service GitLab PAT (checking {@code read_api} and {@code read_repository} scopes), stores
 * {@code GITLAB_URL} and {@code GITLAB_PAT}, and lists readable projects with live-branch suggestions.
 */
public class ListGitLabProjects {

    private static final List<String> LIVE_BRANCH_CANDIDATES = List.of("prod", "production", "live", "release");

    public record GitLabChecked(String username, @Nullable LocalDate expiresAt, List<String> scopes) {
        public GitLabChecked {
            scopes = List.copyOf(scopes);
        }
    }

    public record ProjectSuggestion(
            long id,
            String pathWithNamespace,
            String name,
            String defaultBranch,
            List<String> branches,
            @Nullable String suggestedLiveBranch) {

        public ProjectSuggestion {
            branches = List.copyOf(branches);
        }
    }

    public record SuggestedProjectPage(List<ProjectSuggestion> items, boolean hasMore) {
        public SuggestedProjectPage {
            items = List.copyOf(items);
        }
    }

    private final PatGateway gitlab;
    private final SettingsService settings;
    private final Clock clock;

    public ListGitLabProjects(PatGateway gitlab, SettingsService settings, Clock clock) {
        this.gitlab = gitlab;
        this.settings = settings;
        this.clock = clock;
    }

    public GitLabChecked verifyAndSave(@Nullable String urlInput, @Nullable String patInput) {
        String effectiveUrl = (urlInput == null || urlInput.isBlank())
                ? settings.value(Setting.GITLAB_URL).orElse("https://gitlab.com")
                : urlInput.strip();
        String effectivePat = (patInput == null || patInput.isBlank())
                ? settings.value(Setting.GITLAB_PAT).orElse("")
                : patInput.strip();
        if (effectivePat.isEmpty()) {
            throw new SetupException(Code.GITLAB_PAT_INVALID, "GitLab lehnt diesen Zugriffstoken ab.");
        }

        GitLabAccount account;
        TokenInfo info;
        try {
            account = gitlab.account(effectiveUrl, effectivePat);
            info = gitlab.tokenInfo(effectiveUrl, effectivePat)
                    .orElseThrow(() -> new SetupException(
                            Code.GITLAB_SCOPE_MISSING,
                            "Dem Zugriffstoken fehlen die Berechtigungen read_api und read_repository."));
        } catch (GitLabCallFailed e) {
            throw mapFailure(e.failure());
        }

        if (!info.active()) {
            throw new SetupException(Code.GITLAB_PAT_INVALID, "GitLab lehnt diesen Zugriffstoken ab.");
        }
        LocalDate today = LocalDate.now(clock);
        if (info.expiresAt() != null && !info.expiresAt().isAfter(today.minusDays(1))) {
            throw new SetupException(
                    Code.GITLAB_PAT_EXPIRED,
                    "Dieser Zugriffstoken ist abgelaufen. Bitte in GitLab einen neuen erstellen.");
        }
        Set<String> scopes = info.scopes();
        boolean hasApi = scopes.contains("read_api") || scopes.contains("api");
        boolean hasRepo = scopes.contains("read_repository") || scopes.contains("write_repository") || scopes.contains("api");
        if (!hasApi || !hasRepo) {
            throw new SetupException(
                    Code.GITLAB_SCOPE_MISSING,
                    "Dem Zugriffstoken fehlen die Berechtigungen read_api und read_repository.");
        }

        Map<Setting, String> toSave = new EnumMap<>(Setting.class);
        if (settings.source(Setting.GITLAB_URL).orElse(SettingSource.DEFAULT) != SettingSource.ENV) {
            toSave.put(Setting.GITLAB_URL, effectiveUrl);
        }
        if (settings.source(Setting.GITLAB_PAT).orElse(SettingSource.DEFAULT) != SettingSource.ENV) {
            toSave.put(Setting.GITLAB_PAT, effectivePat);
        }
        if (!toSave.isEmpty()) {
            settings.save(toSave);
        }

        List<String> sortedScopes = scopes.stream().sorted().toList();
        return new GitLabChecked(account.username(), info.expiresAt(), sortedScopes);
    }

    public SuggestedProjectPage listProjects(@Nullable String search, int page) {
        String baseUrl = settings.value(Setting.GITLAB_URL).orElse("https://gitlab.com");
        String pat = settings.value(Setting.GITLAB_PAT)
                .orElseThrow(() -> new SetupException(Code.GITLAB_PAT_INVALID, "Kein GitLab-PAT hinterlegt."));
        ProjectPage raw;
        try {
            raw = gitlab.projects(baseUrl, pat, search == null ? "" : search, Math.max(1, page));
        } catch (GitLabCallFailed e) {
            throw mapFailure(e.failure());
        }
        List<ProjectSuggestion> suggestions = new ArrayList<>(raw.items().size());
        for (GitLabProject p : raw.items()) {
            String suggestedLive = suggestLiveBranch(p.defaultBranch(), p.branches());
            suggestions.add(new ProjectSuggestion(
                    p.id(), p.pathWithNamespace(), p.name(), p.defaultBranch(), p.branches(), suggestedLive));
        }
        return new SuggestedProjectPage(suggestions, raw.hasMore());
    }

    static @Nullable String suggestLiveBranch(String defaultBranch, List<String> branches) {
        for (String candidate : LIVE_BRANCH_CANDIDATES) {
            if (!candidate.equals(defaultBranch) && branches.contains(candidate)) {
                return candidate;
            }
        }
        return null;
    }

    private static SetupException mapFailure(Failure failure) {
        return switch (failure) {
            case INVALID -> new SetupException(Code.GITLAB_PAT_INVALID, "GitLab lehnt diesen Zugriffstoken ab.");
            case EXPIRED -> new SetupException(
                    Code.GITLAB_PAT_EXPIRED,
                    "Dieser Zugriffstoken ist abgelaufen. Bitte in GitLab einen neuen erstellen.");
            case FORBIDDEN -> new SetupException(
                    Code.GITLAB_SCOPE_MISSING,
                    "Dem Zugriffstoken fehlen die Berechtigungen read_api und read_repository.");
            case UNAVAILABLE -> new SetupException(
                    Code.GITLAB_UNREACHABLE, "GitLab ist unter dieser Adresse derzeit nicht erreichbar.");
        };
    }
}
