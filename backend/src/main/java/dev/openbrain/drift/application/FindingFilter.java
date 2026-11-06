package dev.openbrain.drift.application;

import dev.openbrain.drift.domain.FindingOrigin;
import dev.openbrain.drift.domain.FindingStatus;
import org.jspecify.annotations.Nullable;

public record FindingFilter(
        @Nullable FindingStatus status,
        @Nullable String project,
        @Nullable FindingOrigin origin) {}
