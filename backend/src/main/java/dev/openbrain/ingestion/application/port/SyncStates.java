package dev.openbrain.ingestion.application.port;

import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import java.time.Instant;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** What the last sync of each source and ref did; the basis of the status page. */
public interface SyncStates {

    record State(
            SourceId source,
            RefKind ref,
            Instant lastAttemptAt,
            @Nullable Instant lastSuccessAt,
            @Nullable String error,
            List<String> warnings) {}

    /** A new snapshot was activated: success now, no error, these warnings. */
    void succeeded(SourceId source, RefKind ref, Instant at, List<String> warnings);

    /** Nothing to do (same commit): success now, error cleared, warnings stay as they were. */
    void unchanged(SourceId source, RefKind ref, Instant at);

    /** The sync could not bring the state up to date: the error is shown, the last good state and warnings stay. */
    void failed(SourceId source, RefKind ref, Instant at, String error);

    List<State> all();
}
