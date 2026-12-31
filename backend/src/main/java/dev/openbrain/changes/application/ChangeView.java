package dev.openbrain.changes.application;

import dev.openbrain.catalog.SourceId;
import dev.openbrain.changes.ChangeId;
import dev.openbrain.changes.ChangeKind;
import dev.openbrain.changes.LiveStage;
import java.time.Instant;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

public record ChangeView(
        ChangeId id,
        SourceId source,
        ChangeKind kind,
        Instant occurredAt,
        String author,
        String commit,
        String path,
        Optional<String> version,
        String text,
        LiveStage stage,
        @Nullable Instant liveSince) {}
