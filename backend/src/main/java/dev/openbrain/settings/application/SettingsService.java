package dev.openbrain.settings.application;

import dev.openbrain.catalog.EnvSource;
import dev.openbrain.settings.Setting;
import dev.openbrain.settings.SettingSource;
import dev.openbrain.settings.Settings;
import dev.openbrain.settings.SettingsChanged;
import dev.openbrain.settings.application.port.SettingsStore;
import java.util.EnumSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;

/**
 * Resolves settings with precedence {@code ENV > DB > DEFAULT}, rejects writes to environment-controlled keys, and
 * emits {@link SettingsChanged} upon updates.
 */
public class SettingsService implements Settings {

    private static final Logger log = LoggerFactory.getLogger(SettingsService.class);

    private final SettingsStore store;
    private final EnvSource env;
    private final ApplicationEventPublisher events;
    private final Set<String> warnedLegacy = ConcurrentHashMap.newKeySet();

    public SettingsService(SettingsStore store, EnvSource env, ApplicationEventPublisher events) {
        this.store = store;
        this.env = env;
        this.events = events;
    }

    @Override
    public Optional<String> value(Setting s) {
        Optional<String> fromEnv = envValue(s);
        if (fromEnv.isPresent()) {
            return fromEnv;
        }
        String fromDb = store.loadAll().get(s);
        if (fromDb != null && !fromDb.isBlank()) {
            return Optional.of(fromDb);
        }
        return s.defaultValue();
    }

    @Override
    public Optional<SettingSource> source(Setting s) {
        if (envValue(s).isPresent()) {
            return Optional.of(SettingSource.ENV);
        }
        String fromDb = store.loadAll().get(s);
        if (fromDb != null && !fromDb.isBlank()) {
            return Optional.of(SettingSource.DB);
        }
        return s.defaultValue().isPresent() ? Optional.of(SettingSource.DEFAULT) : Optional.empty();
    }

    @Override
    public Set<Setting> missingForSetup() {
        Map<Setting, String> dbValues = store.loadAll();
        EnumSet<Setting> missing = EnumSet.noneOf(Setting.class);
        for (Setting s : Setting.values()) {
            if (!s.requiredForSetup()) {
                continue;
            }
            if (envValue(s).isPresent()) {
                continue;
            }
            String db = dbValues.get(s);
            if (db != null && !db.isBlank()) {
                continue;
            }
            if (s.defaultValue().isPresent()) {
                continue;
            }
            missing.add(s);
        }
        return Set.copyOf(missing);
    }

    public void save(Map<Setting, String> values) {
        if (values.isEmpty()) {
            return;
        }
        for (Map.Entry<Setting, String> entry : values.entrySet()) {
            Setting key = entry.getKey();
            if (entry.getValue() == null) {
                throw new IllegalArgumentException("Setting " + key.envName() + " must not be null");
            }
            if (envValue(key).isPresent()) {
                throw new IllegalArgumentException(
                        "Setting " + key.envName() + " is controlled by environment and cannot be overwritten");
            }
        }
        for (Map.Entry<Setting, String> entry : values.entrySet()) {
            store.upsert(entry.getKey(), entry.getValue());
        }
        events.publishEvent(new SettingsChanged(values.keySet()));
    }

    private Optional<String> envValue(Setting s) {
        Map<String, String> vars = env.variables();
        String direct = vars.get(s.envName());
        if (direct != null && !direct.isBlank()) {
            return Optional.of(direct);
        }
        for (String legacy : s.legacyEnvNames()) {
            String legacyValue = vars.get(legacy);
            if (legacyValue != null && !legacyValue.isBlank()) {
                if (warnedLegacy.add(legacy)) {
                    log.warn("Umgebungsvariable {} ist veraltet, bitte {} verwenden", legacy, s.envName());
                }
                return Optional.of(legacyValue);
            }
        }
        return Optional.empty();
    }
}
