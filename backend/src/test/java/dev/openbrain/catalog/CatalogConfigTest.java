package dev.openbrain.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import dev.openbrain.catalog.application.port.SourceRegistry;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class CatalogConfigTest {

    private static final EnvSource ENV = () -> Map.of(
            "OPEN_BRAIN_GITLAB_SERVICE_TOKEN", "t", "OPEN_BRAIN_WEBHOOK_SECRET", "w", "OPEN_BRAIN_AI_KEY", "k");

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(CatalogConfig.class)
            .withBean(EnvSource.class, () -> ENV)
            .withBean(SourceRegistry.class, () -> new SourceRegistry() {
                @Override
                public SourceId upsert(Entry entry) {
                    return new SourceId(7);
                }

                @Override
                public void deactivateAllExcept(Collection<String> gitlabPaths) {}

                @Override
                public List<StoredSource> listActive() {
                    return List.of();
                }
            });

    @Test
    void missingConfigPathStartsEmptyCatalogHolder() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(CatalogHolder.class).current()).isEmpty();
        });
    }

    @Test
    void blankConfigPathStartsEmptyCatalogHolder() {
        runner.withPropertyValues("open-brain.config=  ").run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(CatalogHolder.class).current()).isEmpty();
        });
    }

    @Test
    void invalidConfigFilePreventsStart() {
        runner.withPropertyValues("open-brain.config=src/test/resources/catalog/no-vault.yaml")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).rootCause().hasMessageContaining("vault.project");
                });
    }

    @Test
    void validConfigProvidesSyncedCatalog() {
        runner.withPropertyValues("open-brain.config=config/open-brain.example.yaml").run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(CatalogHolder.class).require().vault().id()).isEqualTo(new SourceId(7));
        });
    }
}
