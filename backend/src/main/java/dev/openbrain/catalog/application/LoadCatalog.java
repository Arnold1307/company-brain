package dev.openbrain.catalog.application;

import dev.openbrain.catalog.AiSettings;
import dev.openbrain.catalog.AuthSettings;
import dev.openbrain.catalog.Catalog;
import dev.openbrain.catalog.GitLabSettings;
import dev.openbrain.catalog.InvalidCatalogException;
import dev.openbrain.catalog.ProjectSource;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.catalog.SourceKind;
import dev.openbrain.catalog.SourceRef;
import dev.openbrain.catalog.VaultSettings;
import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.error.YAMLException;

/**
 * Reads and validates the central configuration {@code open-brain.yaml}. Secrets are referenced by the name of an
 * environment variable; error messages name the variable, never a value.
 */
public class LoadCatalog {

    private static final int DEFAULT_DAILY_DRIFT_CHECK_LIMIT = 200;

    public Catalog load(Path file, Map<String, String> env) {
        Map<String, Object> root = readYaml(file);
        Problems problems = new Problems();

        Map<String, Object> gitlab = section(root, "gitlab", problems);
        String gitlabBaseUrl = required(gitlab, "gitlab.baseUrl", "baseUrl", problems);
        if (hasCredentials(gitlabBaseUrl)) {
            problems.add("gitlab.baseUrl must not contain credentials (user:token@); the token comes from serviceTokenEnv");
        }
        String serviceToken = secret(gitlab, "gitlab.serviceTokenEnv", "serviceTokenEnv", env, problems);
        String webhookSecret = secret(gitlab, "gitlab.webhookSecretEnv", "webhookSecretEnv", env, problems);

        Map<String, Object> vault = section(root, "vault", problems);
        String vaultProject = required(vault, "vault.project", "project", problems);
        VaultSettings vaultSettings = new VaultSettings(
                text(vault, "vault.mainBranch", "mainBranch", "main", problems),
                list(vault, "vault.include", "include", List.of("**/*.md"), problems),
                list(vault, "vault.exclude", "exclude", List.of(), problems),
                text(vault, "vault.proposalFolder", "proposalFolder", "inbox/", problems),
                list(vault, "vault.defaultOwners", "defaultOwners", List.of(), problems));

        Set<String> seen = new HashSet<>();
        if (!vaultProject.isEmpty()) {
            seen.add(vaultProject);
        }
        List<ProjectSource> projects = new ArrayList<>();
        List<Map<String, Object>> projectNodes = objectList(root, "projects", problems);
        for (int i = 0; i < projectNodes.size(); i++) {
            projects.add(readProject(projectNodes.get(i), "projects[" + i + "]", seen, problems));
        }

        Map<String, Object> ai = section(root, "ai", problems);
        AiSettings aiSettings = new AiSettings(
                required(ai, "ai.baseUrl", "baseUrl", problems),
                secret(ai, "ai.apiKeyEnv", "apiKeyEnv", env, problems),
                required(ai, "ai.chatModel", "chatModel", problems),
                required(ai, "ai.embeddingModel", "embeddingModel", problems),
                positiveInt(ai, "ai.embeddingDimensions", "embeddingDimensions", null, problems),
                positiveInt(
                        ai, "ai.dailyDriftCheckLimit", "dailyDriftCheckLimit", DEFAULT_DAILY_DRIFT_CHECK_LIMIT, problems),
                Duration.ofSeconds(positiveInt(
                        ai, "ai.chatTimeoutSeconds", "chatTimeoutSeconds",
                        (int) AiSettings.DEFAULT_CHAT_TIMEOUT.toSeconds(), problems)),
                Duration.ofSeconds(positiveInt(
                        ai, "ai.embeddingTimeoutSeconds", "embeddingTimeoutSeconds",
                        (int) AiSettings.DEFAULT_EMBEDDING_TIMEOUT.toSeconds(), problems)));

        AuthSettings auth = readAuth(root, problems);

        if (!problems.isEmpty()) {
            throw InvalidCatalogException.of(file.toString(), problems.all());
        }
        return new Catalog(
                new SourceRef(SourceId.UNASSIGNED, SourceKind.VAULT, vaultProject),
                vaultSettings,
                projects,
                aiSettings,
                new GitLabSettings(gitlabBaseUrl, serviceToken, webhookSecret),
                auth);
    }

    private static boolean hasCredentials(String url) {
        try {
            return java.net.URI.create(url).getRawUserInfo() != null;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /** {@code auth} is optional; without it local sign-in is enabled. */
    private static AuthSettings readAuth(Map<String, Object> root, Problems problems) {
        if (root.get("auth") == null) {
            return new AuthSettings(true);
        }
        Map<String, Object> auth = section(root, "auth", problems);
        if (auth.get("local") == null) {
            return new AuthSettings(true);
        }
        Object enabled = section(auth, "local", problems).get("enabled");
        if (enabled == null) {
            return new AuthSettings(true);
        }
        if (!(enabled instanceof Boolean flag)) {
            problems.add("auth.local.enabled must be true or false");
            return new AuthSettings(true);
        }
        return new AuthSettings(flag);
    }

    private ProjectSource readProject(Map<String, Object> node, String path, Set<String> seen, Problems problems) {
        String project = required(node, path + ".project", "project", problems);
        if (!project.isEmpty() && !seen.add(project)) {
            problems.add("duplicate project " + project + " at " + path);
        }
        String develop = text(node, path + ".developBranch", "developBranch", "main", problems);
        String live = required(node, path + ".liveBranch", "liveBranch", problems);
        if (develop.equals(live)) {
            problems.add(path + ": liveBranch must differ from developBranch (both are '" + live + "' for " + project + ")");
        }
        return new ProjectSource(
                new SourceRef(SourceId.UNASSIGNED, SourceKind.PROJECT, project),
                text(node, path + ".displayName", "displayName", project, problems),
                develop,
                live,
                text(node, path + ".changelog", "changelog", "CHANGELOG.md", problems),
                text(node, path + ".readme", "readme", "README.md", problems),
                list(node, path + ".docs", "docs", List.of(), problems),
                list(node, path + ".vaultPaths", "vaultPaths", List.of(), problems),
                list(node, path + ".driftIgnorePaths", "driftIgnorePaths", List.of(), problems),
                list(node, path + ".owners", "owners", List.of(), problems),
                list(node, path + ".codePaths", "codePaths", List.of(), problems));
    }

    private static Map<String, Object> readYaml(Path file) {
        LoaderOptions options = new LoaderOptions();
        options.setAllowDuplicateKeys(false);
        Object parsed;
        try (Reader reader = Files.newBufferedReader(file)) {
            parsed = new Yaml(new SafeConstructor(options)).load(reader);
        } catch (IOException e) {
            throw new InvalidCatalogException("Cannot read configuration " + file + ": " + e);
        } catch (YAMLException e) {
            throw new InvalidCatalogException("Cannot parse configuration " + file + ": " + e.getMessage());
        }
        if (parsed == null) {
            throw new InvalidCatalogException("Configuration " + file + " is empty");
        }
        Map<String, Object> root = asMap(parsed);
        if (root == null) {
            throw new InvalidCatalogException("Configuration " + file + " must be a YAML mapping at the top level");
        }
        return root;
    }

    @SuppressWarnings("unchecked")
    private static @Nullable Map<String, Object> asMap(@Nullable Object value) {
        return value instanceof Map<?, ?> ? (Map<String, Object>) value : null;
    }

    private static Map<String, Object> section(Map<String, Object> parent, String key, Problems problems) {
        Object value = parent.get(key);
        if (value == null) {
            problems.add(key + " is required");
            return Map.of();
        }
        Map<String, Object> map = asMap(value);
        if (map == null) {
            problems.add(key + " must be a mapping");
            return Map.of();
        }
        return map;
    }

    private static List<Map<String, Object>> objectList(Map<String, Object> parent, String key, Problems problems) {
        Object value = parent.get(key);
        if (value == null) {
            return List.of();
        }
        if (!(value instanceof List<?> items)) {
            problems.add(key + " must be a list");
            return List.of();
        }
        List<Map<String, Object>> result = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            Map<String, Object> item = asMap(items.get(i));
            if (item == null) {
                problems.add(key + "[" + i + "] must be a mapping");
            } else {
                result.add(item);
            }
        }
        return result;
    }

    /** A mandatory, non-blank string. Returns "" after recording a problem. */
    private static String required(Map<String, Object> node, String path, String key, Problems problems) {
        Object value = node.get(key);
        if (value == null || (value instanceof String s && s.isBlank())) {
            problems.add(path + " is required");
            return "";
        }
        if (!(value instanceof String s)) {
            problems.add(path + " must be a string");
            return "";
        }
        return s;
    }

    private static String text(Map<String, Object> node, String path, String key, String fallback, Problems problems) {
        Object value = node.get(key);
        if (value == null) {
            return fallback;
        }
        if (!(value instanceof String s)) {
            problems.add(path + " must be a string");
            return fallback;
        }
        return s;
    }

    private static List<String> list(
            Map<String, Object> node, String path, String key, List<String> fallback, Problems problems) {
        Object value = node.get(key);
        if (value == null) {
            return fallback;
        }
        if (!(value instanceof List<?> items) || !items.stream().allMatch(String.class::isInstance)) {
            problems.add(path + " must be a list of strings");
            return fallback;
        }
        return items.stream().map(String.class::cast).toList();
    }

    private static int positiveInt(
            Map<String, Object> node, String path, String key, @Nullable Integer fallback, Problems problems) {
        Object value = node.get(key);
        if (value == null && fallback != null) {
            return fallback;
        }
        if (value instanceof Integer i && i > 0) {
            return i;
        }
        problems.add(path + " must be a positive integer");
        return 1;
    }

    /** Reads the name of an environment variable from the file and resolves its value. */
    private static String secret(
            Map<String, Object> node, String path, String key, Map<String, String> env, Problems problems) {
        String variable = required(node, path, key, problems);
        if (variable.isEmpty()) {
            return "";
        }
        String value = env.get(variable);
        if (value == null || value.isBlank()) {
            problems.add("environment variable " + variable + " is not set (referenced by " + path + ")");
            return "";
        }
        return value;
    }

    private static final class Problems {
        private final List<String> messages = new ArrayList<>();

        void add(String message) {
            messages.add(message);
        }

        boolean isEmpty() {
            return messages.isEmpty();
        }

        List<String> all() {
            return messages;
        }
    }
}
