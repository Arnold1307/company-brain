package dev.openbrain.drift.application;

import static org.assertj.core.api.Assertions.assertThat;

import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.drift.domain.Evidence;
import dev.openbrain.drift.domain.FindingCheckState;
import dev.openbrain.drift.domain.FindingId;
import dev.openbrain.drift.domain.FindingOrigin;
import dev.openbrain.drift.domain.FindingStatus;
import dev.openbrain.drift.domain.FindingType;
import dev.openbrain.drift.domain.Quote;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class FindingViewDifferenceTest {
    @Test
    void extractsOnlyTheDifferentLiteralPortions() {
        assertThat(FindingView.quoteDifference(quotes("Frist 14 Tage", "Frist 30 Tage")))
                .isEqualTo("\"14\" <> \"30\"");
        assertThat(FindingView.quoteDifference(quotes("abc", "abXc"))).isEqualTo("(leer) <> \"X\"");
        assertThat(FindingView.quoteDifference(quotes("A \uD83D\uDE00 Z", "A \uD83D\uDE01 Z")))
                .isEqualTo("\"\uD83D\uDE00\" <> \"\uD83D\uDE01\"");
    }

    @Test
    void omitsDifferencesWithoutTwoDistinctQuotes() {
        assertThat(FindingView.quoteDifference(List.of())).isNull();
        assertThat(FindingView.quoteDifference(quotes("identisch", "identisch"))).isNull();
    }

    @Test
    void serializesDifferenceAndQuoteCommitInTheApiShape() {
        var view = new FindingView(new FindingId(1), FindingType.WIDERSPRUCH, Set.of(new SourceId(1)),
                FindingOrigin.NEU, FindingStatus.OFFEN, "LIVE", "Titel", "Text", quotes("Frist 14", "Frist 30"),
                List.of(), Instant.EPOCH, List.of(), FindingCheckState.GEPRUEFT);
        var json = JsonMapper.builder().build().readTree(JsonMapper.builder().build().writeValueAsString(view));
        assertThat(json.path("difference").asString()).isEqualTo("\"14\" <> \"30\"");
        assertThat(json.path("evidence").get(0).path("commit").path("value").asString()).isEqualTo("a".repeat(40));
    }

    private static List<Evidence> quotes(String left, String right) {
        return List.of(
                new Quote(new SourceId(1), "one.md", RefKind.MAIN, "a".repeat(40), left),
                new Quote(new SourceId(2), "two.md", RefKind.MAIN, "b".repeat(40), right));
    }
}
