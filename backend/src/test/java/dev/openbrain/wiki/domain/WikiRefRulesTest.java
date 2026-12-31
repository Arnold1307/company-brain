package dev.openbrain.wiki.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import java.util.Map;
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
        assertThatThrownBy(() -> WikiRefRules.normalizePagePath(" "))
                .isInstanceOf(WikiRefRules.InvalidWikiRef.class);
        assertThat(WikiRefRules.normalizePagePath("wiki/passwd-reset.md")).isEqualTo("passwd-reset.md");

        assertThatThrownBy(() -> WikiRefRules.validateProjectPath(""))
                .isInstanceOf(WikiRefRules.InvalidWikiRef.class);
        assertThatThrownBy(() -> WikiRefRules.validateProjectPath("demo/../secret"))
                .isInstanceOf(WikiRefRules.InvalidWikiRef.class);
        assertThat(WikiRefRules.validateProjectPath("/demo/passwd/")).isEqualTo("demo/passwd");

        assertThatThrownBy(() -> WikiRefRules.validateSha(""))
                .isInstanceOf(WikiRefRules.InvalidWikiRef.class);
        assertThatThrownBy(() -> WikiRefRules.validateSha("bad!sha"))
                .isInstanceOf(WikiRefRules.InvalidWikiRef.class);
        assertThat(WikiRefRules.validateSha("9f2c4a1b")).isEqualTo("9f2c4a1b");
    }

    @Test void validatesAndExtractsSpecRef() {
        var spec = WikiRefRules.validateSpecRef("SPEC-GP-PASSWD", "1", "sha256:51a3");
        assertThat(spec.ref()).isEqualTo("SPEC-GP-PASSWD");
        assertThat(spec.version()).isEqualTo("1");
        assertThat(spec.checksum()).isEqualTo("sha256:51a3");

        assertThatThrownBy(() -> WikiRefRules.validateSpecRef("", "1", "sha256:51a3"))
                .isInstanceOf(WikiRefRules.InvalidWikiRef.class);
        assertThatThrownBy(() -> WikiRefRules.validateSpecRef("SPEC-1", "", "sha256:51a3"))
                .isInstanceOf(WikiRefRules.InvalidWikiRef.class);
        assertThatThrownBy(() -> WikiRefRules.validateSpecRef("SPEC-1", "0", "sha256:51a3"))
                .isInstanceOf(WikiRefRules.InvalidWikiRef.class);
        assertThatThrownBy(() -> WikiRefRules.validateSpecRef("SPEC-1", "abc", "sha256:51a3"))
                .isInstanceOf(WikiRefRules.InvalidWikiRef.class);
        assertThatThrownBy(() -> WikiRefRules.validateSpecRef("SPEC-1", "1", ""))
                .isInstanceOf(WikiRefRules.InvalidWikiRef.class);

        assertThat(WikiRefRules.extractSpecRef(null)).isNull();
        assertThat(WikiRefRules.extractSpecRef(Map.of())).isNull();
        assertThat(WikiRefRules.extractSpecRef(Map.of(
                "spec_ref", Map.of("ref", "SPEC-GP-PASSWD", "version", 2, "checksum", "sha256:abcd"))))
                .isEqualTo(new WikiRefRules.SpecRef("SPEC-GP-PASSWD", "2", "sha256:abcd"));
    }

    @Test void rendersPageWithSpecRefAndParsesSections() {
        String md = WikiRefRules.renderPageWithSpecRef(
                "Passwort zurücksetzen",
                "# Ziel\n\nReset per E-Mail.",
                new WikiRefRules.SpecRef("SPEC-GP-PASSWD", "1", "sha256:51a3"));
        assertThat(md).contains("spec_ref:", "ref: SPEC-GP-PASSWD", "checksum: sha256:51a3");

        String dedup = WikiRefRules.renderPageWithSpecRef(
                "Passwort zurücksetzen",
                "# Passwort zurücksetzen\n\nDokumentation nach Merge.\n\n## Ablauf\n\nToken per Mail.",
                new WikiRefRules.SpecRef("SPEC-GP-PASSWD", "1", "sha256:51a3"));
        assertThat(dedup).containsOnlyOnce("# Passwort zurücksetzen");

        List<WikiRefRules.ParsedSection> sections = WikiRefRules.parseSections(
                "Passwort zurücksetzen",
                "# Passwort zurücksetzen\n\nDokumentation nach Merge.\n\n## Ablauf\n\nToken per Mail.");
        assertThat(sections).hasSize(2);
        assertThat(sections.get(0).headingPath()).containsExactly("Passwort zurücksetzen");
        assertThat(sections.get(0).text()).isEqualTo("Dokumentation nach Merge.");
        assertThat(sections.get(1).headingPath()).containsExactly("Passwort zurücksetzen", "Ablauf");
        assertThat(sections.get(1).anchor()).isEqualTo("ablauf");
        assertThat(sections.get(1).text()).isEqualTo("Token per Mail.");
    }

    @Test void resolvesTraceIdAndBuildsWikiUpdatedEnvelope() {
        String traceFromHeader = WikiRefRules.resolveTraceId("e1f0a9b8c7d6e5f4a3b2c1d0e9f8a7b6", null);
        assertThat(traceFromHeader).isEqualTo("e1f0a9b8c7d6e5f4a3b2c1d0e9f8a7b6");

        String traceFromParent = WikiRefRules.resolveTraceId(
                "not-a-trace-id", "00-11223344556677889900aabbccddeeff-0123456789abcdef-01");
        assertThat(traceFromParent).isEqualTo("11223344556677889900aabbccddeeff");

        String generated = WikiRefRules.resolveTraceId(null, null);
        assertThat(generated).hasSize(32);

        Map<String, Object> event = WikiRefRules.buildWikiUpdatedEvent(
                "c2d7e9f1-4a6b-4c8d-9e0f-1a2b3c4d5e6f",
                traceFromHeader,
                Instant.parse("2026-11-21T14:00:00Z"),
                "passwd-reset.md",
                "3f9c2a1b",
                new WikiRefRules.SpecRef("SPEC-GP-PASSWD", "2", "sha256:" + "a".repeat(64)));
        assertThat(event.get("event_type")).isEqualTo("wiki.updated");
        assertThat(event.get("source")).isEqualTo(Map.of("system", "company-brain", "instance", "wiki"));
        assertThat(event.get("spec_ref")).isEqualTo(Map.of(
                "ref", "SPEC-GP-PASSWD",
                "version", 2,
                "checksum", "sha256:" + "a".repeat(64)));
        assertThat(event.get("payload")).isEqualTo(Map.of(
                "page", "passwd-reset.md",
                "revision", "3f9c2a1b",
                "spec_ref", Map.of(
                        "ref", "SPEC-GP-PASSWD",
                        "version", 2,
                        "checksum", "sha256:" + "a".repeat(64))));
    }
}
