package dev.openbrain.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import dev.openbrain.PostgresTestBase;
import dev.openbrain.catalog.application.LoadCatalog;
import dev.openbrain.catalog.application.SyncSourcesTable;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/** Needs Docker (Testcontainers); skipped without it. */
class SourceTableTest extends PostgresTestBase {

    private static final Map<String, String> ENV = Map.of(
            "OPEN_BRAIN_GITLAB_SERVICE_TOKEN", "t", "OPEN_BRAIN_WEBHOOK_SECRET", "w", "OPEN_BRAIN_AI_KEY", "k");

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    SyncSourcesTable sync;

    @Autowired
    CatalogHolder holder;

    @BeforeEach
    void cleanSourceTable() {
        // PIT runs the *IT classes in the same JVM and database; they leave rows that reference source
        // without ON DELETE CASCADE.
        jdbc.update("delete from chat_citation");
        jdbc.update("delete from chat_message_source");
        jdbc.update("delete from source_snapshot");
        jdbc.update("delete from sync_status");
        jdbc.update("delete from source");
    }

    @org.junit.jupiter.api.AfterEach
    void restoreExampleSources() {
        sync.sync(new LoadCatalog().load(Path.of("config", "open-brain.example.yaml"), ENV));
        holder.reload();
    }

    @Test
    void migrationV2CreatesSourceTable() {
        Integer applied = jdbc.queryForObject(
                "select count(*) from flyway_schema_history where version = '2' and success", Integer.class);

        assertThat(applied).isEqualTo(1);
    }

    @Test
    void syncUpsertsAndDeactivatesRemovedSources() {
        Catalog catalog = new LoadCatalog().load(Path.of("config", "open-brain.example.yaml"), ENV);

        Catalog first = sync.sync(catalog);
        Catalog second = sync.sync(catalog);
        jdbc.update("insert into source (kind, gitlab_path, display_name) values ('PROJECT', 'old/project', 'Old')");
        sync.sync(catalog);

        assertThat(second.vault().id()).isEqualTo(first.vault().id());
        assertThat(jdbc.queryForObject("select active from source where gitlab_path = 'old/project'", Boolean.class))
                .isFalse();
        assertThat(jdbc.queryForObject("select active from source where gitlab_path = 'shop/backend'", Boolean.class))
                .isTrue();
    }
}
