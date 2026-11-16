package dev.openbrain.settings.application.port;

import dev.openbrain.settings.Setting;
import java.util.Map;

/** Persistent backing store for non-environment settings. Secret settings are encrypted by the adapter. */
public interface SettingsStore {

    Map<Setting, String> loadAll();

    void upsert(Setting s, String plainValue);
}
