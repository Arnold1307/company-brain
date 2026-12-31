package dev.openbrain.drift.domain;

import java.util.List;
import org.jspecify.annotations.Nullable;

/** Structured model output. A verdict without a finding has no type and is never persisted. */
public record DriftVerdict(boolean finding, @Nullable FindingType type, String title, String text,
        List<Quote> quotes, List<SearchedArea> searchedAreas) {
    private static final DriftVerdict REJECTED = new DriftVerdict(false, null, "", "", List.of(), List.of());
    public DriftVerdict {
        title = title == null ? "" : title;
        text = text == null ? "" : text;
        quotes = List.copyOf(quotes);
        searchedAreas = List.copyOf(searchedAreas);
        if (finding && type == null) throw new IllegalArgumentException("finding type is required");
    }

    /** Safe no-finding sentinel used only when deterministic evidence validation rejects model output. */
    public static DriftVerdict rejected() { return REJECTED; }

    /** True only for the sentinel returned after evidence validation fails. */
    public boolean evidenceRejected() { return this == REJECTED; }
}
