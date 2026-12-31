package dev.openbrain.proposals;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;

class ProposalPathRulesTest {

    @ParameterizedTest
    @ValueSource(strings = {
        "../x.md", ".obsidian/app.json", ".git/config", ".gitlab-ci.yml", "/etc/x.md",
        "a/../../x.md", "x.exe", "C:\\etc\\x.md", "notes\\..\\x.md", ".env"
    })
    void forbiddenPaths(String path) {
        assertThat(ProposalPathRules.check(path).allowed()).isFalse();
    }

    @Test
    void allowsUnicodeMarkdownNote() {
        assertThat(ProposalPathRules.check("inbox/Rückgabe Prozess.md").allowed()).isTrue();
    }

    @Test
    void allowsNestedVaultMarkdown() {
        assertThat(ProposalPathRules.check("fachlich/Retouren.md").allowed()).isTrue();
    }

    @Test
    void rejectsBlankAndNonMarkdown() {
        assertThat(ProposalPathRules.check(" ").allowed()).isFalse();
        assertThat(ProposalPathRules.check("notes/readme.txt").allowed()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "inbox/Rückgabe Prozess.md", "fachlich/Größe und Maß (neu).md", "inbox/Café Öl.md", "Übersicht.md"
    })
    void allowsUmlautNotesAtAnyDepth(String path) {
        assertThat(ProposalPathRules.check(path).allowed()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"inbox/a*b.md", "inbox/a?.md", "inbox/a:b.md", "inbox/a\nb.md", "inbox/a\tb.md", "inbox/a%20b.md"})
    void rejectsGlobPathspecAndControlCharacters(String path) {
        assertThat(ProposalPathRules.check(path).allowed()).isFalse();
    }

    @Test
    void rejectsPathsLongerThanTheLimit() {
        assertThat(ProposalPathRules.check("a".repeat(237) + ".md").allowed()).isTrue();
        assertThat(ProposalPathRules.check("a".repeat(238) + ".md").allowed()).isFalse();
    }
}
