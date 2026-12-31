package dev.openbrain.catalog.application;

import dev.openbrain.catalog.AiSettings;
import dev.openbrain.catalog.AuthSettings;
import dev.openbrain.catalog.Catalog;
import dev.openbrain.catalog.CatalogSettings;
import dev.openbrain.catalog.GitLabSettings;
import dev.openbrain.catalog.ProjectSource;
import dev.openbrain.catalog.SourceKind;
import dev.openbrain.catalog.SourceRef;
import dev.openbrain.catalog.StoredSource;
import dev.openbrain.catalog.VaultSettings;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Builds a runnable {@link Catalog} snapshot from runtime settings and active {@code source} rows. */
public final class BuildCatalog {

    private static final int DEFAULT_EMBEDDING_DIMENSIONS = 1024;
    private static final int DEFAULT_DAILY_DRIFT_CHECK_LIMIT = 200;

    public Optional<Catalog> build(CatalogSettings settings, List<StoredSource> sources) {
        if (settings.missingForSetup()) {
            return Optional.empty();
        }
        Optional<String> gitlabUrl = present(settings.gitlabUrl());
        Optional<String> gitlabPat = present(settings.gitlabPat());
        Optional<String> aiBaseUrl = present(settings.aiBaseUrl());
        Optional<String> aiApiKey = present(settings.aiApiKey());
        Optional<String> aiChatModel = present(settings.aiChatModel());
        Optional<String> aiEmbeddingModel = present(settings.aiEmbeddingModel());
        if (gitlabUrl.isEmpty()
                || gitlabPat.isEmpty()
                || aiBaseUrl.isEmpty()
                || aiApiKey.isEmpty()
                || aiChatModel.isEmpty()
                || aiEmbeddingModel.isEmpty()) {
            return Optional.empty();
        }
        Optional<StoredSource> vaultRow =
                sources.stream().filter(s -> s.kind() == SourceKind.VAULT).findFirst();
        if (vaultRow.isEmpty()) {
            return Optional.empty();
        }
        StoredSource vault = vaultRow.get();
        VaultSettings vaultSettings = new VaultSettings(
                stringValue(vault.config(), "mainBranch", "main"),
                stringList(vault.config(), "include", List.of("**/*.md")),
                stringList(vault.config(), "exclude", List.of()),
                stringValue(vault.config(), "proposalFolder", "inbox/"),
                stringList(vault.config(), "defaultOwners", List.of()));

        List<ProjectSource> projects = new ArrayList<>();
        for (StoredSource s : sources) {
            if (s.kind() != SourceKind.PROJECT) {
                continue;
            }
            Map<String, Object> cfg = s.config();
            projects.add(new ProjectSource(
                    new SourceRef(s.id(), SourceKind.PROJECT, s.gitlabPath()),
                    s.displayName().isBlank() ? s.gitlabPath() : s.displayName(),
                    stringValue(cfg, "developBranch", "main"),
                    stringValue(cfg, "liveBranch", "prod"),
                    stringValue(cfg, "changelog", "CHANGELOG.md"),
                    stringValue(cfg, "readme", "README.md"),
                    cfg.containsKey("docs") ? stringList(cfg, "docs", List.of()) : List.of("docs/**/*.md"),
                    stringList(cfg, "vaultPaths", List.of()),
                    stringList(cfg, "driftIgnorePaths", List.of()),
                    stringList(cfg, "owners", List.of()),
                    stringList(cfg, "codePaths", List.of())));
        }

        AiSettings aiSettings = new AiSettings(
                aiBaseUrl.get(),
                aiApiKey.get(),
                aiChatModel.get(),
                aiEmbeddingModel.get(),
                settings.aiEmbeddingDimensions().orElse(DEFAULT_EMBEDDING_DIMENSIONS),
                DEFAULT_DAILY_DRIFT_CHECK_LIMIT);
        GitLabSettings gitLabSettings = new GitLabSettings(
                gitlabUrl.get(),
                gitlabPat.get(),
                settings.gitlabWebhookSecret().orElse(""));
        AuthSettings authSettings = new AuthSettings(settings.localAuthEnabled());

        return Optional.of(new Catalog(
                new SourceRef(vault.id(), SourceKind.VAULT, vault.gitlabPath()),
                vaultSettings,
                projects,
                aiSettings,
                gitLabSettings,
                authSettings));
    }

    private static Optional<String> present(Optional<String> candidate) {
        return candidate.map(String::strip).filter(s -> !s.isEmpty());
    }

    private static String stringValue(Map<String, Object> config, String key, String fallback) {
        Object raw = config.get(key);
        if (raw instanceof String s && !s.isBlank()) {
            return s;
        }
        return fallback;
    }

    private static List<String> stringList(Map<String, Object> config, String key, List<String> fallback) {
        Object raw = config.get(key);
        if (!(raw instanceof List<?> items)) {
            return fallback;
        }
        List<String> result = new ArrayList<>(items.size());
        for (Object item : items) {
            if (item != null) {
                result.add(item.toString());
            }
        }
        return List.copyOf(result);
    }
}
