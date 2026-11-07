package dev.openbrain.assistant.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.openbrain.assistant.application.NoteSplicer.Edit;
import java.util.List;
import org.junit.jupiter.api.Test;

class NoteSplicerTest {
    private static final String NOTE = """
            ---
            title: "Retouren"
            tags: [shop]
            ---

            # Retouren

            Einleitung bleibt.
            Zweite Zeile.

            ## Frist

            Die Frist ist 14 Tage.

            Die Frist beginnt mit dem Erhalt der Ware.

            ## Ausnahmen

            ```text
            ## kein Abschnitt
            ```

            Keine Ausnahmen.
            """;

    @Test
    void replacesOnlyTheNamedSectionAndKeepsFrontmatterAndFencedCode() {
        String result = NoteSplicer.splice(NOTE, List.of(new Edit("Frist", "Die Frist beträgt 30 Tage.")));

        assertThat(result).isEqualTo(NOTE.replace(
                "Die Frist ist 14 Tage.\n\nDie Frist beginnt mit dem Erhalt der Ware.\n",
                "Die Frist beträgt 30 Tage.\n"));
    }

    @Test
    void unrelatedLinesStayByteForByteWhenAnotherSectionChanges() {
        String result = NoteSplicer.splice(NOTE, List.of(new Edit("Ausnahmen", "Keine Ausnahmen mehr.")));

        assertThat(result).contains("Die Frist beginnt mit dem Erhalt der Ware.");
        assertThat(result.substring(0, result.indexOf("## Ausnahmen")))
                .isEqualTo(NOTE.substring(0, NOTE.indexOf("## Ausnahmen")));
        assertThat(result).endsWith("## Ausnahmen\n\nKeine Ausnahmen mehr.\n");
    }

    @Test
    void headingsInsideFencedCodeAreNotSections() {
        assertThat(NoteSplicer.headingTitles(NOTE)).containsExactly("# Retouren", "## Frist", "## Ausnahmen");
    }

    @Test
    void keepsWindowsLineBreaks() {
        String crlf = NOTE.replace("\n", "\r\n");

        String result = NoteSplicer.splice(crlf, List.of(new Edit("Frist", "Neu.")));

        assertThat(result.replace("\r\n", "")).doesNotContain("\n");
        assertThat(result).contains("## Frist\r\n\r\nNeu.\r\n\r\n## Ausnahmen");
    }

    @Test
    void rejectsSectionThatDoesNotExistOrIsNamedTwice() {
        assertThatThrownBy(() -> NoteSplicer.splice(NOTE, List.of(new Edit("Gibt es nicht", "x"))))
                .isInstanceOf(NoteSplicer.Rejected.class);
        assertThatThrownBy(() -> NoteSplicer.splice(NOTE, List.of(new Edit("Frist", "x"), new Edit("## Frist", "y"))))
                .isInstanceOf(NoteSplicer.Rejected.class);
    }

    @Test
    void rejectsBodyThatStartsAHeading() {
        assertThatThrownBy(() -> NoteSplicer.splice(NOTE, List.of(new Edit("Frist", "## Neu\n\nText"))))
                .isInstanceOf(NoteSplicer.Rejected.class);
    }

    @Test
    void rejectsBodyThatSwallowsTheNextHeadingIntoACodeFence() {
        assertThatThrownBy(() -> NoteSplicer.splice(NOTE, List.of(new Edit("Frist", "```\nText ohne Ende"))))
                .isInstanceOf(NoteSplicer.Rejected.class);
    }

    @Test
    void rejectsEmptySectionBody() {
        assertThatThrownBy(() -> NoteSplicer.splice(NOTE, List.of(new Edit("Frist", "  \n "))))
                .isInstanceOf(NoteSplicer.Rejected.class);
    }
}
