package dev.openbrain.drift.application;

import dev.openbrain.catalog.SourceId;
import dev.openbrain.drift.domain.Evidence;
import dev.openbrain.drift.domain.FindingCheckState;
import dev.openbrain.drift.domain.FindingId;
import dev.openbrain.drift.domain.FindingOrigin;
import dev.openbrain.drift.domain.FindingStatus;
import dev.openbrain.drift.domain.FindingStatusChange;
import dev.openbrain.drift.domain.FindingType;
import java.time.Instant;
import java.util.List;
import java.util.Set;

public record FindingView(
        FindingId id,
        FindingType type,
        Set<SourceId> sources,
        FindingOrigin origin,
        FindingStatus status,
        String stage,
        String title,
        String text,
        List<Evidence> evidence,
        List<FindingStatusChange> history,
        Instant createdAt,
        List<String> owners,
        FindingCheckState checkState) {
    public FindingView {
        sources = Set.copyOf(sources);
        evidence = List.copyOf(evidence);
        history = List.copyOf(history);
        owners = List.copyOf(owners);
    }
}
