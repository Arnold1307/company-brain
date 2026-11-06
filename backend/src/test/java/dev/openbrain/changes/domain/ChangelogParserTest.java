package dev.openbrain.changes.domain;

import static dev.openbrain.changes.domain.ChangelogEntry.Category.CHANGED;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class ChangelogParserTest {

    private static ChangelogParseResult parse(String content) {
        return ChangelogParser.parse(content);
    }

    private static List<ChangelogEntry> entries(String content) {
        return ((Structured) parse(content)).entries();
    }

    private static String key(String content) {
        return entries(content).get(0).normalizedKey();
    }

    @Test
    void parsesKeepAChangelog() {
        var e = entries("## [2.14.0] - 2026-11-03\n### Changed\n- Default return window set to 30 days");
        assertThat(e.get(0).version()).contains("2.14.0");
        assertThat(e.get(0).category()).isEqualTo(CHANGED);
    }

    @Test
    void unreleasedHasNoVersion() {
        assertThat(entries("## [Unreleased]\n### Added\n- Express").get(0).version()).isEmpty();
    }

    @Test
    void versionMoveKeepsKey() {
        assertThat(key("## [Unreleased]\n### Added\n- Express"))
                .isEqualTo(key("## [2.14.0]\n### Added\n- Express"));
    }

    @Test
    void whitespaceAndCaseDoNotChangeKey() {
        assertThat(key("- Express  Versand")).isEqualTo(key("- express versand"));
    }

    @Test
    void freeTextIsUnrecognized() {
        assertThat(parse("Wir haben viel gemacht.")).isInstanceOf(Unrecognized.class);
    }

    @Test
    void emptyFileHasNoEntries() {
        assertThat(parse("")).isInstanceOf(Unrecognized.class);
    }

    @Test
    void multilineBulletIsOneEntry() {
        assertThat(entries("### Added\n- A\n  weiter\n- B")).hasSize(2);
    }
}
