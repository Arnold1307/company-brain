package dev.openbrain.ingestion.domain;

import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.identity.UserId;
import java.time.Instant;
import org.jspecify.annotations.Nullable;

public record FilePremise(
        long id,
        SourceId source,
        RefKind ref,
        String path,
        UserId createdBy,
        Instant createdAt,
        FilePremiseState state,
        @Nullable String checkedCommit,
        @Nullable Instant checkedAt,
        boolean everHeld,
        @Nullable String lastPresentCommit,
        @Nullable String reason) {}
