package dev.openbrain.drift.application;

import java.util.List;

public record CandidateSet(boolean mapped, List<String> searchedPaths, List<Candidate> candidates) {
    public CandidateSet {
        searchedPaths = List.copyOf(searchedPaths);
        candidates = List.copyOf(candidates);
    }
}
