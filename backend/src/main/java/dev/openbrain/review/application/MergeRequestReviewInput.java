package dev.openbrain.review.application;

import java.util.List;
import org.jspecify.annotations.Nullable;

/** What the pipeline sends for one merge request. Only {@code diff} is required. */
public record MergeRequestReviewInput(
        @Nullable String project,
        @Nullable Long mergeRequestIid,
        @Nullable String title,
        @Nullable String sourceBranch,
        @Nullable String targetBranch,
        @Nullable String diff,
        @Nullable List<String> specRefs) {

    public MergeRequestReviewInput {
        specRefs = specRefs == null ? List.of() : List.copyOf(specRefs);
    }
}
