package dev.openbrain.catalog;

import com.fasterxml.jackson.annotation.JsonCreator;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.regex.Pattern;

/** A git commit id (SHA-1 or SHA-256, lower-case hex). */
public record CommitSha(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) String value) {
    private static final Pattern HEX = Pattern.compile("[0-9a-f]{40}|[0-9a-f]{64}");

    public CommitSha {
        if (value == null || !HEX.matcher(value).matches()) {
            throw new IllegalArgumentException("not a commit sha");
        }
    }

    /** Reads the id from a plain JSON string, the form the browser sends it in. */
    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static CommitSha fromJson(String value) {
        return new CommitSha(value);
    }

    @Override
    public String toString() {
        return value;
    }
}
