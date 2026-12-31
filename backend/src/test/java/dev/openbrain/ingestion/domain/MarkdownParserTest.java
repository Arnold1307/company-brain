package dev.openbrain.ingestion.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class MarkdownParserTest {

    private static ParsedDocument parse(String path, String content) {
        return MarkdownParser.parse(path, content);
    }

    private static List<RawLink> links(String body) {
        return parse("n.md", body).links();
    }

    private static RawLink link(String target, String heading, String alias) {
        return new RawLink(target, heading, alias, false);
    }

    private static String sectionText(String body) {
        return parse("n.md", body).sections().get(0).text();
    }

    @Test
    void readsFrontmatterAndInlineTags() {
        var d = parse("n.md", "---\nprojects: [shop/backend]\n---\n# T\n#fachlich");
        assertThat(d.frontmatter()).containsKey("projects");
        assertThat(d.tags()).contains("fachlich");
    }

    @Test
    void parsesWikilinkAliasAndHeading() {
        assertThat(links("[[Versand#Express|hier]]")).containsExactly(link("Versand", "Express", "hier"));
    }

    @Test
    void parsesEmbeds() {
        assertThat(links("![[Bild.png]]").get(0).embed()).isTrue();
    }

    @Test
    void calloutKeepsText() {
        assertThat(sectionText("> [!note] Achtung\n> Frist")).contains("Frist");
    }

    @Test
    void splitsByHeadings() {
        assertThat(parse("n.md", "# A\nx\n## B\ny").sections())
                .extracting(Section::headingPath)
                .containsExactly(List.of("A"), List.of("A", "B"));
    }

    @Test
    void brokenYamlKeepsBodyAndEmptyFrontmatter() {
        var d = parse("n.md", "---\n: : :\n---\n# Titel\nText");
        assertThat(d.frontmatter()).isEmpty();
        assertThat(d.title()).isEqualTo("Titel");
        assertThat(d.sections().get(0).text()).contains("Text");
    }

    @Test
    void titleFallsBackToFileNameWithUmlauts() {
        assertThat(parse("fachlich/Rückgabe Prozess.md", "Text").title()).isEqualTo("Rückgabe Prozess");
    }

    @Test
    void ignoresLinksAndTagsInCode() {
        var d = parse("n.md", "# T\n`[[A]] #x`\n\n```\n[[B]] #y\n```\n[[C]] #z");
        assertThat(d.links()).extracting(RawLink::target).containsExactly("C");
        assertThat(d.tags()).containsExactly("z");
    }

    @Test
    void readsFrontmatterTagsAndIgnoresNumbersAndHeadings() {
        var d = parse("n.md", "---\ntags: [a, b]\n---\n# T\nIssue #12 und [[X#Y]] #c/d");
        assertThat(d.tags()).containsExactly("a", "b", "c/d");
    }

    @Test
    void unclosedFrontmatterIsBody() {
        var d = parse("n.md", "---\nfoo: 1\n# T\nText");
        assertThat(d.frontmatter()).isEmpty();
        assertThat(d.title()).isEqualTo("T");
    }

    @Test
    void sectionHashIsStableAcrossWhitespaceAndDiffersOnContent() {
        var a = parse("n.md", "# A\nfoo   bar\r\n").sections().get(0);
        var b = parse("n.md", "# A\nfoo bar").sections().get(0);
        var c = parse("n.md", "# A\nfoo baz").sections().get(0);
        assertThat(a.contentHash()).isEqualTo(b.contentHash()).hasSize(64).isNotEqualTo(c.contentHash());
        assertThat(a.anchor()).isEqualTo("A");
    }

    @Test
    void textBeforeFirstHeadingFormsRootSection() {
        var s = parse("n.md", "Intro\n# A\nx").sections();
        assertThat(s).extracting(Section::headingPath).containsExactly(List.of(), List.of("A"));
    }

    @Test
    void sectionHashIgnoresBlankLineRuns() {
        var a = parse("n.md", "# A\nfoo\n\n\n\nbar").sections().get(0);
        var b = parse("n.md", "# A\nfoo\n\nbar").sections().get(0);
        assertThat(a.contentHash()).isEqualTo(b.contentHash());
    }

    @Test
    void stripsByteOrderMark() {
        assertThat(parse("n.md", "﻿---\na: 1\n---\n# T").frontmatter()).containsKey("a");
    }
}
