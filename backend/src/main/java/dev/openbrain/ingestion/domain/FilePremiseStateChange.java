package dev.openbrain.ingestion.domain;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import org.jspecify.annotations.Nullable;

public record FilePremiseStateChange(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) FilePremiseState state,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true) @Nullable String commit,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant at,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true) @Nullable String reason) {}
