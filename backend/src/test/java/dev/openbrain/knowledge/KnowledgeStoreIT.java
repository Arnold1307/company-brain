package dev.openbrain.knowledge;

import static dev.openbrain.identity.AccessScopeTestSupport.scopeOf;
import static dev.openbrain.knowledge.KnowledgeTestData.deadLink;
import static dev.openbrain.knowledge.KnowledgeTestData.doc;
import static dev.openbrain.knowledge.KnowledgeTestData.linkTo;
import static dev.openbrain.knowledge.KnowledgeTestData.note;
import static dev.openbrain.knowledge.KnowledgeTestData.sha;
import static dev.openbrain.knowledge.KnowledgeTestData.sourceId;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.openbrain.PostgresTestBase;
import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.identity.AccessScope;
import dev.openbrain.knowledge.application.DocumentNotFound;
import dev.openbrain.knowledge.application.DocumentView;
import dev.openbrain.knowledge.application.GraphView;
import dev.openbrain.knowledge.application.NoteEntry;
import dev.openbrain.knowledge.application.ReadBacklinks;
import dev.openbrain.knowledge.application.ReadDocument;
import dev.openbrain.knowledge.application.ReadGraph;
import dev.openbrain.knowledge.application.ReadVaultTree;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Writing snapshots and reading them back within an {@link AccessScope}. Real PostgreSQL; the readable sources are
 * filtered in the SQL queries, so every read here goes through the use cases and their store.
 */
class KnowledgeStoreIT extends PostgresTestBase {

    @Autowired
    KnowledgeWriter writer;

    @Autowired
    ReadDocument readDocument;

    @Autowired
    ReadVaultTree readTree;

    @Autowired
    ReadBacklinks readBacklinks;

    @Autowired
    ReadGraph readGraph;

    @Autowired
    JdbcTemplate jdbc;

    SourceId shop;
    SourceId vault;

    @BeforeEach
    void clean() {
        jdbc.update("delete from source_snapshot");
        shop = sourceId(jdbc, "shop/backend");
        vault = sourceId(jdbc, "wissen/company-vault");
    }

    // --- from the brief ---

    @Test
    void newSnapshotIsInvisibleUntilActivated() {
        SnapshotId s = begin();
        add(s, "a.md");
        assertThat(read("a.md")).isEmpty();
        writer.activate(s);
        assertThat(read("a.md")).isPresent();
    }

    @Test
    void failedSnapshotKeepsLastGood() {
        writer.activate(good("a.md"));
        writer.markFailed(begin(), "x");
        assertThat(read("a.md")).isPresent();
    }

    @Test
    void unchangedSectionKeepsEmbedding() {
        @Nullable String e = embeddingOf(embedded(activated(good("a.md"))));
        assertThat(e).isNotNull();
        assertThat(embeddingOf(activated(good("a.md")))).isEqualTo(e);
    }

    @Test
    void changedSectionGetsNoOldEmbedding() {
        embedded(activated(good("a.md")));
        SnapshotId next = begin();
        writer.addDocument(next, doc("a.md", DocumentType.DOC, "geänderter Inhalt"));
        writer.activate(next);
        assertThat(embeddingOf(next)).isNull();
    }

    // --- snapshot rules ---

    @Test
    void activationLeavesOneActiveSnapshotPerSourceAndRef() {
        SnapshotId first = begin();
        writer.addDocument(first, doc("README.md", DocumentType.README, "alt"));
        writer.activate(first);
        SnapshotId second = begin();
        writer.addDocument(second, doc("README.md", DocumentType.README, "neu"));
        writer.activate(second);

        Integer active = jdbc.queryForObject(
                "select count(*) from source_snapshot where source_id = ? and ref = 'LIVE' and status = 'ACTIVE'",
                Integer.class,
                shop.value());
        assertThat(active).isEqualTo(1);
        assertThat(read("README.md").orElseThrow().sections().getFirst().text()).isEqualTo("neu");
    }

    @Test
    void refsAreSeparate() {
        SnapshotId develop = writer.beginSnapshot(shop, RefKind.DEVELOP, sha(2));
        writer.addDocument(develop, doc("README.md", DocumentType.README, "Entwicklung"));
        writer.activate(develop);

        assertThat(read("README.md")).isEmpty();
        assertThat(readDocument.read(scopeOf(shop), shop, "README.md", RefKind.DEVELOP).ref())
                .isEqualTo(RefKind.DEVELOP);
    }

    @Test
    void failedSnapshotCannotBeActivated() {
        SnapshotId s = good("a.md");
        writer.markFailed(s, "Branch prod nicht gefunden");
        assertThatThrownBy(() -> writer.activate(s)).isInstanceOf(IllegalStateException.class);
        assertThat(read("a.md")).isEmpty();
        assertThat(jdbc.queryForObject("select failure_reason from source_snapshot where id = ?", String.class, s.value()))
                .isEqualTo("Branch prod nicht gefunden");
    }

    @Test
    void freshnessComesFromTheRecordedCommitDistance() {
        SnapshotId s = good("README.md");
        writer.recordCommitsBehind(s, "README.md", 34);
        writer.activate(s);
        DocumentView view = read("README.md").orElseThrow();
        assertThat(view.freshness().commitsBehind()).isEqualTo(34);
        assertThat(view.freshness().lastChangedAt()).isEqualTo(KnowledgeTestData.CHANGED_AT);
        assertThat(view.commit()).isEqualTo(sha(1).value());
    }

    // --- the access filter, from SQL up ---

    @Test
    void documentOfForeignSourceIsNotFound() {
        writer.activate(good("README.md"));
        assertThatThrownBy(() -> readDocument.read(scopeOf(vault), shop, "README.md", RefKind.LIVE))
                .isInstanceOf(DocumentNotFound.class);
        assertThatThrownBy(() -> readDocument.read(scopeOf(), shop, "README.md", RefKind.LIVE))
                .isInstanceOf(DocumentNotFound.class);
    }

    @Test
    void foreignDocumentAndMissingDocumentFailAlike() {
        writer.activate(good("README.md"));
        Throwable foreign = catchNotFound(() -> readDocument.read(scopeOf(vault), shop, "README.md", RefKind.LIVE));
        Throwable missing = catchNotFound(() -> readDocument.read(scopeOf(shop), shop, "nope.md", RefKind.LIVE));
        assertThat(foreign).hasSameClassAs(missing).hasMessage(missing.getMessage());
    }

    @Test
    void treeListsOnlyReadableVaultNotes() {
        activateVault(note("fachlich/Versand.md", Map.of(), List.of()), note("fachlich/Retoure.md", Map.of(), List.of()));
        writer.activate(good("README.md"));

        assertThat(readTree.read(scopeOf(vault)).notes())
                .extracting(NoteEntry::path)
                .containsExactly("fachlich/Retoure.md", "fachlich/Versand.md");
        assertThat(readTree.read(scopeOf(shop)).notes()).isEmpty();
        assertThat(readTree.read(scopeOf()).notes()).isEmpty();
    }

    @Test
    void backlinksNeedTheVault() {
        activateVault(
                note("fachlich/Versand.md", Map.of(), List.of()),
                note("fachlich/Retoure.md", Map.of(), List.of(linkTo("fachlich/Versand.md"), deadLink("Gibtsnicht"))));

        assertThat(readBacklinks.read(scopeOf(vault), "fachlich/Versand.md"))
                .extracting(NoteEntry::path)
                .containsExactly("fachlich/Retoure.md");
        assertThatThrownBy(() -> readBacklinks.read(scopeOf(shop), "fachlich/Versand.md"))
                .isInstanceOf(DocumentNotFound.class);
        assertThatThrownBy(() -> readBacklinks.read(scopeOf(vault), "fachlich/Fehlt.md"))
                .isInstanceOf(DocumentNotFound.class);
    }

    @Test
    void graphHidesForeignSources() {
        activateVault(
                note("fachlich/Versand.md", Map.of("projects", List.of("shop/backend")), List.of()),
                note("fachlich/Retoure.md", Map.of(), List.of(linkTo("fachlich/Versand.md"))));
        writer.activate(good("README.md"));

        GraphView withBoth = readGraph.read(scopeOf(vault, shop));
        assertThat(withBoth.nodes()).extracting(GraphView.Node::id)
                .containsExactlyInAnyOrder("note:fachlich/Versand.md", "note:fachlich/Retoure.md", "project:shop/backend");
        assertThat(withBoth.edges()).containsExactlyInAnyOrder(
                new GraphView.Edge("note:fachlich/Retoure.md", "note:fachlich/Versand.md"),
                new GraphView.Edge("note:fachlich/Versand.md", "project:shop/backend"));

        GraphView vaultOnly = readGraph.read(scopeOf(vault));
        assertThat(vaultOnly.nodes()).extracting(GraphView.Node::id)
                .containsExactlyInAnyOrder("note:fachlich/Versand.md", "note:fachlich/Retoure.md");
        assertThat(vaultOnly.edges()).containsExactly(
                new GraphView.Edge("note:fachlich/Retoure.md", "note:fachlich/Versand.md"));

        GraphView shopOnly = readGraph.read(scopeOf(shop));
        assertThat(shopOnly.nodes()).isEmpty();
        assertThat(shopOnly.edges()).isEmpty();
    }

    @Test
    void sqlMetacharactersInPathAreHarmless() {
        writer.activate(good("README.md"));
        assertThatThrownBy(() -> readDocument.read(scopeOf(shop), shop, "x' or '1'='1", RefKind.LIVE))
                .isInstanceOf(DocumentNotFound.class);
        assertThatThrownBy(() -> readBacklinks.read(scopeOf(vault), "'); drop table document;--"))
                .isInstanceOf(DocumentNotFound.class);
        assertThat(jdbc.queryForObject("select count(*) from document", Integer.class)).isEqualTo(1);
    }

    // --- helpers ---

    private SnapshotId begin() {
        return writer.beginSnapshot(shop, RefKind.LIVE, sha(1));
    }

    private void add(SnapshotId s, String path) {
        writer.addDocument(s, doc(path, DocumentType.DOC, "Inhalt " + path));
    }

    /** A fully written, not yet activated snapshot with one document. */
    private SnapshotId good(String path) {
        SnapshotId s = begin();
        add(s, path);
        return s;
    }

    private SnapshotId activated(SnapshotId s) {
        writer.activate(s);
        return s;
    }

    private void activateVault(DocumentInput... notes) {
        SnapshotId s = writer.beginSnapshot(vault, RefKind.MAIN, sha(3));
        for (DocumentInput n : notes) {
            writer.addDocument(s, n);
        }
        writer.activate(s);
    }

    private Optional<DocumentView> read(String path) {
        try {
            return Optional.of(readDocument.read(scopeOf(shop), shop, path, RefKind.LIVE));
        } catch (DocumentNotFound e) {
            return Optional.empty();
        }
    }

    /** Gives the snapshot's chunks an embedding, as the embedding job (Task 21) would. */
    /** Gives the snapshot's chunks an embedding of the configured model (example config: 1024 dimensions). */
    private SnapshotId embedded(SnapshotId s) {
        jdbc.update(
                "update chunk set embedding = cast(? as vector), embedding_model = 'embedding-model'"
                        + " where document_id in (select id from document where snapshot_id = ?)",
                "[" + "0.1,".repeat(1023) + "0.1]",
                s.value());
        return s;
    }

    /** The embedding of the snapshot's only chunk, as text; null when it has none. */
    private @Nullable String embeddingOf(SnapshotId s) {
        return jdbc.queryForObject(
                "select c.embedding::text from chunk c join document d on d.id = c.document_id where d.snapshot_id = ?",
                String.class,
                s.value());
    }

    private static Throwable catchNotFound(Runnable call) {
        try {
            call.run();
        } catch (DocumentNotFound e) {
            return e;
        }
        throw new AssertionError("expected DocumentNotFound");
    }
}
