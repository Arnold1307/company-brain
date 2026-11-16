package dev.openbrain.ingestion.application.port;

import dev.openbrain.catalog.SourceRef;

/** Resolves the clone URL for a given {@link SourceRef}. */
@FunctionalInterface
public interface RemoteUrlResolver {

    String remoteUrl(SourceRef ref);
}
