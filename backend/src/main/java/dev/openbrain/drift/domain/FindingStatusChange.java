package dev.openbrain.drift.domain;

import dev.openbrain.identity.UserId;
import java.time.Instant;
import io.swagger.v3.oas.annotations.media.Schema;
import org.jspecify.annotations.Nullable;

public record FindingStatusChange(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true) @Nullable FindingStatus from,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED)
        FindingStatus to,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) @Nullable UserId actor,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED)
        Instant at,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true) @Nullable String reason) {}
