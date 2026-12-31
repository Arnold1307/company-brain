package dev.openbrain.drift.domain;

import static dev.openbrain.drift.domain.FindingType.*;
import static org.assertj.core.api.Assertions.assertThat;

import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import java.util.List;
import org.junit.jupiter.api.Test;

class EvidenceValidatorTest {
    private static final String COMMIT = "0123456789abcdef0123456789abcdef01234567";
    private final EvidenceValidator validator = new EvidenceValidator();
    private final SourceId project = new SourceId(1);
    private final SourceId vault = new SourceId(2);
    private final SourceRefKey changeKey = new SourceRefKey(project, "CHANGELOG.md", RefKind.DEVELOP);

    @Test void contradictionNeedsBothQuotes() {
        var verdict = contradiction(q(project, "14 Tage"));
        var result = validator.validate(verdict, sources("14 Tage", "30 days"));
        assertThat(result.ok()).isFalse();
        assertThat(result.reason()).isEqualTo("contradiction requires exactly two quotes");
    }

    @Test void contradictionWithTwoQuotesFromSameNoteIsRejected() {
        var verdict = contradiction(q(vault, "14 Tage"), q(vault, "30 days"));
        var result = validator.validate(verdict, sources("14 Tage", "14 Tage und 30 days"));
        assertThat(result.ok()).isFalse();
        assertThat(result.reason()).isEqualTo("contradiction requires one quote from the change and one from a note");
    }

    @Test void contradictionWithRepeatedQuoteIsRejected() {
        assertThat(validator.validate(contradiction(q(vault, "30 days"), q(vault, "30 days")), sources("14 Tage", "30 days")).ok()).isFalse();
        assertThat(validator.validate(contradiction(q(project, "14 Tage"), q(project, "14 Tage")), sources("14 Tage", "30 days")).ok()).isFalse();
    }

    @Test void contradictionWithMoreThanTwoQuotesIsRejected() {
        var verdict = contradiction(q(project, "14 Tage"), q(vault, "30 days"), q(vault, "30"));
        assertThat(validator.validate(verdict, sources("14 Tage", "30 days")).ok()).isFalse();
    }

    @Test void paraphrasedQuoteIsRejected() {
        var verdict = contradiction(q(project, "vierzehn Tage"), q(vault, "30 days"));
        assertThat(validator.validate(verdict, sources("14 Tage", "30 days")).ok()).isFalse();
    }

    @Test void quoteMatchIgnoresWhitespaceOnly() {
        var verdict = contradiction(q(project, "14\n Tagen"), q(vault, "30 days"));
        assertThat(validator.validate(verdict, sources("14   Tagen", "30 days")).ok()).isTrue();
    }

    @Test void quoteMayComeFromAnySectionOfANote() {
        var sources = sources("14 Tage", "30 days").add(noteKey(), COMMIT, "Expressretoure ist ausgeschlossen");
        assertThat(validator.validate(contradiction(q(project, "14 Tage"), q(vault, "30 days")), sources).ok()).isTrue();
        assertThat(validator.validate(contradiction(q(project, "14 Tage"), q(vault, "Expressretoure")), sources).ok()).isTrue();
    }

    @Test void quoteCommitMustMatchSnapshot() {
        var verdict = contradiction(q(project, "14 Tage"), new Quote(vault, "note.md", RefKind.MAIN, "1111111111111111111111111111111111111111", "30 days"));
        assertThat(validator.validate(verdict, sources("14 Tage", "30 days")).ok()).isFalse();
    }

    @Test void gapNeedsExistingQuoteAndSearchedArea() {
        var valid = gap(new SearchedArea(vault, List.of("fachlich/**"), List.of("candidate")));
        var invalid = new DriftVerdict(true, FACHLICH_FEHLT, "a", "gap", List.of(q(vault, "30 days")), List.of());
        assertThat(validator.validate(valid, sources("14 Tage", "30 days")).ok()).isTrue();
        assertThat(validator.validate(invalid, sources("14 Tage", "30 days")).ok()).isFalse();
    }

    @Test void gapMustNotClaimUnsearchedAreas() {
        var otherPath = gap(new SearchedArea(vault, List.of("technik/**"), List.of()));
        var partlyOther = gap(new SearchedArea(vault, List.of("fachlich/**", "**"), List.of()));
        var otherSource = gap(new SearchedArea(project, List.of("fachlich/**"), List.of()));
        var noPaths = gap(new SearchedArea(vault, List.of(), List.of()));
        for (var verdict : List.of(otherPath, partlyOther, otherSource, noPaths)) {
            assertThat(validator.validate(verdict, sources("14 Tage", "30 days")).ok()).as(verdict.toString()).isFalse();
        }
    }

    @SuppressWarnings("NullAway")
    @Test void incompleteQuoteIsRejectedWithoutException() {
        var verdict = contradiction(q(project, "14 Tage"), new Quote(vault, "note.md", RefKind.MAIN, COMMIT, null));
        assertThat(validator.validate(verdict, sources("14 Tage", "30 days")).ok()).isFalse();
    }

    @SuppressWarnings("NullAway")
    @Test void missingVerdictIsRejected() {
        assertThat(validator.validate(null, sources("14 Tage", "30 days")).ok()).isFalse();
    }

    @Test void verdictWithoutFindingNeedsNoEvidence() {
        var verdict = new DriftVerdict(false, null, "", "", List.of(), List.of());
        assertThat(validator.validate(verdict, sources("14 Tage", "30 days")).ok()).isTrue();
    }

    @Test void gapWithoutQuoteIsRejected() {
        var area = new SearchedArea(vault, List.of("fachlich/**"), List.of());
        var verdict = new DriftVerdict(true, FACHLICH_FEHLT, "a", "gap", List.of(), List.of(area));
        assertThat(validator.validate(verdict, sources("14 Tage", "30 days")).reason()).isEqualTo("gap requires a verified quote");
    }

    @Test void modelMustNotReportDocumentationGaps() {
        var verdict = new DriftVerdict(true, DOKU_NICHT_GEPFLEGT, "a", "gap", List.of(), List.of());
        assertThat(validator.validate(verdict, sources("14 Tage", "30 days")).ok()).isFalse();
    }

    private DriftVerdict contradiction(Quote... quotes) {
        return new DriftVerdict(true, WIDERSPRUCH, "a", "contradiction", List.of(quotes), List.of());
    }

    private DriftVerdict gap(SearchedArea area) {
        return new DriftVerdict(true, FACHLICH_FEHLT, "a", "gap", List.of(q(vault, "30 days")), List.of(area));
    }

    private Quote q(SourceId source, String text) {
        return source.equals(project)
                ? new Quote(project, changeKey.path(), changeKey.ref(), COMMIT, text)
                : new Quote(vault, "note.md", RefKind.MAIN, COMMIT, text);
    }

    private SourceRefKey noteKey() { return new SourceRefKey(vault, "note.md", RefKind.MAIN); }

    private EvidenceSources sources(String changeText, String noteText) {
        return new EvidenceSources(changeKey, COMMIT, changeText, vault, List.of("fachlich/**"))
                .add(noteKey(), COMMIT, noteText);
    }
}
