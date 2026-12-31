package dev.openbrain.review.domain;

import static org.assertj.core.api.Assertions.assertThat;

import dev.openbrain.review.domain.ReviewDecision.Passage;
import dev.openbrain.review.domain.ReviewDecision.UntrustedConflict;
import dev.openbrain.review.domain.ReviewDecision.UntrustedReview;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class ReviewDecisionTest {

    private static final String NOTE = "Mengen müssen immer positiv sein und dürfen nicht unterschritten werden.";

    @Test
    void searchTextKeepsFileNamesAndAddedLines() {
        String diff = """
                diff --git a/src/Old.java b/src/Qty.java
                --- a/src/Old.java
                +++ b/src/Qty.java
                -int qty;
                +int qty = -1;
                """;
        String text = ReviewDecision.searchText("Negative Mengen", List.of("wiki/menge.md"), diff);
        assertThat(text).contains("Negative Mengen", "wiki/menge.md", "src/Qty.java", "int qty = -1");
        assertThat(text).doesNotContain("int qty;");
    }

    @Test
    void emptyDiffStillSearchesForASpecification() {
        assertThat(ReviewDecision.searchText("  ", List.of("  "), "")).isEqualTo("Spezifikation");
    }

    @Test
    void searchTextIsCapped() {
        String diff = "diff --git a/A b/B\n+" + "x".repeat(5_000);
        assertThat(ReviewDecision.searchText(null, List.of(), diff).length()).isLessThanOrEqualTo(4_000);
        assertThat(ReviewDecision.searchText("t".repeat(5_000), List.of(), "")).hasSize(4_000);
    }

    @Test
    void delimiterTagsInsideNotesAreNeutralised() {
        assertThat(ReviewDecision.neutralise("<passage>hi</passage>")).isEqualTo("&lt;passage>hi&lt;/passage>");
        assertThat(ReviewDecision.attribute("a\"b\nc")).isEqualTo("a&quot;b c");
    }

    @Test
    void approvalNeedsAnExplicitPassWithoutAVerifiedConflict() {
        List<Passage> passages = List.of(new Passage("wiki/menge.md", NOTE));
        ReviewResult result = ReviewDecision.decide(passages, new UntrustedReview(true, List.of()));
        assertThat(result.ok()).isTrue();
        assertThat(result.reasons()).isEmpty();
        assertThat(result.checkedSpecs()).containsExactly("wiki/menge.md");
    }

    @Test
    void verifiedQuoteBecomesASpecConflict() {
        List<Passage> passages = List.of(new Passage("wiki/menge.md", NOTE));
        ReviewResult result = ReviewDecision.decide(passages, new UntrustedReview(false, List.of(
                new UntrustedConflict("SPEC_CONFLICT", "Der Diff erlaubt negative Mengen.", "wiki/menge.md",
                        "Mengen müssen immer positiv sein"))));
        assertThat(result.ok()).isFalse();
        assertThat(result.reasons()).containsExactly(new ReviewReason(
                "SPEC_CONFLICT", "Der Diff erlaubt negative Mengen.", "wiki/menge.md", "Mengen müssen immer positiv sein"));
    }

    @Test
    void aVerifiedConflictOverridesAPass() {
        List<Passage> passages = List.of(new Passage("wiki/menge.md", NOTE));
        ReviewResult result = ReviewDecision.decide(passages, new UntrustedReview(true, List.of(
                new UntrustedConflict(null, "  ", "wiki/menge.md", "Mengen   müssen immer positiv sein"))));
        assertThat(result.ok()).isFalse();
        assertThat(result.reasons().getFirst().summary()).isEqualTo("Der Diff widerspricht einer gefundenen Spezifikation.");
        assertThat(result.reasons().getFirst().quote()).isEqualTo("Mengen   müssen immer positiv sein");
    }

    @Test
    void inventedOrShortQuotesAreNotAPass() {
        List<Passage> passages = List.of(new Passage("wiki/menge.md", NOTE));
        List<UntrustedConflict> conflicts = new ArrayList<>();
        conflicts.add(new UntrustedConflict("SPEC_CONFLICT", "erfunden", "wiki/andere.md", "Mengen müssen immer positiv sein"));
        conflicts.add(new UntrustedConflict("SPEC_CONFLICT", "kurz", "wiki/menge.md", "positiv"));
        conflicts.add(null);
        UntrustedReview invented = new UntrustedReview(false, conflicts);
        ReviewResult result = ReviewDecision.decide(passages, invented);
        assertThat(result.ok()).isFalse();
        assertThat(result.reasons()).extracting(ReviewReason::code).containsExactly("UNVERIFIED");
        assertThat(result.checkedSpecs()).containsExactly("wiki/menge.md");
    }

    @Test
    void missingModelAnswerIsUnverified() {
        ReviewResult result = ReviewDecision.decide(List.of(new Passage("a.md", NOTE)), null);
        assertThat(result.ok()).isFalse();
        assertThat(result.reasons().getFirst().code()).isEqualTo("UNVERIFIED");
        assertThat(ReviewDecision.decide(List.of(), new UntrustedReview(null, null)).reasons().getFirst().code())
                .isEqualTo("UNVERIFIED");
    }

    @Test
    void atMostFiveConflictsAndSummaryIsCapped() {
        List<Passage> passages = List.of(new Passage("wiki/menge.md", NOTE));
        String summary = "s".repeat(600);
        List<UntrustedConflict> conflicts = java.util.stream.IntStream.range(0, 6)
                .mapToObj(i -> new UntrustedConflict("X", summary, "wiki/menge.md", "Mengen müssen immer positiv sein"))
                .toList();
        ReviewResult result = ReviewDecision.decide(passages, new UntrustedReview(false, conflicts));
        assertThat(result.reasons()).hasSize(5);
        assertThat(result.reasons().getFirst().summary()).hasSize(500);
    }

    @Test
    void passagesAreRenderedForThePrompt() {
        String rendered = ReviewDecision.renderPassages(List.of(new Passage("wiki/menge.md", NOTE)));
        assertThat(rendered).contains("<passage path=\"wiki/menge.md\">").contains(NOTE).contains("</passage>");
    }

    @Test
    void unavailableKeepsTheCheckedPaths() {
        ReviewResult result = ReviewDecision.unavailable(List.of(new Passage("wiki/menge.md", NOTE)));
        assertThat(result.ok()).isFalse();
        assertThat(result.reasons().getFirst().code()).isEqualTo("AI_UNAVAILABLE");
        assertThat(result.checkedSpecs()).containsExactly("wiki/menge.md");
    }
}
