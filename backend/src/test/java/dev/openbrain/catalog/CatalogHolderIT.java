package dev.openbrain.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.openbrain.OpenBrainApplication;
import dev.openbrain.settings.Setting;
import dev.openbrain.settings.application.SettingsService;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

@SpringBootTest(classes = OpenBrainApplication.class)
@TestPropertySource(properties = {"open-brain.config=", "open-brain.jobs.enabled=false"})
@Import(CatalogHolderIT.EmptyEnv.class)
@Testcontainers(disabledWithoutDocker = true)
class CatalogHolderIT {

    @TestConfiguration
    static class EmptyEnv {
        @Bean
        EnvSource envSource() {
            return () -> Map.of("OPEN_BRAIN_TOKEN_KEYS", "test-k1:AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE=");
        }
    }

    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres"));

    static {
        if (DockerClientFactory.instance().isDockerAvailable()) {
            POSTGRES.start();
        }
    }

    @Autowired
    CatalogHolder holder;

    @Autowired
    SettingsService settings;

    @Autowired
    dev.openbrain.catalog.application.port.SourceRegistry sources;

    @Test
    void startsEmptyAndRebuildsWithoutRestartWhenSettingsAndVaultAppear() {
        assertThat(holder.current()).isEmpty();
        assertThatThrownBy(holder::require).isInstanceOf(SetupRequiredException.class);

        sources.upsert(new dev.openbrain.catalog.application.port.SourceRegistry.Entry(
                SourceKind.VAULT, "team/vault", "Team Vault", Map.of()));
        settings.save(Map.of(
                Setting.GITLAB_PAT, "glpat-runtime",
                Setting.AI_BASE_URL, "https://llm.example/v1",
                Setting.AI_API_KEY, "sk-runtime",
                Setting.AI_CHAT_MODEL, "m1",
                Setting.AI_EMBEDDING_MODEL, "e1"));

        assertThat(holder.require().ai().chatModel()).isEqualTo("m1");

        settings.save(Map.of(Setting.AI_CHAT_MODEL, "m2"));
        assertThat(holder.require().ai().chatModel()).isEqualTo("m2");
    }
}
