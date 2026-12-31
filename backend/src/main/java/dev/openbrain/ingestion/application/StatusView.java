package dev.openbrain.ingestion.application;

import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceKind;
import dev.openbrain.platform.StatusNote;
import java.time.Instant;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** The operating state a person may see: their readable sources with the sync state per ref, plus module notes. */
public record StatusView(List<SourceStatus> sources, List<StatusNote> notes) {

    public record SourceStatus(long id, String name, SourceKind kind, List<RefStatus> refs) {}

    /**
     * {@code activeCommit} is the last good state that readers see; {@code error} says why the latest sync did not
     * bring it up to date (a short text, no repository content); {@code warnings} are things worth fixing.
     */
    public record RefStatus(
            RefKind ref,
            @Nullable String activeCommit,
            @Nullable Instant lastAttemptAt,
            @Nullable Instant lastSuccessAt,
            @Nullable String error,
            List<String> warnings) {}
}
