package dev.openbrain.catalog.application.port;

import dev.openbrain.catalog.SourceId;
import dev.openbrain.catalog.SourceKind;
import dev.openbrain.catalog.StoredSource;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/** Persistence of the {@code source} table. */
public interface SourceRegistry {

    record Entry(SourceKind kind, String gitlabPath, String displayName, Map<String, Object> config) {}

    /** Inserts or updates the source, marks it active and returns its id. */
    SourceId upsert(Entry entry);

    /** Marks every source whose GitLab path is not in the given collection as inactive. */
    void deactivateAllExcept(Collection<String> gitlabPaths);

    /** Returns all active sources ordered by id. */
    List<StoredSource> listActive();
}
