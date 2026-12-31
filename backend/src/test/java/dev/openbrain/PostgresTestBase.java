package dev.openbrain;

import dev.openbrain.catalog.EnvSource;
import java.util.Map;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

/** Base for tests that need a real PostgreSQL with pgvector. Skipped when Docker is not available. */
@SpringBootTest
// no background job workers in tests: a cached context of another test class must not claim jobs of this one
@TestPropertySource(properties = {"open-brain.config=config/open-brain.example.yaml", "open-brain.jobs.enabled=false"})
@Import(PostgresTestBase.TestEnv.class)
@Testcontainers(disabledWithoutDocker = true)
public abstract class PostgresTestBase {

    /** Supplies the secrets the example config refers to, so tests never depend on the real environment. */
    @TestConfiguration
    static class TestEnv {
        @Bean
        EnvSource envSource() {
            return () -> Map.of(
                    "OPEN_BRAIN_GITLAB_SERVICE_TOKEN", "test-token",
                    "OPEN_BRAIN_WEBHOOK_SECRET", "test-hook",
                    "OPEN_BRAIN_AI_KEY", "test-key",
                    // 32 bytes of 0x01, a test-only AES key for stored PATs
                    "OPEN_BRAIN_TOKEN_KEYS", "test-k1:AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE=");
        }
    }

    /** One container for the whole test JVM: Spring caches the context, which holds this container's URL. */
    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres"));

    static {
        if (DockerClientFactory.instance().isDockerAvailable()) {
            // Many cached Spring contexts each hold a connection pool; the default limit of 100 is exhausted.
            POSTGRES.withCommand("postgres", "-c", "max_connections=400");
            POSTGRES.start();
        }
    }
}
