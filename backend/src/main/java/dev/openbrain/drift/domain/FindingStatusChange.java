package dev.openbrain.drift.domain;

import dev.openbrain.identity.UserId;
import java.time.Instant;
import org.jspecify.annotations.Nullable;

public record FindingStatusChange(
        @Nullable FindingStatus from,
        FindingStatus to,
        @Nullable UserId actor,
        Instant at,
        @Nullable String reason) {}
