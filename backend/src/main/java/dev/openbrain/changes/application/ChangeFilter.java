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
        @Nullable ChangeKind kind,
        int page,
        int pageSize) {

    public static final int DEFAULT_PAGE_SIZE = 50;
    public static final int MAX_PAGE_SIZE = 500;

    public ChangeFilter(
            @Nullable String project,
            @Nullable LocalDate from,
            @Nullable LocalDate to,
            @Nullable LiveStage stage,
            @Nullable ChangeKind kind) {
        this(project, from, to, stage, kind, 0, MAX_PAGE_SIZE);
    }
}
