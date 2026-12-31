package dev.openbrain.settings;

import java.util.Optional;
import java.util.Set;

/** Read-only view of effective runtime settings and their sources. */
public interface Settings {

    Optional<String> value(Setting s);

    Optional<SettingSource> source(Setting s);

    Set<Setting> missingForSetup();
}
