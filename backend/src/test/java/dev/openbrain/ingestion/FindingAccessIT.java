package dev.openbrain.ingestion;

import static dev.openbrain.identity.AccessScopeTestSupport.scopeOf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.drift.application.ChangeFindingStatus;
import dev.openbrain.drift.application.FindingFilter;
import dev.openbrain.drift.application.FindingPage;
import dev.openbrain.drift.application.ListFindings;
import dev.openbrain.drift.application.NewFinding;
import dev.openbrain.drift.application.UpsertFinding;
import dev.openbrain.drift.domain.Evidence;
import dev.openbrain.drift.domain.Quote;
import dev.openbrain.drift.domain.SearchedArea;
import dev.openbrain.drift.domain.FindingOrigin;
import dev.openbrain.drift.domain.FindingStatus;
import dev.openbrain.drift.domain.FindingType;
import dev.openbrain.drift.domain.Fingerprint;
import dev.openbrain.identity.CurrentUser;
import dev.openbrain.identity.Role;
import dev.openbrain.identity.UserId;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.jspecify.annotations.Nullable;

class FindingAccessIT extends SyncTestBase {

    private static final CurrentUser USER = new CurrentUser(new UserId(1), "mara@example.test", "Mara", Role.USER);

    @Autowired UpsertFinding upsert;
    @Autowired ListFindings list;
    @Autowired ChangeFindingStatus changeStatus;

    @BeforeEach
    void clearFindings() {
        jdbc.update("delete from drift_finding");
        jdbc.update("""
                insert into app_user(id, email, name, role, status, created_at, updated_at)
                values (1, 'mara@example.test', 'Mara', 'USER', 'ACTIVE', now(), now())
                on conflict (id) do nothing
                """);
    }

    @Test
    void findingHiddenUnlessAllSourcesReadable() {
        upsert.upsert(finding(Set.of(shop, vault), "cross-source"), USER);

        assertThat(list.list(scopeOf(vault), emptyFilter()).items()).isEmpty();
        assertThat(list.list(scopeOf(shop, vault), emptyFilter()).items()).hasSize(1);
    }

    @Test
    void findingByIdIsReadableOnlyWithAllSources() {
        var id = upsert.upsert(finding(Set.of(shop, vault), "cross-source-by-id"), USER);

        assertThat(list.findById(scopeOf(vault), id.value())).isEmpty();
        assertThat(list.findById(scopeOf(shop, vault), id.value())).isPresent()
                .get().satisfies(view -> assertThat(view.title()).isEqualTo("Konflikt"));
    }

    @Test
    void hiddenFindingPatchIsNotFound() {
        var id = upsert.upsert(finding(Set.of(shop, vault), "cross-source"), USER);

        assertThatThrownBy(() -> changeStatus.change(id, scopeOf(vault), USER, FindingStatus.IN_BEARBEITUNG, null))
                .isInstanceOf(ChangeFindingStatus.FindingNotFound.class);
    }

    @Test
    void notLiveFindingsComeFirst() {
        long liveChange = changeEntry(shop, "LIVE", "live-key");
        long notLiveChange = changeEntry(shop, "NOT_LIVE", "not-live-key");
        upsert.upsert(finding(Set.of(shop), "live", liveChange), USER);
        upsert.upsert(finding(Set.of(shop), "not-live", notLiveChange), USER);

        FindingPage page = list.list(scopeOf(shop), emptyFilter());

        assertThat(page.items()).extracting(item -> item.stage()).containsExactly("NOT_LIVE", "LIVE");
    }

    @Test
    void ownerFilterDoesNotExpandReadableSourceScope() {
        var id = upsert.upsert(finding(Set.of(shop, vault), "owned-cross-source"), USER);
        jdbc.update("delete from finding_owner where finding_id = ?", id.value());
        jdbc.update("insert into finding_owner(finding_id, owner) values (?, ?)", id.value(), "mweber");

        FindingFilter mine = new FindingFilter(null, null, null, "mweber");
        assertThat(list.list(scopeOf(shop), mine).items()).isEmpty();
        assertThat(list.list(scopeOf(shop, vault), mine).items()).singleElement()
                .satisfies(view -> assertThat(view.owners()).containsExactly("mweber"));
    }

    @Test
    void pathFilterFindsFindingsThatQuoteOrSearchedTheFile() {
        var quoted = upsert.upsert(new NewFinding(FindingType.WIDERSPRUCH, Set.of(shop, vault), new Fingerprint("by-quote"),
                FindingOrigin.NEU, "Konflikt", "Text", List.<Evidence>of(
                        new Quote(vault, "fachlich/retoure.md", RefKind.MAIN, "a".repeat(40), "Frist 14 Tage")),
                null), USER);
        var searched = upsert.upsert(new NewFinding(FindingType.FACHLICH_FEHLT, Set.of(shop, vault), new Fingerprint("by-search"),
                FindingOrigin.NEU, "Lücke", "Text", List.<Evidence>of(
                        new SearchedArea(vault, List.of("fachlich/retoure.md", "fachlich/versand.md"), List.of())),
                null), USER);
        upsert.upsert(finding(Set.of(shop, vault), "other-file"), USER);

        FindingFilter byFile = new FindingFilter(null, null, null, null, "fachlich/retoure.md");
        assertThat(list.list(scopeOf(shop, vault), byFile).items())
                .extracting(item -> item.id().value())
                .containsExactlyInAnyOrder(quoted.value(), searched.value());
        assertThat(list.list(scopeOf(shop, vault), new FindingFilter(null, null, null, null, "fachlich/versand.md")).items())
                .extracting(item -> item.id().value())
                .containsExactly(searched.value());
        assertThat(list.list(scopeOf(vault), byFile).items()).isEmpty();
    }

    @Test
    void upsertReopensBehobenFinding() {
        var id = upsert.upsert(finding(Set.of(shop), "drift-flapping"), USER);
        changeStatus.change(id, scopeOf(shop), USER, FindingStatus.BEHOBEN, "fixed");

        var findingView = list.findById(scopeOf(shop), id.value()).orElseThrow();
        assertThat(findingView.status()).isEqualTo(FindingStatus.BEHOBEN);

        var reUpsertedId = upsert.upsert(finding(Set.of(shop), "drift-flapping"), USER);
        assertThat(reUpsertedId).isEqualTo(id);

        var reopenedView = list.findById(scopeOf(shop), id.value()).orElseThrow();
        assertThat(reopenedView.status()).isEqualTo(FindingStatus.OFFEN);
        assertThat(reopenedView.history()).extracting(h -> h.to()).contains(FindingStatus.BEHOBEN, FindingStatus.OFFEN);
        assertThat(reopenedView.history().getLast().reason()).isEqualTo("Wieder aufgetreten");
    }

    @Test
    void upsertPreservesAkzeptiertFinding() {
        var id = upsert.upsert(finding(Set.of(shop), "drift-accepted"), USER);
        changeStatus.change(id, scopeOf(shop), USER, FindingStatus.AKZEPTIERT, "wont-fix");

        var findingView = list.findById(scopeOf(shop), id.value()).orElseThrow();
        assertThat(findingView.status()).isEqualTo(FindingStatus.AKZEPTIERT);

        var reUpsertedId = upsert.upsert(finding(Set.of(shop), "drift-accepted"), USER);
        assertThat(reUpsertedId).isEqualTo(id);

        var stillAcceptedView = list.findById(scopeOf(shop), id.value()).orElseThrow();
        assertThat(stillAcceptedView.status()).isEqualTo(FindingStatus.AKZEPTIERT);
    }

    @Test
    void sameStatusPatchIsNoOpAndDoesNotThrow() {
        var id = upsert.upsert(finding(Set.of(shop), "drift-same-status"), USER);
        changeStatus.change(id, scopeOf(shop), USER, FindingStatus.OFFEN, null);

        var findingView = list.findById(scopeOf(shop), id.value()).orElseThrow();
        assertThat(findingView.status()).isEqualTo(FindingStatus.OFFEN);
    }

    @Test
    void patchRejectsTransitionFromAkzeptiert() {
        var id = upsert.upsert(finding(Set.of(shop), "drift-terminal"), USER);
        changeStatus.change(id, scopeOf(shop), USER, FindingStatus.AKZEPTIERT, "akzeptiert");

        assertThatThrownBy(() -> changeStatus.change(id, scopeOf(shop), USER, FindingStatus.IN_BEARBEITUNG, null))
                .isInstanceOf(dev.openbrain.drift.domain.DriftFinding.InvalidTransition.class);
    }

    private NewFinding finding(Set<SourceId> sources, String key) {
        return finding(sources, key, null);
    }

    private NewFinding finding(Set<SourceId> sources, String key, @Nullable Long changeId) {
        return new NewFinding(FindingType.WIDERSPRUCH, sources, new Fingerprint(key), FindingOrigin.NEU,
                "Konflikt", "Befundbeschreibung", List.<Evidence>of(), changeId);
    }

    private long changeEntry(SourceId source, String stage, String key) {
        return java.util.Objects.requireNonNull(jdbc.queryForObject("""
                insert into change_entry(source_id, kind, normalized_key, occurred_at, author, commit_sha, path, text, stage, live_since)
                values (?, 'CHANGELOG', ?, ?, 'Mara', 'abc123', 'CHANGELOG.md', ?, ?, case when ? = 'LIVE' then now() else null end)
                returning id
                """, Long.class, source.value(), key, java.sql.Timestamp.from(Instant.now()), key, stage, stage));
    }

    private static FindingFilter emptyFilter() {
        return new FindingFilter(null, null, null);
    }
}
