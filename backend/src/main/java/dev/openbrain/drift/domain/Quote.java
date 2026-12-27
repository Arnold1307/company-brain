package dev.openbrain.drift.domain;

import dev.openbrain.catalog.CommitSha;
import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import io.swagger.v3.oas.annotations.media.Schema;

public record Quote(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) SourceId source,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String path,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) RefKind ref,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) CommitSha commit,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String text) implements Evidence {
    public Quote(SourceId source, String path, RefKind ref, String commit, String text) {
        this(source, path, ref, new CommitSha(commit), text);
    }
}
