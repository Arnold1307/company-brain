package dev.openbrain.drift.domain;

import java.util.List;
import org.jspecify.annotations.Nullable;

/** Structured model output. A verdict without a finding has no type and is never persisted. */
public record DriftVerdict(boolean finding, @Nullable FindingType type, String title, String text,
        List<Quote> quotes, List<SearchedArea> searchedAreas) {
    public DriftVerdict {
        title = title == null ? "" : title;
        text = text == null ? "" : text;
        quotes = List.copyOf(quotes);
        searchedAreas = List.copyOf(searchedAreas);
        if (finding && type == null) throw new IllegalArgumentException("finding type is required");
    }
}
