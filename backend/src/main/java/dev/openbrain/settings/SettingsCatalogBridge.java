package dev.openbrain.settings;

import dev.openbrain.catalog.Catalog;
import dev.openbrain.catalog.CatalogSettings;
import dev.openbrain.settings.application.SettingsService;
import dev.openbrain.settings.application.port.SettingsStore;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.atomic.AtomicBoolean;

/** Bridges {@link SettingsService} and {@link CatalogSettings} without creating a module cycle. */
final class SettingsCatalogBridge implements CatalogSettings {

    private final SettingsService settings;
    private final SettingsStore store;
    private final AtomicBoolean localAuthEnabled = new AtomicBoolean(true);

    SettingsCatalogBridge(SettingsService settings, SettingsStore store) {
        this.settings = settings;
        this.store = store;
    }

    @Override
    public Optional<String> gitlabUrl() {
        return settings.value(Setting.GITLAB_URL);
    }

    @Override
    public Optional<String> gitlabPat() {
        return settings.value(Setting.GITLAB_PAT);
    }

    @Override
    public Optional<String> gitlabWebhookSecret() {
        return settings.value(Setting.GITLAB_WEBHOOK_SECRET);
    }

    @Override
    public Optional<String> aiBaseUrl() {
        return settings.value(Setting.AI_BASE_URL);
    }

    @Override
    public Optional<String> aiApiKey() {
        return settings.value(Setting.AI_API_KEY);
    }

    @Override
    public Optional<String> aiChatModel() {
        return settings.value(Setting.AI_CHAT_MODEL);
    }

    @Override
    public Optional<String> aiEmbeddingModel() {
        return settings.value(Setting.AI_EMBEDDING_MODEL);
    }

    @Override
    public OptionalInt aiEmbeddingDimensions() {
        Optional<String> raw = settings.value(Setting.AI_EMBEDDING_DIMENSIONS);
        if (raw.isEmpty()) {
            return OptionalInt.empty();
        }
        try {
            int value = Integer.parseInt(raw.get().strip());
            return value > 0 ? OptionalInt.of(value) : OptionalInt.empty();
        } catch (NumberFormatException ignored) {
            return OptionalInt.empty();
        }
    }

    @Override
    public boolean missingForSetup() {
        return !settings.missingForSetup().isEmpty();
    }

    @Override
    public boolean localAuthEnabled() {
        return localAuthEnabled.get();
    }

    @Override
    public void applyAuthOverride(boolean enabled) {
        localAuthEnabled.set(enabled);
    }

    @Override
    public boolean isDatabaseEmpty() {
        return store.loadAll().isEmpty();
    }

    @Override
    public void importInitialFrom(Catalog yaml) {
        Map<Setting, String> candidates = new LinkedHashMap<>();
        candidates.put(Setting.GITLAB_URL, yaml.gitlab().baseUrl());
        candidates.put(Setting.GITLAB_PAT, yaml.gitlab().serviceToken());
        if (!yaml.gitlab().webhookSecret().isBlank()) {
            candidates.put(Setting.GITLAB_WEBHOOK_SECRET, yaml.gitlab().webhookSecret());
        }
        candidates.put(Setting.AI_BASE_URL, yaml.ai().baseUrl());
        candidates.put(Setting.AI_API_KEY, yaml.ai().apiKey());
        candidates.put(Setting.AI_CHAT_MODEL, yaml.ai().chatModel());
        candidates.put(Setting.AI_EMBEDDING_MODEL, yaml.ai().embeddingModel());
        candidates.put(Setting.AI_EMBEDDING_DIMENSIONS, Integer.toString(yaml.ai().embeddingDimensions()));

        Map<Setting, String> toSave = new LinkedHashMap<>();
        for (Map.Entry<Setting, String> entry : candidates.entrySet()) {
            Setting key = entry.getKey();
            String value = entry.getValue();
            if (value == null || value.isBlank()) {
                continue;
            }
            if (settings.source(key).orElse(null) == SettingSource.ENV) {
                continue;
            }
            toSave.put(key, value);
        }
        if (!toSave.isEmpty()) {
            settings.save(toSave);
        }
    }
}
