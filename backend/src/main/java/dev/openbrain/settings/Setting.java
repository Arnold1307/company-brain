package dev.openbrain.settings;

import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

/** All runtime settings configurable via environment variables or {@code app_setting}. */
public enum Setting {
    GITLAB_URL("GITLAB_URL", List.of(), false, true, "https://gitlab.com"),
    GITLAB_PAT("GITLAB_PAT", List.of("OPEN_BRAIN_GITLAB_SERVICE_TOKEN"), true, true, null),
    GITLAB_WEBHOOK_SECRET("GITLAB_WEBHOOK_SECRET", List.of("OPEN_BRAIN_WEBHOOK_SECRET"), true, false, null),
    AI_BASE_URL("AI_BASE_URL", List.of(), false, true, null),
    AI_API_KEY("AI_API_KEY", List.of("OPEN_BRAIN_AI_KEY"), true, true, null),
    AI_CHAT_MODEL("AI_CHAT_MODEL", List.of(), false, true, null),
    AI_EMBEDDING_MODEL("AI_EMBEDDING_MODEL", List.of(), false, true, null),
    AI_EMBEDDING_DIMENSIONS("AI_EMBEDDING_DIMENSIONS", List.of(), false, false, null),
    PUBLIC_URL("PUBLIC_URL", List.of("OPEN_BRAIN_PUBLIC_URL"), false, false, null);

    private final String envName;

    @SuppressWarnings("ImmutableEnumChecker")
    private final List<String> legacyEnvNames;

    private final boolean secret;
    private final boolean requiredForSetup;
    private final @Nullable String defaultValue;

    Setting(
            String envName,
            List<String> legacyEnvNames,
            boolean secret,
            boolean requiredForSetup,
            @Nullable String defaultValue) {
        this.envName = envName;
        this.legacyEnvNames = List.copyOf(legacyEnvNames);
        this.secret = secret;
        this.requiredForSetup = requiredForSetup;
        this.defaultValue = defaultValue;
    }

    public String envName() {
        return envName;
    }

    public List<String> legacyEnvNames() {
        return legacyEnvNames;
    }

    public boolean secret() {
        return secret;
    }

    public boolean requiredForSetup() {
        return requiredForSetup;
    }

    public Optional<String> defaultValue() {
        return Optional.ofNullable(defaultValue);
    }
}
