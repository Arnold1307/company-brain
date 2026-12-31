package dev.openbrain.review.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import dev.openbrain.catalog.AiSettings;
import dev.openbrain.catalog.AuthSettings;
import dev.openbrain.catalog.Catalog;
import dev.openbrain.catalog.CatalogHolder;
import dev.openbrain.catalog.CommitSha;
import dev.openbrain.catalog.GitLabSettings;
import dev.openbrain.catalog.ProjectSource;
import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.catalog.SourceKind;
import dev.openbrain.catalog.SourceRef;
import dev.openbrain.catalog.VaultSettings;
import dev.openbrain.knowledge.application.Freshness;
import dev.openbrain.knowledge.application.SearchHit;
import dev.openbrain.knowledge.application.SearchKnowledge;
import dev.openbrain.platform.ai.AiInvalidOutputException;
import dev.openbrain.platform.ai.AiUnavailableException;
import dev.openbrain.platform.ai.ChatModelGateway;
import dev.openbrain.platform.ai.PromptLibrary;
import dev.openbrain.platform.ai.PromptRef;
import dev.openbrain.review.domain.ReviewDecision.UntrustedConflict;
import dev.openbrain.review.domain.ReviewDecision.UntrustedReview;
import dev.openbrain.review.domain.ReviewResult;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ReviewMergeRequestTest {

    private static final String TOKEN = "test-brain-service-token";
    private static final String NOTE = "Mengen müssen immer positiv sein und dürfen nicht unterschritten werden.";
    private static final String DIFF = """
            diff --git a/src/Qty.java b/src/Qty.java
            +++ b/src/Qty.java
            +int qty = -1;
            """;

    @Mock
    private SearchKnowledge search;

    @Mock
    private ChatModelGateway chat;

    private CatalogHolder catalog;
    private ReviewMergeRequest review;

    @BeforeEach
    void setUp() {
        catalog = holder(sampleCatalog(new SourceId(1), new SourceId(2)));
        review = new ReviewMergeRequest(TOKEN, catalog, search, chat, new PromptLibrary());
    }

    @Test
    void missingOrWrongTokenIsRejectedBeforeAnyLookup() {
        assertThatThrownBy(() -> review.review(null, input(DIFF)))
                .isInstanceOf(ReviewRequestException.class)
                .extracting(ex -> ((ReviewRequestException) ex).status())
                .isEqualTo(401);
        assertThatThrownBy(() -> review.review("other", input(DIFF)))
                .isInstanceOf(ReviewRequestException.class);
        ReviewMergeRequest closed = new ReviewMergeRequest("  ", catalog, search, chat, new PromptLibrary());
        assertThatThrownBy(() -> closed.review(TOKEN, input(DIFF)))
                .isInstanceOf(ReviewRequestException.class);
        verify(search, never()).search(any(), any());
    }

    @Test
    void missingOrHugeDiffIsRejected() {
        assertThatThrownBy(() -> review.review(TOKEN, null))
                .extracting(ex -> ((ReviewRequestException) ex).code())
                .isEqualTo("DIFF_REQUIRED");
        assertThatThrownBy(() -> review.review(TOKEN, input("  ")))
                .extracting(ex -> ((ReviewRequestException) ex).code())
                .isEqualTo("DIFF_REQUIRED");
        assertThatThrownBy(() -> review.review(TOKEN, input("x".repeat(200_001))))
                .extracting(ex -> ((ReviewRequestException) ex).code())
                .isEqualTo("DIFF_TOO_LARGE");
    }

    @Test
    void aSecretStopsTheReviewBeforeTheModel() {
        ReviewResult result = review.review(TOKEN, input(DIFF + "\nglpat-abcdefghijklmnopqrst\n"));
        assertThat(result.ok()).isFalse();
        assertThat(result.reasons().getFirst().code()).isEqualTo("SECRET");
        assertThat(result.reasons().getFirst().summary()).contains("gitlab-pat").doesNotContain("glpat-");
        verify(chat, never()).structured(any(PromptRef.class), anyMap(), any());
    }

    @Test
    void setupAndEmptyKnowledgeFailClosed() {
        ReviewMergeRequest unconfigured = new ReviewMergeRequest(
                TOKEN, emptyHolder(), search, chat, new PromptLibrary());
        assertThat(unconfigured.review(TOKEN, input(DIFF)).reasons().getFirst().code()).isEqualTo("SETUP_REQUIRED");

        ReviewMergeRequest noSources = new ReviewMergeRequest(
                TOKEN, holder(sampleCatalog(SourceId.UNASSIGNED, SourceId.UNASSIGNED)), search, chat, new PromptLibrary());
        assertThat(noSources.review(TOKEN, input(DIFF)).reasons().getFirst().code()).isEqualTo("NO_MATCHING_KNOWLEDGE");
        verify(chat, never()).structured(any(PromptRef.class), anyMap(), any());
    }

    @Test
    void noMatchingNoteDoesNotCallTheModel() {
        when(search.search(any(), any())).thenReturn(List.of());
        ReviewResult result = review.review(TOKEN, input(DIFF));
        assertThat(result.ok()).isFalse();
        assertThat(result.reasons().getFirst().code()).isEqualTo("NO_MATCHING_KNOWLEDGE");
        verify(chat, never()).structured(any(PromptRef.class), anyMap(), any());
    }

    @Test
    void aCleanModelPassIsApproved() {
        when(search.search(any(), any())).thenReturn(List.of(hit()));
        when(chat.structured(any(PromptRef.class), anyMap(), eq(UntrustedReview.class)))
                .thenReturn(new UntrustedReview(true, List.of()));
        ReviewResult result = review.review(TOKEN, request());
        assertThat(result.ok()).isTrue();
        assertThat(result.checkedSpecs()).containsExactly("wiki/menge.md");
    }

    @Test
    void aQuotedConflictIsReturned() {
        when(search.search(any(), any())).thenReturn(List.of(hit()));
        when(chat.structured(any(PromptRef.class), anyMap(), eq(UntrustedReview.class)))
                .thenReturn(new UntrustedReview(false, List.of(new UntrustedConflict(
                        "SPEC_CONFLICT", "Negative Mengen widersprechen der Spec.", "wiki/menge.md",
                        "Mengen müssen immer positiv sein"))));
        ReviewResult result = review.review(TOKEN, request());
        assertThat(result.ok()).isFalse();
        assertThat(result.reasons().getFirst().code()).isEqualTo("SPEC_CONFLICT");
        assertThat(result.reasons().getFirst().specPath()).isEqualTo("wiki/menge.md");
    }

    @Test
    void anInventedConflictDoesNotApprove() {
        when(search.search(any(), any())).thenReturn(List.of(hit()));
        when(chat.structured(any(PromptRef.class), anyMap(), eq(UntrustedReview.class)))
                .thenReturn(new UntrustedReview(false, List.of(new UntrustedConflict(
                        "SPEC_CONFLICT", "erfunden", "wiki/menge.md", "diese Regel steht nirgends"))));
        assertThat(review.review(TOKEN, request()).reasons().getFirst().code()).isEqualTo("UNVERIFIED");
    }

    @Test
    void modelFailuresFailClosedAndKeepTheCheckedNote() {
        when(search.search(any(), any())).thenReturn(List.of(hit()));
        when(chat.structured(any(PromptRef.class), anyMap(), eq(UntrustedReview.class)))
                .thenThrow(new AiUnavailableException());
        assertThat(review.review(TOKEN, request()).reasons().getFirst().code()).isEqualTo("AI_UNAVAILABLE");

        when(chat.structured(any(PromptRef.class), anyMap(), eq(UntrustedReview.class)))
                .thenThrow(new AiInvalidOutputException());
        assertThat(review.review(TOKEN, request()).reasons().getFirst().code()).isEqualTo("UNVERIFIED");

        when(chat.structured(any(PromptRef.class), anyMap(), eq(UntrustedReview.class)))
                .thenThrow(new IllegalStateException("boom"));
        ReviewResult down = review.review(TOKEN, request());
        assertThat(down.reasons().getFirst().code()).isEqualTo("AI_UNAVAILABLE");
        assertThat(down.checkedSpecs()).containsExactly("wiki/menge.md");
    }

    @Test
    void aNamedSpecRefIsSearchedAsWell() {
        when(search.search(any(), any())).thenReturn(List.of(), List.of(hit()));
        when(chat.structured(any(PromptRef.class), anyMap(), eq(UntrustedReview.class)))
                .thenReturn(new UntrustedReview(true, List.of()));
        MergeRequestReviewInput named = new MergeRequestReviewInput(
                "speclab", 42L, "Negative Mengen", "feat", "main", DIFF, List.of("wiki/menge.md", " "));
        ReviewResult result = review.review(TOKEN, named);
        assertThat(result.ok()).isTrue();
        verify(search, org.mockito.Mockito.times(2)).search(any(), any());
    }

    private static MergeRequestReviewInput request() {
        return input(DIFF);
    }

    private static MergeRequestReviewInput input(String diff) {
        return new MergeRequestReviewInput("speclab", 7L, "Titel", "feat", "main", diff, List.of());
    }

    private static SearchHit hit() {
        return new SearchHit(
                new SourceId(1),
                "wiki/menge.md",
                "regel",
                RefKind.MAIN,
                new CommitSha("a".repeat(40)),
                new Freshness(0, Instant.parse("2026-11-29T00:00:00Z")),
                NOTE,
                1,
                false);
    }

    private static CatalogHolder holder(Catalog value) {
        CatalogHolder holder = new CatalogHolder(() -> Optional.of(value), event -> {});
        holder.initSilently();
        return holder;
    }

    private static CatalogHolder emptyHolder() {
        CatalogHolder holder = new CatalogHolder(Optional::empty, event -> {});
        holder.initSilently();
        return holder;
    }

    private static Catalog sampleCatalog(SourceId vault, SourceId project) {
        return new Catalog(
                new SourceRef(vault, SourceKind.VAULT, "team/vault"),
                new VaultSettings("main", List.of(), List.of(), "inbox"),
                List.of(new ProjectSource(
                        new SourceRef(project, SourceKind.PROJECT, "team/app"),
                        "App",
                        "develop",
                        "main",
                        "CHANGELOG.md",
                        "README.md",
                        List.of(),
                        List.of(),
                        List.of())),
                new AiSettings("", "", "chat", "embed", 3, 1),
                new GitLabSettings("https://gitlab.example", "", ""),
                new AuthSettings(true));
    }
}
