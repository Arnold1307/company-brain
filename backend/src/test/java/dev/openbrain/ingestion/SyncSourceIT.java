package dev.openbrain.ingestion;

import dev.openbrain.identity.AccessScope;
import static dev.openbrain.identity.AccessScopeTestSupport.scopeOf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.openbrain.catalog.CommitSha;
import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.ingestion.application.GetSourceStatus;
import dev.openbrain.ingestion.application.ReconcileAll;
import dev.openbrain.ingestion.application.RecoverInterruptedSyncs;
import dev.openbrain.ingestion.application.StatusView;
import dev.openbrain.ingestion.application.SyncSource;
import dev.openbrain.ingestion.events.SnapshotActivated;
import dev.openbrain.knowledge.SnapshotId;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

@RecordApplicationEvents
class SyncSourceIT extends SyncTestBase {

    @Autowired SyncSource syncSource;
    @Autowired ReconcileAll reconcileAll;
    @Autowired GetSourceStatus getStatus;
    @Autowired RecoverInterruptedSyncs recover;
    @Autowired ApplicationEvents applicationEvents;

    SyncTestRemote repo;
    SyncTestRemote vaultRepo;

    @BeforeEach
    void repositories() throws Exception {
        repo = new SyncTestRemote(tmp, "shop")
                .commit("README.md", "# Shop\n\nDer Shop.")
                .commit("CHANGELOG.md", "# Changelog\n\n## 1.0\n- Start")
                .commit("docs/versand.md", "# Versand\n\nSiehe [[Retoure]] und [[fehlt]].")
                .commit("docs/Retoure.md", "# Retoure\n\nText")
                .publish("prod");
        vaultRepo = new SyncTestRemote(tmp, "vault")
                .commit("fachlich/Versand.md", "---\nprojects: [shop/backend]\n---\n# Versand\n\nSiehe [[Retoure]].")
                .commit("fachlich/Retoure.md", "# Retoure\n\nText")
                .commit("templates/Vorlage.md", "# Vorlage");
        REMOTES.put(SHOP_PATH, repo.bare);
        REMOTES.put(VAULT_PATH, vaultRepo.bare);
    }

    void sync(SourceId source, RefKind ref) {
        syncSource.sync(source, ref);
    }

    List<SnapshotActivated> activations() {
        return applicationEvents.stream(SnapshotActivated.class).toList();
    }

    StatusView.RefStatus status(SourceId source, RefKind ref) {
        return getStatus.read(scopeOf(source)).sources().stream()
                .filter(s -> s.id() == source.value())
                .findFirst()
                .orElseThrow()
                .refs()
                .stream()
                .filter(r -> r.ref() == ref)
                .findFirst()
                .orElseThrow();
    }

    // --- from the brief ---

    @Test
    void syncActivatesAndPublishesEvent() throws Exception {
        sync(shop, RefKind.DEVELOP);
        assertThat(activations()).singleElement().satisfies(e -> {
            assertThat(e.source()).isEqualTo(shop);
            assertThat(e.ref()).isEqualTo(RefKind.DEVELOP);
            assertThat(e.commit()).isEqualTo(headOf(repo));
            assertThat(e.previous()).isEmpty();
            assertThat(e.firstSync()).isTrue();
        });
        assertThat(activeCommit(shop, RefKind.DEVELOP)).contains(headOf(repo));
    }

    @Test
    void sameCommitIsNoOp() {
        sync(shop, RefKind.DEVELOP);
        sync(shop, RefKind.DEVELOP);
        assertThat(activations()).hasSize(1);
        assertThat(jdbc.queryForObject(
                        "select count(*) from source_snapshot where source_id = ?", Long.class, shop.value()))
                .isEqualTo(1);
    }

    @Test
    void projectSyncsBothRefs() throws Exception {
        reconcileAll.run();
        assertThat(queued("sync")).hasSize(3);
        drain();
        assertThat(activeRefs(shop)).containsExactlyInAnyOrder(RefKind.DEVELOP, RefKind.LIVE);
        assertThat(activeRefs(vault)).containsExactly(RefKind.MAIN);
    }

    @Test
    void reconcileTwiceInOneDayQueuesNothingNew() {
        reconcileAll.run();
        reconcileAll.run();
        assertThat(queued("sync")).hasSize(3);
    }

    @Test
    void missingLiveBranchKeepsLastGoodAndExplains() throws Exception {
        sync(shop, RefKind.LIVE);
        repo.deleteBranch("prod");
        sync(shop, RefKind.LIVE);
        assertThat(activeCommit(shop, RefKind.LIVE)).isPresent();
        assertThat(status(shop, RefKind.LIVE).error()).contains("Branch prod nicht gefunden");
        assertThat(status(shop, RefKind.LIVE).activeCommit()).isNotNull();
    }

    @Test
    void emptyRepoIsReportedNotCrashed() throws Exception {
        REMOTES.put(SHOP_PATH, SyncTestRemote.empty(tmp, "leer").bare);
        sync(shop, RefKind.DEVELOP);
        assertThat(status(shop, RefKind.DEVELOP).error()).contains("leer");
        assertThat(activeRefs(shop)).isEmpty();
    }

    @Test
    void missingChangelogIsAWarningNotAFailure() throws Exception {
        repo.delete("CHANGELOG.md");
        sync(shop, RefKind.DEVELOP);
        assertThat(status(shop, RefKind.DEVELOP).warnings()).contains("CHANGELOG.md fehlt");
        assertThat(status(shop, RefKind.DEVELOP).error()).isNull();
        assertThat(activeCommit(shop, RefKind.DEVELOP)).isPresent();
    }

    @Test
    void forcePushCreatesNewSnapshot() throws Exception {
        sync(shop, RefKind.DEVELOP);
        CommitSha before = headOf(repo);
        repo.forcePush();
        sync(shop, RefKind.DEVELOP);
        assertThat(activeCommit(shop, RefKind.DEVELOP)).contains(headOf(repo));
        assertThat(headOf(repo)).isNotEqualTo(before);
        assertThat(activations()).hasSize(2);
        assertThat(activations().getLast().previous()).contains(before);
        assertThat(activations().getLast().firstSync()).isFalse();
    }

    // --- what the sync stores ---

    @Test
    void documentsGetTypesLinksAndCommitsBehind() {
        sync(shop, RefKind.DEVELOP);
        assertThat(jdbc.queryForList(
                        "select d.path || ':' || d.type from document d join source_snapshot s on s.id = d.snapshot_id"
                                + " where s.source_id = ? order by d.path",
                        String.class, shop.value()))
                .containsExactly(
                        "CHANGELOG.md:CHANGELOG", "docs/Retoure.md:DOC", "docs/versand.md:DOC", "README.md:README");
        assertThat(jdbc.queryForList(
                        "select l.target || ':' || l.status from doc_link l join document d on d.id = l.document_id"
                                + " where d.path = 'docs/versand.md' order by l.position",
                        String.class))
                .containsExactly("Retoure:RESOLVED", "fehlt:DEAD");
        // README is the oldest of four commits: three commits came after its last change
        assertThat(jdbc.queryForObject("select commits_behind from document where path = 'README.md'", Integer.class))
                .isEqualTo(3);
        assertThat(jdbc.queryForObject(
                        "select commits_behind from document where path = 'docs/Retoure.md'", Integer.class))
                .isZero();
    }

    @Test
    void vaultSyncReadsNotesAndSkipsExcludedFolders() {
        sync(vault, RefKind.MAIN);
        assertThat(jdbc.queryForList(
                        "select d.path from document d join source_snapshot s on s.id = d.snapshot_id"
                                + " where s.source_id = ? order by d.path",
                        String.class, vault.value()))
                .containsExactly("fachlich/Retoure.md", "fachlich/Versand.md");
        assertThat(jdbc.queryForObject(
                        "select l.target_path from doc_link l join document d on d.id = l.document_id"
                                + " where d.path = 'fachlich/Versand.md'",
                        String.class))
                .isEqualTo("fachlich/Retoure.md");
    }

    @Test
    void failedFetchKeepsLastGoodStateAndStatusHasNoInternals() throws Exception {
        sync(shop, RefKind.DEVELOP);
        CommitSha good = headOf(repo);
        deleteTree(repo.bare);

        assertThatThrownBy(() -> sync(shop, RefKind.DEVELOP)).isInstanceOf(RuntimeException.class);

        assertThat(activeCommit(shop, RefKind.DEVELOP)).contains(good);
        assertThat(status(shop, RefKind.DEVELOP).error()).isNotBlank().doesNotContain(tmp.toString());
    }

    // --- crash recovery ---

    @Test
    void buildingSnapshotsAreFailedAtStartupAndActiveOnesStay() {
        sync(shop, RefKind.DEVELOP);
        CommitSha active = activeCommit(shop, RefKind.DEVELOP).orElseThrow();
        SnapshotId stuck = writer.beginSnapshot(shop, RefKind.LIVE, active);

        assertThat(recover.run()).isEqualTo(1);

        assertThat(jdbc.queryForObject("select status from source_snapshot where id = ?", String.class, stuck.value()))
                .isEqualTo("FAILED");
        assertThat(jdbc.queryForObject(
                        "select failure_reason from source_snapshot where id = ?", String.class, stuck.value()))
                .isNotBlank();
        assertThat(activeCommit(shop, RefKind.DEVELOP)).contains(active);
        assertThat(recover.run()).isZero();
    }

    // --- status page ---

    @Test
    void statusShowsOnlyReadableSources() {
        sync(shop, RefKind.DEVELOP);
        StatusView view = getStatus.read(scopeOf(shop));
        assertThat(view.sources()).extracting(StatusView.SourceStatus::id).containsExactly(shop.value());
        List<StatusView.RefStatus> refs = view.sources().getFirst().refs();
        assertThat(refs).extracting(StatusView.RefStatus::ref).containsExactly(RefKind.DEVELOP, RefKind.LIVE);
        assertThat(refs.getFirst().activeCommit()).isNotNull();
        assertThat(refs.getLast().activeCommit()).isNull();
        assertThat(getStatus.read(scopeOf()).sources()).isEmpty();
    }

    @Test
    void contributedNotesRespectTheScope() {
        // The drift budget note is a system-wide counter with no source content, so it is shown to everyone.
        // Only source-derived notes must follow the scope.
        assertThat(sourceNotes(scopeOf(shop))).containsExactly("Suche");
        assertThat(sourceNotes(scopeOf(shop, vault))).containsExactly("Suche", "Embeddings");
    }

    private java.util.List<String> sourceNotes(AccessScope scope) {
        return getStatus.read(scope).notes().stream()
                .map(n -> n.area())
                .filter(area -> !"drift".equals(area))
                .toList();
    }

    private static CommitSha headOf(SyncTestRemote remote) throws Exception {
        return remote.head();
    }

    private static void deleteTree(Path dir) throws IOException {
        try (Stream<Path> walk = Files.walk(dir)) {
            for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) {
                p.toFile().setWritable(true);
                Files.delete(p);
            }
        }
    }
}
