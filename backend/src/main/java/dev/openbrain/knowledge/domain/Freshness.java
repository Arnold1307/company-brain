package dev.openbrain.knowledge.domain;

import java.time.Instant;

/** How current a document is: commits on its branch since its last change, and when that change was. */
public record Freshness(int commitsBehind, Instant lastChangedAt) {

    public Freshness {
        if (commitsBehind < 0) {
            throw new IllegalArgumentException("commitsBehind must not be negative");
        }
    }
}
