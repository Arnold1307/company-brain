package dev.openbrain.changes.application.port;

import dev.openbrain.catalog.ProjectSource;

/** Read-only query for whether a merge request targets the configured live branch. */
public interface OpenLiveMergeRequests {
    boolean hasOpen(ProjectSource project);
}
