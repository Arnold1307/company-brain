package dev.openbrain.ingestion;

import static dev.openbrain.identity.AccessScopeTestSupport.scopeOf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import dev.openbrain.changes.application.GetGoLiveView;
import dev.openbrain.changes.application.port.OpenLiveMergeRequests;
import dev.openbrain.catalog.RefKind;
import dev.openbrain.ingestion.application.SyncSource;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

class GetGoLiveViewIT extends SyncTestBase {
    @Autowired SyncSource syncSource;
    @Autowired GetGoLiveView getGoLive;
    @MockitoBean OpenLiveMergeRequests mergeRequests;
    SyncTestRemote repo;

    @BeforeEach
    void repositories() throws Exception {
        jdbc.update("delete from drift_finding");
        repo = new SyncTestRemote(tmp, "shop")
                .commit("README.md", "# Shop\n")
                .commit("CHANGELOG.md", "## [Unreleased]\n### Added\n- Base\n")
                .publish("prod")
                .commit("src/A.java", "class A {}\n");
        SyncTestRemote vaultRepo = new SyncTestRemote(tmp, "vault")
                .commit("fachlich/Versand.md", "# Versand\n")
                .publish("main");
        REMOTES.put(SHOP_PATH, repo.bare);
        REMOTES.put(VAULT_PATH, vaultRepo.bare);
        when(mergeRequests.hasOpen(any())).thenReturn(false);
        syncSource.sync(shop, RefKind.LIVE);
        syncSource.sync(shop, RefKind.DEVELOP);
    }

    @Test
    void viewShowsOpenMergeRequest() {
        when(mergeRequests.hasOpen(any())).thenReturn(true);

        assertThat(getGoLive.get(scopeOf(shop), shop).liveMergeRequestOpen()).isTrue();
    }

    @Test
    void mergeRequestReaderFailureIsNotFatal() {
        when(mergeRequests.hasOpen(any())).thenThrow(new IllegalStateException("temporary"));

        assertThat(getGoLive.get(scopeOf(shop), shop).liveMergeRequestOpen()).isFalse();
    }

    @Test
    void findingCountsOnlyIncludeOpenFindings() {
        finding("open-1", "OFFEN");
        finding("open-2", "OFFEN");
        finding("resolved", "BEHOBEN");
        finding("accepted", "AKZEPTIERT");
        finding("working", "IN_BEARBEITUNG");

        assertThat(getGoLive.get(scopeOf(shop), shop).findingCounts()).containsEntry("WIDERSPRUCH", 2L);
    }

    @Test
    void foreignProjectIsNotFound() {
        assertThatThrownBy(() -> getGoLive.get(scopeOf(vault), shop))
                .isInstanceOf(GetGoLiveView.ProjectNotFound.class);
    }

    @Test
    void projectsListOnlyIncludesReadableProjects() {
        assertThat(getGoLive.projects(scopeOf(vault))).isEmpty();
        assertThat(getGoLive.projects(scopeOf(shop))).extracting("path").containsExactly(SHOP_PATH);
    }

    private void finding(String fingerprint, String status) {
        jdbc.update("""
                insert into drift_finding(type, source_ids, fingerprint, origin, title, text, status)
                values ('WIDERSPRUCH', array[?]::bigint[], ?, 'NEU', 'Titel', 'Text', ?)
                """, shop.value(), fingerprint, status);
    }

    @Test
    void readmeFreshnessIsReported() {
        assertThat(getGoLive.get(scopeOf(shop), shop).readmeFreshness()).isNotNull();
    }
}
