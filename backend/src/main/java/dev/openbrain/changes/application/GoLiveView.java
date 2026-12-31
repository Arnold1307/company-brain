package dev.openbrain.changes.application;

import dev.openbrain.catalog.SourceId;
import dev.openbrain.drift.application.FindingView;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

public record GoLiveView(
        SourceId source,
        String name,
        List<ChangeView> notLive,
        Map<String, Long> findingCounts,
        List<String> findingOwners,
        boolean liveMergeRequestOpen,
        @Nullable Integer readmeFreshness) {
    public GoLiveView {
        notLive = List.copyOf(notLive);
        findingCounts = Map.copyOf(findingCounts);
        findingOwners = List.copyOf(findingOwners);
    }
}
