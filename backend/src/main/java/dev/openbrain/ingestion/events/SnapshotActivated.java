package dev.openbrain.ingestion.events;

import dev.openbrain.catalog.CommitSha;
import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import java.util.Optional;

/** Published after a sync made a new snapshot active. */
public record SnapshotActivated(
        SourceId source, RefKind ref, CommitSha commit, Optional<CommitSha> previous, boolean firstSync) {}
