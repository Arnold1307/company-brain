package dev.openbrain.drift.domain;

import dev.openbrain.catalog.SourceId;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

public record SearchedArea(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) SourceId source,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<String> paths,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<String> rejectedCandidates) implements Evidence {
    public SearchedArea {
        paths = List.copyOf(paths);
        rejectedCandidates = List.copyOf(rejectedCandidates);
    }
}
