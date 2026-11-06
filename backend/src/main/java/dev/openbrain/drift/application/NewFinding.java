package dev.openbrain.drift.application;

import dev.openbrain.catalog.SourceId;
import dev.openbrain.drift.domain.Evidence;
import dev.openbrain.drift.domain.FindingOrigin;
import dev.openbrain.drift.domain.FindingType;
import dev.openbrain.drift.domain.Fingerprint;
import java.util.List;
import java.util.Set;
import org.jspecify.annotations.Nullable;

public record NewFinding(
        FindingType type,
        Set<SourceId> sources,
        Fingerprint fingerprint,
        FindingOrigin origin,
        String title,
        String text,
        List<Evidence> evidence,
        @Nullable Long changeId) {
    public NewFinding {
        sources = Set.copyOf(sources);
        evidence = List.copyOf(evidence);
        if (sources.isEmpty()) throw new IllegalArgumentException("A finding must reference at least one source");
        for (Evidence item : evidence) {
            SourceId evidenceSource = item instanceof dev.openbrain.drift.domain.Quote quote
                    ? quote.source()
                    : ((dev.openbrain.drift.domain.SearchedArea) item).source();
            if (!sources.contains(evidenceSource)) {
                throw new IllegalArgumentException("Evidence source must be included in finding sources");
            }
        }
    }
}
