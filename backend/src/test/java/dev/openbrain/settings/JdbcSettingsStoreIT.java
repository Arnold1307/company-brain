package dev.openbrain.settings;

import static org.assertj.core.api.Assertions.assertThat;

import dev.openbrain.PostgresTestBase;
import dev.openbrain.settings.application.port.SettingsStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

@Testcontainers(disabledWithoutDocker = true)
class JdbcSettingsStoreIT extends PostgresTestBase {

    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres"));

    static {
        if (DockerClientFactory.instance().isDockerAvailable()) {
            POSTGRES.start();
        }
    }

    @Autowired
    SettingsStore store;

    @Autowired
    JdbcClient jdbc;

    @BeforeEach
    void clearSettings() {
        jdbc.sql("delete from app_setting").update();
    }

    @Test
    void encryptsSecretsAtRestAndRoundTripsPlainValue() {
        store.upsert(Setting.GITLAB_PAT, "glpat-x");

        StoredRow row = jdbc.sql("select value, encrypted from app_setting where key = 'GITLAB_PAT'")
                .query(StoredRow.class)
                .single();
        assertThat(row.encrypted()).isTrue();
        assertThat(row.value()).doesNotContain("glpat-x");

        assertThat(store.loadAll()).containsEntry(Setting.GITLAB_PAT, "glpat-x");
    }

    @Test
    void storesNonSecretsInPlaintextAndUpdatesIdempotently() {
        store.upsert(Setting.AI_BASE_URL, "https://llm-1.example/v1");
        store.upsert(Setting.AI_BASE_URL, "https://llm-2.example/v1");

        StoredRow row = jdbc.sql("select value, encrypted from app_setting where key = 'AI_BASE_URL'")
                .query(StoredRow.class)
                .single();
        assertThat(row.encrypted()).isFalse();
        assertThat(row.value()).isEqualTo("https://llm-2.example/v1");

        assertThat(store.loadAll()).containsEntry(Setting.AI_BASE_URL, "https://llm-2.example/v1");
    }

    private record StoredRow(String value, boolean encrypted) {}
}
