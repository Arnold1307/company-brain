package dev.openbrain.drift.application;

import dev.openbrain.catalog.SourceId;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Vault candidates for one change. {@code searchedSource} and {@code searchedPaths} describe the area that was
 * really searched; a gap finding may claim nothing beyond it. {@code searchedSource} is null when nothing was searched.
 */
public record CandidateSet(boolean mapped, @Nullable SourceId searchedSource, List<String> searchedPaths,
        List<Candidate> candidates) {
    public CandidateSet {
        searchedPaths = List.copyOf(searchedPaths);
        candidates = List.copyOf(candidates);
    }

    public static CandidateSet nothingSearched() { return new CandidateSet(false, null, List.of(), List.of()); }
}
