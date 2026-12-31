package dev.openbrain.review.domain;

import java.util.List;

/**
 * Gate result for one merge-request diff. {@code ok} is true only when retrieved notes were checked and none of
 * them is contradicted by a verified quote.
 */
public record ReviewResult(boolean ok, List<ReviewReason> reasons, List<String> checkedSpecs) {

    public ReviewResult {
        reasons = List.copyOf(reasons);
        checkedSpecs = List.copyOf(checkedSpecs);
    }

    public static ReviewResult rejected(String code, String summary) {
        return new ReviewResult(false, List.of(new ReviewReason(code, summary, "", "")), List.of());
    }
}
