package dev.openbrain.wiki.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class WikiRefRulesTest {
    @Test void parsesFullRefWithProjectPageAnchorAndSha() {
        WikiRefRules.ParsedRef parsed = WikiRefRules.parse(
                "platform/core/openwiki/architecture/jobs.md#retry-control@a1b2c3d");
        assertThat(parsed.projectPath()).isEqualTo("platform/core");
        assertThat(parsed.page()).isEqualTo("openwiki/architecture/jobs.md");
        assertThat(parsed.anchor()).isEqualTo("retry-control");
        assertThat(parsed.sha()).isEqualTo("a1b2c3d");
    }

    @Test void parsesRefWithNestedGroupsAndMissingPrefix() {
        WikiRefRules.ParsedRef nested = WikiRefRules.parse(
                "org/subgroup/app/openwiki/quickstart.md#setup@sha-456");
        assertThat(nested.projectPath()).isEqualTo("org/subgroup/app");
        assertThat(nested.page()).isEqualTo("openwiki/quickstart.md");
        assertThat(nested.anchor()).isEqualTo("setup");
        assertThat(nested.sha()).isEqualTo("sha-456");

        WikiRefRules.ParsedRef normalized = WikiRefRules.parse("architecture/overview");
        assertThat(normalized.projectPath()).isNull();
        assertThat(normalized.page()).isEqualTo("openwiki/architecture/overview.md");
    }

    @Test void rejectsInvalidRefsAndUnsafePaths() {
        for (String invalid : new String[] {
            "",
            "openwiki/quickstart.md@",
            "openwiki/quickstart.md@invalid!sha",
            "openwiki/quickstart.md#",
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
        assertThat(WikiRefRules.normalizePagePath("openwiki/passwd-reset.md")).isEqualTo("passwd-reset.md");
    }

    @Test void rendersPageWithSpecRef() {
        String md = WikiRefRules.renderPageWithSpecRef(
                "Passwort zurücksetzen",
                "# Ziel\n\nReset per E-Mail.",
                new WikiRefRules.SpecRef("SPEC-GP-PASSWD", "1", "sha256:51a3"));
        assertThat(md).contains("spec_ref:", "ref: SPEC-GP-PASSWD", "checksum: sha256:51a3");
    }
}
