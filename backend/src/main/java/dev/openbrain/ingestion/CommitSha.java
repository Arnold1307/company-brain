package dev.openbrain.ingestion;

import java.util.regex.Pattern;

/** A git commit id (SHA-1 or SHA-256, lower-case hex). */
public record CommitSha(String value) {
    private static final Pattern HEX = Pattern.compile("[0-9a-f]{40}|[0-9a-f]{64}");

    public CommitSha {
        if (value == null || !HEX.matcher(value).matches()) {
            throw new IllegalArgumentException("not a commit sha");
        }
    }

    @Override
    public String toString() {
        return value;
    }
}
