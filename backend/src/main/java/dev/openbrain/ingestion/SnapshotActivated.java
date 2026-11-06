package dev.openbrain.ingestion;

import dev.openbrain.catalog.CommitSha;
import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import java.util.Optional;

/**
 * Published after a sync made a new snapshot the active state of a source and ref. {@code previous} is the commit of
 * the state it replaced; {@code firstSync} is true when there was none.
 */
public record SnapshotActivated(
        SourceId source, RefKind ref, CommitSha commit, Optional<CommitSha> previous, boolean firstSync) {}
