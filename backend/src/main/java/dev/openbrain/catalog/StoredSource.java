package dev.openbrain.catalog;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Active row in the {@code source} table together with its persisted JSON configuration. */
public record StoredSource(
        SourceId id, SourceKind kind, String gitlabPath, String displayName, Map<String, Object> config) {

    public StoredSource {
        config = Collections.unmodifiableMap(new LinkedHashMap<>(config));
    }
}
