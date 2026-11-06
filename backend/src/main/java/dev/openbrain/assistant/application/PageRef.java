package dev.openbrain.assistant.application;

import dev.openbrain.catalog.SourceId;
import org.jspecify.annotations.Nullable;

public record PageRef(PageKind kind, @Nullable String id, @Nullable SourceId source, @Nullable String path) {
    public static PageRef none() { return new PageRef(PageKind.START, null, null, null); }
    public enum PageKind { START, CHANGES, PROJECT, FINDING, DOCUMENT, PROPOSAL }
}
