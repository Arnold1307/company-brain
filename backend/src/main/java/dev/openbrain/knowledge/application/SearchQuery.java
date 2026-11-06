package dev.openbrain.knowledge.application;

import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import java.util.List;
import java.util.Set;

/** Validated filters for a scoped knowledge search. */
public record SearchQuery(String text, Set<SourceId> sources, List<String> pathGlobs, Set<RefKind> refs,
        int limit, double minScore) {
    public SearchQuery {
        text = text == null ? "" : text;
        sources = Set.copyOf(sources);
        pathGlobs = List.copyOf(pathGlobs);
        refs = Set.copyOf(refs);
        if (limit < 1 || limit > 100) throw new IllegalArgumentException("limit must be between 1 and 100");
        if (!Double.isFinite(minScore) || minScore < 0) throw new IllegalArgumentException("minScore must not be negative");
    }
}
