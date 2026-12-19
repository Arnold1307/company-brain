package dev.openbrain.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.openbrain.catalog.application.SaveSources;
import dev.openbrain.catalog.application.SaveSources.ProjectInput;
import dev.openbrain.catalog.application.SaveSources.VaultInput;
import dev.openbrain.catalog.application.port.SourceRegistry;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class SaveSourcesTest {

    private static final class FakeSourceRegistry implements SourceRegistry {
        private final Map<String, StoredSource> active = new LinkedHashMap<>();
        private long seq = 1;

        @Override
        public SourceId upsert(Entry entry) {
            StoredSource existing = active.get(entry.gitlabPath());
            SourceId id = existing == null ? new SourceId(seq++) : existing.id();
            active.put(
                    entry.gitlabPath(),
                    new StoredSource(id, entry.kind(), entry.gitlabPath(), entry.displayName(), entry.config()));
            return id;
        }

        @Override
        public void deactivateAllExcept(Collection<String> gitlabPaths) {
            active.keySet().retainAll(gitlabPaths);
        }

        @Override
        public List<StoredSource> listActive() {
            return new ArrayList<>(active.values());
        }
    }

    @Test
    void rejectsMissingVault() {
        FakeSourceRegistry registry = new FakeSourceRegistry();
        CatalogHolder holder = new CatalogHolder(Optional::empty, e -> {});
        SaveSources saveSources = new SaveSources(registry, holder);

        assertThatThrownBy(() -> saveSources.save(null, List.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Wissensbasis");
    }

    @Test
    void rejectsProjectWhereLiveBranchEqualsDevelopBranch() {
        FakeSourceRegistry registry = new FakeSourceRegistry();
        CatalogHolder holder = new CatalogHolder(Optional::empty, e -> {});
        SaveSources saveSources = new SaveSources(registry, holder);

        assertThatThrownBy(() -> saveSources.save(
                        new VaultInput("company/wissen", "main"),
                        List.of(new ProjectInput("company/shop", "Shop", "main", "main", null, null, null))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("verschieden");
    }

    @Test
    void savesVaultAndProjectsDeactivatesOthersAndReloadsCatalog() {
        FakeSourceRegistry registry = new FakeSourceRegistry();
        registry.upsert(new SourceRegistry.Entry(SourceKind.PROJECT, "old/legacy", "Legacy", Map.of()));
        AtomicInteger reloads = new AtomicInteger();
        CatalogHolder holder = new CatalogHolder(Optional::empty, e -> {});

        SaveSources saveSources = new SaveSources(
                registry,
                new CatalogHolder(
                        () -> {
                            reloads.incrementAndGet();
                            return Optional.empty();
                        },
                        e -> {}));

        saveSources.save(
                new VaultInput("company/wissen", null),
                List.of(new ProjectInput("company/shop", "Shop", "develop", "prod", null, null, null)));

        List<StoredSource> active = registry.listActive();
        assertThat(active).hasSize(2);
        assertThat(active.get(0).kind()).isEqualTo(SourceKind.VAULT);
        assertThat(active.get(0).gitlabPath()).isEqualTo("company/wissen");
        assertThat(active.get(0).config().get("mainBranch")).isEqualTo("main");
        assertThat(active.get(1).kind()).isEqualTo(SourceKind.PROJECT);
        assertThat(active.get(1).gitlabPath()).isEqualTo("company/shop");
        assertThat(active.get(1).config().get("developBranch")).isEqualTo("develop");
        assertThat(active.get(1).config().get("liveBranch")).isEqualTo("prod");
        assertThat(reloads.get()).isEqualTo(1);
    }

    @Test
    void persistsCleanedCodePathsOnProjects() {
        FakeSourceRegistry registry = new FakeSourceRegistry();
        AtomicInteger reloads = new AtomicInteger();
        SaveSources saveSources = new SaveSources(
                registry,
                new CatalogHolder(
                        () -> {
                            reloads.incrementAndGet();
                            return Optional.empty();
                        },
                        e -> {}));

        saveSources.save(
                new VaultInput("company/wissen", "main"),
                List.of(
                        new ProjectInput(
                                "company/shop",
                                "Shop",
                                "main",
                                "prod",
                                null,
                                null,
                                null,
                                List.of(" src/** ", "", "lib/**")),
                        new ProjectInput("company/empty", "Empty", "main", "prod", null, null, null)));

        List<StoredSource> active = registry.listActive();
        assertThat(active).hasSize(3);
        assertThat(active.get(1).config().get("codePaths")).isEqualTo(List.of("src/**", "lib/**"));
        assertThat(active.get(2).config().get("codePaths")).isEqualTo(List.of());
    }

    @Test
    void preservesOwnerDefaultsWhenSourceIsSavedWithoutOwnerFields() {
        FakeSourceRegistry registry = new FakeSourceRegistry();
        SaveSources saveSources = new SaveSources(registry, new CatalogHolder(Optional::empty, e -> {}));

        saveSources.save(
                new VaultInput("company/wissen", "main", List.of("demo-admin")),
                List.of(new ProjectInput(
                        "company/shop", "Shop", "develop", "prod", null, null, null, null, List.of("demo-admin"))));
        saveSources.save(
                new VaultInput("company/wissen", "main"),
                List.of(new ProjectInput("company/shop", "Shop", "develop", "prod", null, null, null)));

        assertThat(registry.listActive().get(0).config().get("defaultOwners")).isEqualTo(List.of("demo-admin"));
        assertThat(registry.listActive().get(1).config().get("owners")).isEqualTo(List.of("demo-admin"));
    }
}
