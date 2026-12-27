package dev.openbrain.ingestion.application;

import dev.openbrain.catalog.RefKind;
import dev.openbrain.ingestion.domain.FilePremiseState;
import dev.openbrain.ingestion.domain.FilePremiseStateChange;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import org.jspecify.annotations.Nullable;

public record FilePremiseView(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long id,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long source,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) RefKind ref,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String path,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) FilePremiseState state,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true) @Nullable String checkedCommit,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true) @Nullable Instant checkedAt,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true) @Nullable String lastPresentCommit,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true) @Nullable String reason,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant createdAt,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean canDelete,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<FilePremiseStateChange> history) {
    public FilePremiseView {
        history = List.copyOf(history);
    }
}
