package dev.openbrain.proposals.domain;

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
}
