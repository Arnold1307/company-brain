package dev.openbrain.drift.domain;

import static dev.openbrain.drift.domain.FindingType.*;
import static org.assertj.core.api.Assertions.assertThat;

import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class EvidenceValidatorTest {
    private final EvidenceValidator validator = new EvidenceValidator();
    private final SourceId project = new SourceId(1);
    private final SourceId vault = new SourceId(2);

    @Test void contradictionNeedsBothQuotes() {
        var verdict = new DriftVerdict(true, WIDERSPRUCH, "a", "contradiction", List.of(new Quote(project, "CHANGELOG.md", RefKind.DEVELOP, "abc", "14 Tage")), List.of());
        assertThat(validator.validate(verdict, texts("14 Tage"))).matches(v -> !v.ok());
    }

    @Test void paraphrasedQuoteIsRejected() {
        var verdict = new DriftVerdict(true, WIDERSPRUCH, "a", "contradiction", List.of(q(project, "14 Tagen"), q(vault, "30 days")), List.of());
        assertThat(validator.validate(verdict, texts("14 Tage", "30 days"))).matches(v -> !v.ok());
    }

    @Test void quoteMatchIgnoresWhitespaceOnly() {
        var verdict = new DriftVerdict(true, WIDERSPRUCH, "a", "contradiction", List.of(q(project, "14\n Tagen"), q(vault, "30 days")), List.of());
        assertThat(validator.validate(verdict, texts("14   Tagen", "30 days")).ok()).isTrue();
    }

    @Test void gapNeedsExistingQuoteAndSearchedArea() {
        var valid = new DriftVerdict(true, FACHLICH_FEHLT, "a", "gap", List.of(q(vault, "30 days")), List.of(new SearchedArea(project, List.of("fachlich/**"), List.of("candidate"))));
        var invalid = new DriftVerdict(true, FACHLICH_FEHLT, "a", "gap", List.of(q(vault, "30 days")), List.of());
        var sourceTexts = Map.of(new SourceRefKey(vault, "note.md", RefKind.MAIN), "30 days");
        assertThat(validator.validate(valid, sourceTexts).ok()).isTrue();
        assertThat(validator.validate(invalid, sourceTexts).ok()).isFalse();
    }

    private Quote q(SourceId source, String text) { return new Quote(source, "note.md", source.equals(project) ? RefKind.DEVELOP : RefKind.MAIN, "abc", text); }
    private Map<SourceRefKey, String> texts(String projectText, String vaultText) {
        return Map.of(new SourceRefKey(project, "note.md", RefKind.DEVELOP), projectText, new SourceRefKey(vault, "note.md", RefKind.MAIN), vaultText);
    }
    private Map<SourceRefKey, String> texts(String text) { return Map.of(new SourceRefKey(project, "note.md", RefKind.DEVELOP), text); }
}
