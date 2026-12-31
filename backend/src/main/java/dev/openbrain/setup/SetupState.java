package dev.openbrain.setup;

import dev.openbrain.catalog.CatalogHolder;
import dev.openbrain.identity.application.port.AccountRepository;
import dev.openbrain.settings.Setting;
import dev.openbrain.settings.SettingSource;
import dev.openbrain.settings.Settings;
import java.util.EnumMap;
import java.util.Map;
import java.util.Set;

/**
 * Computes whether initial setup is still required and exposes the current {@link SetupStatus} without secret values.
 */
public class SetupState {

    public record SetupStatus(
            boolean adminExists,
            Set<Setting> missing,
            boolean vaultChosen,
            Map<Setting, SettingSource> sources) {

        public SetupStatus {
            missing = Set.copyOf(missing);
            sources = Map.copyOf(sources);
        }
    }

    private final Settings settings;
    private final AccountRepository accounts;
    private final CatalogHolder catalogHolder;
    private final boolean yamlConfigured;

    public SetupState(Settings settings, AccountRepository accounts, CatalogHolder catalogHolder) {
        this(settings, accounts, catalogHolder, false);
    }

    public SetupState(
            Settings settings, AccountRepository accounts, CatalogHolder catalogHolder, boolean yamlConfigured) {
        this.settings = settings;
        this.accounts = accounts;
        this.catalogHolder = catalogHolder;
        this.yamlConfigured = yamlConfigured;
    }

    public boolean required() {
        SetupStatus s = status();
        return !s.missing().isEmpty() || !s.vaultChosen() || (!yamlConfigured && !s.adminExists());
    }

    public SetupStatus status() {
        boolean adminExists = accounts.hasActiveAdmin();
        Set<Setting> missing = settings.missingForSetup();
        boolean vaultChosen = catalogHolder.current().isPresent();
        Map<Setting, SettingSource> sources = new EnumMap<>(Setting.class);
        for (Setting setting : Setting.values()) {
            settings.source(setting).ifPresent(src -> sources.put(setting, src));
        }
        return new SetupStatus(adminExists, missing, vaultChosen, sources);
    }
}
