package dev.openbrain.settings;

import java.util.Set;

/** Published after one or more settings were persisted in the database. */
public record SettingsChanged(Set<Setting> changed) {

    public SettingsChanged {
        changed = Set.copyOf(changed);
    }
}
