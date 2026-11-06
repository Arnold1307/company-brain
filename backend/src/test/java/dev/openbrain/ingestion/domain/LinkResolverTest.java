package dev.openbrain.ingestion.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class LinkResolverTest {

    private static ResolvedLink resolve(String body, String... paths) {
        var raw = MarkdownParser.parse("n.md", body).links();
        return LinkResolver.resolve(raw, Set.of(paths)).get(0);
    }

    @Test
    void shortNameResolvesLikeObsidian() {
        var r = resolve("[[Versand]]", "fachlich/Versand.md");
        assertThat(r.state()).isEqualTo(LinkState.RESOLVED);
        assertThat(r.targetPaths()).containsExactly("fachlich/Versand.md");
    }

    @Test
    void duplicateNameIsAmbiguous() {
        var r = resolve("[[Versand]]", "a/Versand.md", "b/Versand.md");
        assertThat(r.state()).isEqualTo(LinkState.AMBIGUOUS);
        assertThat(r.targetPaths()).containsExactlyInAnyOrder("a/Versand.md", "b/Versand.md");
    }

    @Test
    void missingTargetIsDeadNotDropped() {
        assertThat(LinkResolver.resolve(MarkdownParser.parse("n.md", "[[Fehlt]]").links(), Set.of()))
                .hasSize(1)
                .allSatisfy(r -> assertThat(r.state()).isEqualTo(LinkState.DEAD));
    }

    @Test
    void pathQualifiedLinkDisambiguates() {
        assertThat(resolve("[[a/Versand]]", "a/Versand.md", "b/Versand.md").state()).isEqualTo(LinkState.RESOLVED);
    }

    @Test
    void matchesIgnoringCaseWithUmlautsAndSpaces() {
        assertThat(resolve("[[rückgabe prozess]]", "x/Rückgabe Prozess.md").state()).isEqualTo(LinkState.RESOLVED);
    }

    @Test
    void embedWithExtensionResolvesAttachment() {
        assertThat(resolve("![[Bild.png]]", "assets/Bild.png").state()).isEqualTo(LinkState.RESOLVED);
    }

    @Test
    void sameNoteHeadingLinkIsResolvedWithoutTarget() {
        var r = resolve("[[#Abschnitt]]", "a.md");
        assertThat(r.state()).isEqualTo(LinkState.RESOLVED);
        assertThat(r.targetPaths()).isEqualTo(List.of());
    }
}
