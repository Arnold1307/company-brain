package dev.openbrain.drift.application;

import dev.openbrain.drift.domain.FindingOrigin;
import dev.openbrain.drift.domain.FindingStatus;
import org.jspecify.annotations.Nullable;

/** {@code path} matches findings that quote this vault file or searched it without a hit. */
public record FindingFilter(
        @Nullable FindingStatus status,
        @Nullable String project,
        @Nullable FindingOrigin origin,
        @Nullable String owner,
        @Nullable String path) {
    public FindingFilter(@Nullable FindingStatus status, @Nullable String project, @Nullable FindingOrigin origin, @Nullable String owner) {
        this(status, project, origin, owner, null);
    }

    public FindingFilter(@Nullable FindingStatus status, @Nullable String project, @Nullable FindingOrigin origin) {
        this(status, project, origin, null, null);
    }
}
