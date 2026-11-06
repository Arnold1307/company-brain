package dev.openbrain.ingestion.application;

import dev.openbrain.catalog.RefKind;

/** Payload of a {@code sync} job: which source and ref to bring up to date. It carries no commit; the job fetches. */
public record SyncJob(long source, RefKind ref) {

    public static final String TYPE = "sync";
}
