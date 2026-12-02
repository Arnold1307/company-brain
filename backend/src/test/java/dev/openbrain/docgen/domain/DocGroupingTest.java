package dev.openbrain.docgen.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.openbrain.catalog.CommitSha;
import dev.openbrain.catalog.SourceId;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class DocGroupingTest {

    @Test
    void groupsByDirectorySplitsLargeGroupsAndExtractsModuleNames() {
        String large = "a".repeat(25_000);
        var f1 = new DocGrouping.GroupFile("src/order/Order.java", large, DocGrouping.sha256(large));
        var f2 = new DocGrouping.GroupFile("src/order/OrderItem.java", large, DocGrouping.sha256(large));
        var f3 = new DocGrouping.GroupFile("src/billing/Invoice.java", "class Invoice {}", DocGrouping.sha256("x"));
        var f4 = new DocGrouping.GroupFile("Main.java", "class Main {}", DocGrouping.sha256("y"));

        List<DocGrouping.CodeGroup> groups = DocGrouping.group(List.of(f4, f3, f2, f1), "gpt-test");
        assertThat(groups).hasSize(4);
        assertThat(groups).extracting(DocGrouping.CodeGroup::moduleName)
                .containsExactlyInAnyOrder("hauptmodul", "billing", "order", "order");
        assertThat(groups).extracting(DocGrouping.CodeGroup::key)
                .contains("root", "src/billing", "src/order", "src/order#2");
    }

    @Test
    void formatsFrontmatterAndSourcesAndDetectsGeneratedFlag() {
        CommitSha sha = new CommitSha("a".repeat(40));
        String rendered = DocGrouping.ensureFrontmatterAndSources(
                "---\ngenerated: false\n---\n\n# Bestellwesen\n\nRegeln.",
                "demo/shop",
                sha,
                DocTemplate.SPEC,
                List.of("src/order/Order.java"));

        assertThat(rendered).startsWith("---\ngenerated: true\nsource: demo/shop\ncommit: " + sha.value() + "\ntemplate: SPEC\n---");
        assertThat(rendered).contains("Quellen: `src/order/Order.java`");
        assertThat(DocGrouping.isGeneratedMarkdown(rendered)).isTrue();
        assertThat(DocGrouping.isGeneratedMarkdown("# Handgeschrieben\nText")).isFalse();
        assertThat(DocGrouping.isGeneratedMarkdown("---\ntitle: Manuell\n---\nText")).isFalse();
    }

    @Test
    void normalizesTargetFoldersAndRejectsTraversal() {
        assertThat(DocGrouping.normalizeTargetFolder(null, "demo/Shop Backend"))
                .isEqualTo("generiert/demo-shop-backend/");
        assertThat(DocGrouping.normalizeTargetFolder("team/doku", "demo/shop"))
                .isEqualTo("team/doku/");
        assertThatThrownBy(() -> DocGrouping.normalizeTargetFolder("../secrets", "demo/shop"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> DocGrouping.normalizeTargetFolder("/abs/path", "demo/shop"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void normalizesDocPathsAndComputesDiffKinds() {
        assertThat(DocGrouping.safeRelativeDocPath("order", DocTemplate.SPEC, "fallback.md"))
                .isEqualTo("spezifikation/order.md");
        assertThat(DocGrouping.safeRelativeDocPath("../evil.md", DocTemplate.TECH_DOCS, "modul.md"))
                .isEqualTo("technik/modul.md");

        CommitSha c1 = new CommitSha("1".repeat(40));
        CommitSha c2 = new CommitSha("2".repeat(40));
        DocFile unchanged = new DocFile("spezifikation/index.md", "same", DocGrouping.sha256("same"), List.of());
        DocFile oldOrder = new DocFile("spezifikation/order.md", "v1", DocGrouping.sha256("v1"), List.of());
        DocFile newOrder = new DocFile("spezifikation/order.md", "v2", DocGrouping.sha256("v2"), List.of());
        DocFile oldRemoved = new DocFile("spezifikation/old.md", "gone", DocGrouping.sha256("gone"), List.of());
        DocFile added = new DocFile("spezifikation/new.md", "neu", DocGrouping.sha256("neu"), List.of());

        DocRun base = new DocRun(
                new DocRunId(1), new SourceId(1), "demo/shop", DocTemplate.SPEC, "VAULT", "generiert/demo-shop/",
                c1, null, DocRunStatus.DONE, null, 0, 1L, Instant.EPOCH, Instant.EPOCH,
                List.of(unchanged, oldOrder, oldRemoved));
        DocRun head = new DocRun(
                new DocRunId(2), new SourceId(1), "demo/shop", DocTemplate.SPEC, "VAULT", "generiert/demo-shop/",
                c2, base.id(), DocRunStatus.DONE, null, 0, 1L, Instant.EPOCH, Instant.EPOCH,
                List.of(unchanged, newOrder, added));

        DocDiff initialDiff = DocGrouping.computeDiff(null, base, List.of());
        assertThat(initialDiff.files()).allMatch(f -> f.kind() == DocDiff.ChangeKind.ADDED);

        DocDiff diff = DocGrouping.computeDiff(base, head, List.of("abc1234 feat: update"));
        assertThat(diff.codeCommits()).containsExactly("abc1234 feat: update");
        assertThat(diff.files()).containsExactly(
                new DocDiff.FileChange("spezifikation/index.md", DocDiff.ChangeKind.UNCHANGED, "same", "same"),
                new DocDiff.FileChange("spezifikation/new.md", DocDiff.ChangeKind.ADDED, "", "neu"),
                new DocDiff.FileChange("spezifikation/old.md", DocDiff.ChangeKind.REMOVED, "gone", ""),
                new DocDiff.FileChange("spezifikation/order.md", DocDiff.ChangeKind.CHANGED, "v1", "v2"));
    }

    @Test
    void validatesDocRunIdAndExceptionConflicts() {
        assertThatThrownBy(() -> new DocRunId(0)).isInstanceOf(IllegalArgumentException.class);
        var ex = new DocGenException(DocGenException.Code.DOCGEN_CONFLICT, "Konflikt", List.of("a.md"));
        assertThat(ex.code()).isEqualTo(DocGenException.Code.DOCGEN_CONFLICT);
        assertThat(ex.conflicts()).containsExactly("a.md");
    }
}
