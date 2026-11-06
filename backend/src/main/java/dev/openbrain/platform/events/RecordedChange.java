package dev.openbrain.platform.events;

import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;

/** Immutable, content-minimal change snapshot used by asynchronous analysis. */
public record RecordedChange(long id, SourceId source, String kind, RefKind ref, String commit, String path,
        String text, String category, boolean live, boolean baseline) {}
