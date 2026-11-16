package dev.openbrain.settings.adapter.in;

import dev.openbrain.settings.Setting;
import dev.openbrain.settings.SettingSource;
import dev.openbrain.settings.Settings;
import dev.openbrain.settings.application.SettingsService;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Admin read/write view of runtime settings under {@code /api/admin/settings}. Secrets are returned only as
 * {@code {"set": true|false, "source": "ENV"|"DB"|null}} and never in plaintext.
 */
@RestController
@RequestMapping("/api/admin/settings")
class SettingsController {

    private final Settings settings;
    private final SettingsService settingsService;

    SettingsController(Settings settings, SettingsService settingsService) {
        this.settings = settings;
        this.settingsService = settingsService;
    }

    record SettingEntryJson(boolean secret, boolean set, @Nullable String value, @Nullable String source) {}

    @GetMapping
    Map<String, SettingEntryJson> getAll() {
        Map<String, SettingEntryJson> result = new LinkedHashMap<>();
        for (Setting s : Setting.values()) {
            Optional<String> val = settings.value(s);
            Optional<SettingSource> src = settings.source(s);
            result.put(
                    s.name(),
                    new SettingEntryJson(
                            s.secret(),
                            val.isPresent(),
                            s.secret() ? null : val.orElse(null),
                            src.map(SettingSource::name).orElse(null)));
        }
        return result;
    }

    @PutMapping
    ResponseEntity<Void> save(@RequestBody Map<String, String> values) {
        Map<Setting, String> toSave = new EnumMap<>(Setting.class);
        for (Map.Entry<String, String> entry : values.entrySet()) {
            Setting key = Setting.valueOf(entry.getKey());
            if (settings.source(key).orElse(SettingSource.DEFAULT) == SettingSource.ENV) {
                continue;
            }
            if (entry.getValue() != null && !entry.getValue().isBlank()) {
                toSave.put(key, entry.getValue().strip());
            }
        }
        if (!toSave.isEmpty()) {
            settingsService.save(toSave);
        }
        return ResponseEntity.noContent().build();
    }
}
