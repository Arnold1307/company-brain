package dev.openbrain.docgen.domain;

/** Strongly typed identifier of a {@link DocRun}. */
public record DocRunId(long value) {

    public DocRunId {
        if (value <= 0) {
            throw new IllegalArgumentException("DocRunId must be positive");
        }
    }
}
