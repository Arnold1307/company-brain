package dev.openbrain.knowledge;

import org.jspecify.annotations.Nullable;

/**
 * A wikilink of a document as ingestion resolved it. {@code targetPath} is the one note the link points to and is set
 * exactly when the status is {@code RESOLVED}; ambiguous and dead links are kept and marked.
 */
public record LinkInput(
        String target,
        @Nullable String heading,
        @Nullable String alias,
        boolean embed,
        Status status,
        @Nullable String targetPath) {

    public enum Status {
        RESOLVED,
        AMBIGUOUS,
        DEAD
    }

    public LinkInput {
        if ((status == Status.RESOLVED) != (targetPath != null)) {
            throw new IllegalArgumentException("targetPath is set exactly for resolved links");
        }
    }
}
