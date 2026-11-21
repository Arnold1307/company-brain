package dev.openbrain.wiki.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class WikiRefRulesTest {
    @Test void parsesFullRefWithProjectPageAnchorAndSha() {
        WikiRefRules.ParsedRef parsed = WikiRefRules.parse(
                "platform/core/wiki/architecture/jobs.md#retry-control@a1b2c3d");
        assertThat(parsed.projectPath()).isEqualTo("platform/core");
        assertThat(parsed.page()).isEqualTo("wiki/architecture/jobs.md");
        assertThat(parsed.anchor()).isEqualTo("retry-control");
        assertThat(parsed.sha()).isEqualTo("a1b2c3d");
    }

    @Test void parsesRefWithNestedGroupsAndMissingPrefix() {
        WikiRefRules.ParsedRef nested = WikiRefRules.parse(
                "org/subgroup/app/wiki/quickstart.md#setup@sha-456");
        assertThat(nested.projectPath()).isEqualTo("org/subgroup/app");
        assertThat(nested.page()).isEqualTo("wiki/quickstart.md");
        assertThat(nested.anchor()).isEqualTo("setup");
        assertThat(nested.sha()).isEqualTo("sha-456");

        WikiRefRules.ParsedRef normalized = WikiRefRules.parse("architecture/overview");
        assertThat(normalized.projectPath()).isNull();
        assertThat(normalized.page()).isEqualTo("wiki/architecture/overview.md");
    }

    @Test void matchesWikiDirectoryOnlyAsWholePathSegment() {
        WikiRefRules.ParsedRef parsed = WikiRefRules.parse("team/mywiki/app/wiki/setup.md");
        assertThat(parsed.projectPath()).isEqualTo("team/mywiki/app");
        assertThat(parsed.page()).isEqualTo("wiki/setup.md");

        WikiRefRules.ParsedRef noDir = WikiRefRules.parse("mywiki/setup.md");
        assertThat(noDir.projectPath()).isNull();
        assertThat(noDir.page()).isEqualTo("wiki/mywiki/setup.md");
    }

    @Test void rejectsInvalidRefsAndUnsafePaths() {
        for (String invalid : new String[] {
            "",
            "wiki/quickstart.md@",
            "wiki/quickstart.md@invalid!sha",
            "wiki/quickstart.md#",
            "../secret.txt@sha-v1"
        }) {
            assertThatThrownBy(() -> WikiRefRules.parse(invalid))
                    .as(invalid)
                    .isInstanceOf(WikiRefRules.InvalidWikiRef.class);
        }

        assertThatThrownBy(() -> WikiRefRules.normalizePagePath("../secret.md"))
                .isInstanceOf(WikiRefRules.InvalidWikiRef.class);
        assertThatThrownBy(() -> WikiRefRules.normalizePagePath("readme.txt"))
                .isInstanceOf(WikiRefRules.InvalidWikiRef.class);
        assertThat(WikiRefRules.normalizePagePath("wiki/passwd-reset.md")).isEqualTo("passwd-reset.md");
    }

    @Test void rendersPageWithSpecRef() {
        String md = WikiRefRules.renderPageWithSpecRef(
                "Passwort zurücksetzen",
                "# Ziel\n\nReset per E-Mail.",
                new WikiRefRules.SpecRef("SPEC-GP-PASSWD", "1", "sha256:51a3"));
        assertThat(md).contains("spec_ref:", "ref: SPEC-GP-PASSWD", "checksum: sha256:51a3");
    }
}
