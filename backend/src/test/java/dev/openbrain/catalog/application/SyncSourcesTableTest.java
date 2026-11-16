package dev.openbrain.catalog.application;

import static org.assertj.core.api.Assertions.assertThat;

import dev.openbrain.catalog.Catalog;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.catalog.SourceRef;
import dev.openbrain.catalog.application.port.SourceRegistry;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class SyncSourcesTableTest {

    private static final Map<String, String> ENV = Map.of(
            "OPEN_BRAIN_GITLAB_SERVICE_TOKEN", "t", "OPEN_BRAIN_WEBHOOK_SECRET", "w", "OPEN_BRAIN_AI_KEY", "k");

    static class FakeRegistry implements SourceRegistry {
        final Map<String, SourceId> ids = new LinkedHashMap<>();
        final List<Set<String>> deactivatedExcept = new ArrayList<>();

        @Override
        public SourceId upsert(Entry entry) {
            return ids.computeIfAbsent(entry.gitlabPath(), p -> new SourceId(ids.size() + 1L));
        }

        @Override
        public void deactivateAllExcept(Collection<String> gitlabPaths) {
            deactivatedExcept.add(Set.copyOf(gitlabPaths));
        }

        @Override
        public List<dev.openbrain.catalog.StoredSource> listActive() {
            return List.of();
        }
    }

    private static Catalog example() {
        return new LoadCatalog().load(Path.of("config", "open-brain.example.yaml"), ENV);
    }

    @Test
    void upsertsVaultAndProjectsAndReturnsCatalogWithIds() {
        FakeRegistry registry = new FakeRegistry();

        Catalog synced = new SyncSourcesTable(registry).sync(example());

        assertThat(registry.ids).containsKeys("wissen/company-vault", "shop/backend");
        assertThat(synced.vault().id()).isEqualTo(registry.ids.get("wissen/company-vault"));
        assertThat(synced.byGitlabPath("shop/backend")).map(SourceRef::id).contains(registry.ids.get("shop/backend"));
    }

    @Test
    void deactivatesEverythingNotInConfig() {
        FakeRegistry registry = new FakeRegistry();

        new SyncSourcesTable(registry).sync(example());

        assertThat(registry.deactivatedExcept).containsExactly(Set.of("wissen/company-vault", "shop/backend"));
    }
}
