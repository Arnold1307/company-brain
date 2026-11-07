package dev.openbrain.changes.adapter.in;

import dev.openbrain.changes.ChangeKind;
import dev.openbrain.changes.LiveStage;
import dev.openbrain.changes.application.ChangeFilter;
import dev.openbrain.changes.application.ChangePage;
import dev.openbrain.changes.application.ListChanges;
import dev.openbrain.identity.AccessScope;
import java.time.LocalDate;
import java.util.Locale;
import org.jspecify.annotations.Nullable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/changes")
class ChangesController {

    private final ListChanges changes;

    ChangesController(ListChanges changes) {
        this.changes = changes;
    }

    @GetMapping
    ChangePage list(
            AccessScope scope,
            @RequestParam(name = "project", required = false) @Nullable String project,
            @RequestParam(name = "from", required = false) @Nullable LocalDate from,
            @RequestParam(name = "to", required = false) @Nullable LocalDate to,
            @RequestParam(name = "stage", required = false) @Nullable String stage,
            @RequestParam(name = "kind", required = false) @Nullable String kind,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "pageSize", required = false) @Nullable Integer pageSize,
            @RequestParam(name = "size", required = false) @Nullable Integer size) {
        int effectivePageSize = pageSize != null ? pageSize : (size != null ? size : ChangeFilter.DEFAULT_PAGE_SIZE);
        return changes.list(scope, new ChangeFilter(project, from, to, parseStage(stage), parseKind(kind), page, effectivePageSize));
    }

    private static @Nullable LiveStage parseStage(@Nullable String value) {
        return value == null || value.isBlank() ? null : LiveStage.valueOf(value.trim().toUpperCase(Locale.ROOT));
    }

    private static @Nullable ChangeKind parseKind(@Nullable String value) {
        return value == null || value.isBlank() ? null : ChangeKind.valueOf(value.trim().toUpperCase(Locale.ROOT));
    }
}
