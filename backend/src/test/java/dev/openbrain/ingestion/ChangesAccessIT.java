package dev.openbrain.ingestion;

import static dev.openbrain.identity.AccessScopeTestSupport.scopeOf;
import static org.assertj.core.api.Assertions.assertThat;

import dev.openbrain.catalog.RefKind;
import dev.openbrain.changes.application.ChangeFilter;
import dev.openbrain.changes.application.ListChanges;
import dev.openbrain.ingestion.application.SyncSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class ChangesAccessIT extends SyncTestBase {

    @Autowired SyncSource syncSource;
    @Autowired ListChanges listChanges;
    SyncTestRemote repo;

    @BeforeEach
    void repositories() throws Exception {
        repo = new SyncTestRemote(tmp, "shop")
                .commit("README.md", "# Shop\n")
                .commit("CHANGELOG.md", "## [Unreleased]\n### Added\n- Confidential feature\n")
                .publish("prod");
        SyncTestRemote vaultRepo = new SyncTestRemote(tmp, "vault")
                .commit("fachlich/Versand.md", "# Versand\n")
                .publish("main");
        REMOTES.put(SHOP_PATH, repo.bare);
        REMOTES.put(VAULT_PATH, vaultRepo.bare);
    }

    @Test
    void unreadableProjectChangesAreNotReturned() {
        syncSource.sync(shop, RefKind.DEVELOP);

        assertThat(listChanges.list(scopeOf(vault), new ChangeFilter(null, null, null, null, null)).items()).isEmpty();
        assertThat(listChanges.list(scopeOf(shop), new ChangeFilter(null, null, null, null, null)).items()).isNotEmpty();
    }
}
