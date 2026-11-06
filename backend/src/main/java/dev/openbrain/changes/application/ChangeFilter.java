package dev.openbrain.changes.application;

import dev.openbrain.changes.ChangeKind;
import dev.openbrain.changes.LiveStage;
import java.time.LocalDate;
import org.jspecify.annotations.Nullable;

public record ChangeFilter(
        @Nullable String project,
        @Nullable LocalDate from,
        @Nullable LocalDate to,
        @Nullable LiveStage stage,
        @Nullable ChangeKind kind) {}
