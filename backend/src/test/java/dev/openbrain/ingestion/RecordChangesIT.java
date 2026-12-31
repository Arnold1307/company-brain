package dev.openbrain.ingestion;

import static dev.openbrain.identity.AccessScopeTestSupport.scopeOf;
import static org.assertj.core.api.Assertions.assertThat;

import dev.openbrain.catalog.RefKind;
import dev.openbrain.changes.LiveStage;
import dev.openbrain.changes.application.ChangeFilter;
import dev.openbrain.changes.application.ChangeView;
import dev.openbrain.changes.application.ListChanges;
import dev.openbrain.changes.application.RecordChanges;
import java.time.Instant;
import java.time.Duration;
import java.util.List;
import dev.openbrain.ingestion.application.SyncSource;
import dev.openbrain.ingestion.events.SnapshotActivated;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

@RecordApplicationEvents
class RecordChangesIT extends SyncTestBase {

    @Autowired SyncSource syncSource;
    @Autowired RecordChanges recordChanges;
    @Autowired ListChanges listChanges;
    @Autowired ApplicationEvents applicationEvents;
    SyncTestRemote repo;

    @BeforeEach
    void repository() throws Exception {
        repo = new SyncTestRemote(tmp, "shop")
                .commit("README.md", "# Shop\n")
                .commit("CHANGELOG.md", "# Changelog\n")
                .publish("prod");
        SyncTestRemote vaultRepo = new SyncTestRemote(tmp, "vault")
                .commit("fachlich/Versand.md", "# Versand\n\nText")
                .publish("main");
        REMOTES.put(SHOP_PATH, repo.bare);
        REMOTES.put(VAULT_PATH, vaultRepo.bare);
    }

    @Test
    void entryOnlyInDevelopIsNotLive() throws Exception {
        repo.commit("CHANGELOG.md", "## [Unreleased]\n### Added\n- Express Versand\n");
        syncSource.sync(shop, RefKind.DEVELOP);

        assertThat(items()).singleElement().satisfies(item -> assertThat(item.stage()).isEqualTo(LiveStage.NOT_LIVE));
    }

    @Test
    void publishedChangeCarriesTheChangelogCategory() throws Exception {
        repo.commit("CHANGELOG.md", "## [Unreleased]\n### Added\n- Express Versand\n### Fixed\n- Retourenfrist\n");
        syncSource.sync(shop, RefKind.DEVELOP);

        var published = applicationEvents.stream(dev.openbrain.platform.events.ChangesRecorded.class)
                .filter(event -> event.source().equals(shop)).toList().getLast();
        assertThat(published.changes())
                .extracting(dev.openbrain.platform.events.RecordedChange::text,
                        dev.openbrain.platform.events.RecordedChange::category)
                .containsExactlyInAnyOrder(
                        org.assertj.core.groups.Tuple.tuple("Express Versand", "ADDED"),
                        org.assertj.core.groups.Tuple.tuple("Retourenfrist", "FIXED"));
    }

    @Test
    void entryReachingLiveGetsLiveSinceEvenAfterSquashLikeCopy() throws Exception {
        repo.commit("CHANGELOG.md", "## [Unreleased]\n### Added\n- Express Versand\n");
        syncSource.sync(shop, RefKind.DEVELOP);
        Instant before = Instant.now();
        repo.publish("prod");
        syncSource.sync(shop, RefKind.LIVE);

        assertThat(items()).singleElement().satisfies(item -> {
            assertThat(item.stage()).isEqualTo(LiveStage.LIVE);
            assertThat(item.liveSince()).isNotNull().isAfterOrEqualTo(before);
        });
    }

    @Test
    void redeliveryCreatesNoDuplicates() throws Exception {
        repo.commit("CHANGELOG.md", "## [Unreleased]\n### Added\n- Express Versand\n");
        syncSource.sync(shop, RefKind.DEVELOP);
        var event = applicationEvents.stream(SnapshotActivated.class).toList().getLast();
        recordChanges.record(event);
        recordChanges.record(event);

        assertThat(items()).hasSize(1);
    }

    @Test
    void dateComesFromGitNotChangelogText() throws Exception {
        repo.commit("CHANGELOG.md", "## [1.0.0] - 2020-01-01\n### Fixed\n- Retourenfrist\n");
        syncSource.sync(shop, RefKind.DEVELOP);

        assertThat(items()).singleElement().satisfies(item ->
                assertThat(item.occurredAt()).isAfter(Instant.parse("2025-01-01T00:00:00Z")));
    }

    @Test
    void unrecognizedChangelogUsesDiffAsEntry() throws Exception {
        repo.commit("CHANGELOG.md", "# Changelog\nNeu: Express Versand\n");
        syncSource.sync(shop, RefKind.DEVELOP);

        assertThat(items()).extracting(ChangeView::text).anyMatch(text -> text.contains("Neu: Express Versand"));
    }

    @Test
    void rewordedEntryIsNewAndOnlyTheLiveWordingIsLive() throws Exception {
        repo.commit("CHANGELOG.md", "## [Unreleased]\n### Added\n- Express\n");
        syncSource.sync(shop, RefKind.DEVELOP);
        repo.commit("CHANGELOG.md", "## [1.1.0]\n### Added\n- Expressversand\n");
        repo.publish("prod");
        syncSource.sync(shop, RefKind.LIVE);

        assertThat(items()).hasSize(2);
        assertThat(items()).filteredOn(item -> item.text().equals("Express")).singleElement()
                .satisfies(item -> assertThat(item.stage()).isEqualTo(LiveStage.NOT_LIVE));
        assertThat(items()).filteredOn(item -> item.text().equals("Expressversand")).singleElement()
                .satisfies(item -> assertThat(item.stage()).isEqualTo(LiveStage.LIVE));
    }

    @Test
    void hotfixOnlyInLiveIsRecordedAsLive() throws Exception {
        repo.commitOnBranch("prod", "CHANGELOG.md", "## [1.0.1]\n### Fixed\n- Hotfix Retoure\n");
        syncSource.sync(shop, RefKind.LIVE);

        assertThat(items()).filteredOn(item -> item.text().equals("Hotfix Retoure")).singleElement()
                .satisfies(item -> assertThat(item.stage()).isEqualTo(LiveStage.LIVE));
    }

    @Test
    void firstSyncBackfillsOnlyCurrentChangesWithinNinetyDays() throws Exception {
        Instant now = Instant.now();
        repo.commit("CHANGELOG.md", "## [Unreleased]\n### Added\n- Outside window\n", now.minus(Duration.ofDays(91)));
        repo.commit("CHANGELOG.md", "## [Unreleased]\n### Added\n- Inside window\n", now.minus(Duration.ofDays(89)));
        syncSource.sync(shop, RefKind.DEVELOP);

        assertThat(items()).extracting(ChangeView::text).containsExactly("Inside window");
    }

    @Test
    void vaultPushBecomesEvent() throws Exception {
        syncSource.sync(vault, RefKind.MAIN);

        assertThat(listChanges.list(scopeOf(vault), new ChangeFilter(null, null, null, null, null)).items())
                .anySatisfy(item -> {
                    assertThat(item.path()).isEqualTo("fachlich/Versand.md");
                    assertThat(item.author()).isEqualTo("Tester");
                    assertThat(item.kind()).isEqualTo(dev.openbrain.changes.ChangeKind.VAULT);
                });
    }

    @Test
    void foreignSourceIsFiltered() throws Exception {
        repo.commit("CHANGELOG.md", "## [Unreleased]\n### Added\n- Express Versand\n");
        syncSource.sync(shop, RefKind.DEVELOP);

        assertThat(listChanges.list(scopeOf(vault), new ChangeFilter(null, null, null, null, null)).items()).isEmpty();
    }

    @Test
    void laterCommitDoesNotOverwriteIntroducingCommitMetadata() throws Exception {
        repo.commit("CHANGELOG.md", "## [Unreleased]\n### Added\n- Express Versand\n");
        syncSource.sync(shop, RefKind.DEVELOP);
        var first = items().getFirst();
        String originalCommit = first.commit();
        Instant originalOccurredAt = first.occurredAt();

        // Subsequent commit adds another entry to changelog
        repo.commit("CHANGELOG.md", "## [Unreleased]\n### Added\n- Express Versand\n- Speditionsversand\n");
        syncSource.sync(shop, RefKind.DEVELOP);

        var updatedFirst = items().stream()
                .filter(item -> item.text().equals("Express Versand"))
                .findFirst().orElseThrow();
        assertThat(updatedFirst.commit()).isEqualTo(originalCommit);
        assertThat(updatedFirst.occurredAt()).isEqualTo(originalOccurredAt);
    }

    private List<ChangeView> items() {
        return listChanges.list(scopeOf(shop), new ChangeFilter(null, null, null, null, null)).items();
    }
}
