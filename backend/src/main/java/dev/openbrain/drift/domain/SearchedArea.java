package dev.openbrain.drift.domain;

import dev.openbrain.catalog.SourceId;
import java.util.List;

public record SearchedArea(SourceId source, List<String> paths, List<String> rejectedCandidates) implements Evidence {
    public SearchedArea {
        paths = List.copyOf(paths);
        rejectedCandidates = List.copyOf(rejectedCandidates);
    }
}
