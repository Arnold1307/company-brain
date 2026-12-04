package dev.openbrain.ingestion;

import dev.openbrain.PostgresTestBase;
import dev.openbrain.catalog.CatalogHolder;
import dev.openbrain.catalog.CommitSha;
import dev.openbrain.catalog.EnvSource;
import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.catalog.application.LoadCatalog;
import dev.openbrain.catalog.application.SyncSourcesTable;
import dev.openbrain.ingestion.adapter.in.SyncJobHandler;
import dev.openbrain.ingestion.adapter.out.GitCliReader;
import dev.openbrain.ingestion.application.SyncJob;
import dev.openbrain.ingestion.application.port.GitRepositoryReader;
import dev.openbrain.knowledge.KnowledgeWriter;
import dev.openbrain.platform.GitProcess;
import dev.openbrain.platform.StatusContributor;
import dev.openbrain.platform.StatusNote;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * Sync tests against real git repositories on disk that stand in for GitLab (project path to bare repository), a real
 * PostgreSQL and the real job handler. The example configuration has the vault {@code wissen/company-vault} and the
 * project {@code shop/backend} (develop branch {@code main}, live branch {@code prod}).
 */
@Import(SyncTestBase.Config.class)
abstract class SyncTestBase extends PostgresTestBase {

    static final String SHOP_PATH = "shop/backend";
    static final String VAULT_PATH = "wissen/company-vault";

    static final Map<String, Path> REMOTES = new ConcurrentHashMap<>();
    static final Path DATA = dataDir();

    private static Path dataDir() {
        try {
            return Files.createTempDirectory("open-brain-sync-it");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @TestConfiguration
    static class Config {
        @Bean
        @Primary
        GitRepositoryReader fileRemoteReader() {
            return new GitCliReader(
                    DATA,
                    new GitProcess(),
                    ref -> {
                        Path bare = REMOTES.get(ref.project());
                        if (bare == null) {
                            throw new IllegalStateException("no test remote for " + ref.project());
                        }
                        return bare.toUri().toString();
                    },
                    Optional.empty());
        }

        /** A later module's contribution to the status page: one note about the vault, one without a source. */
        @Bean
        StatusContributor testContributor(JdbcTemplate jdbc) {
            return () -> List.of(
                    new StatusNote(null, "Suche", "Index aktuell"),
                    new StatusNote(
                            new SourceId(java.util.Objects.requireNonNull(jdbc.queryForObject(
                                    "select id from source where gitlab_path = ?", Long.class, VAULT_PATH))),
                            "Embeddings",
                            "3 Abschnitte offen"));
        }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired KnowledgeWriter writer;
    @Autowired SyncJobHandler handler;
    @Autowired JsonMapper json;
    @Autowired SyncSourcesTable syncSourcesTable;
    @Autowired CatalogHolder catalogHolder;
    @Autowired EnvSource envSource;
    @Value("${open-brain.config:}") String configPath;

    @TempDir Path tmp;
    SourceId shop;
    SourceId vault;

    @BeforeEach
    void cleanState() throws Exception {
        jdbc.update("delete from change_entry");
        jdbc.update("delete from job");
        jdbc.update("delete from sync_status");
        jdbc.update("delete from source_snapshot");
        REMOTES.clear();
        try (Stream<Path> files = Files.walk(DATA)) {
            for (Path p : files.sorted(Comparator.reverseOrder()).toList()) {
                if (!p.equals(DATA)) {
                    p.toFile().setWritable(true);
                    Files.delete(p);
                }
            }
        }
        if (!configPath.isBlank()) {
            syncSourcesTable.sync(new LoadCatalog().load(Path.of(configPath), envSource.variables()));
            catalogHolder.reload();
        }
        shop = sourceId(SHOP_PATH);
        vault = sourceId(VAULT_PATH);
    }

    SourceId sourceId(String gitlabPath) {
        Long id = jdbc.queryForObject("select id from source where gitlab_path = ?", Long.class, gitlabPath);
        return new SourceId(java.util.Objects.requireNonNull(id));
    }

    Optional<CommitSha> activeCommit(SourceId source, RefKind ref) {
        return jdbc.queryForList(
                        "select commit_sha from source_snapshot where source_id = ? and ref = ? and status = 'ACTIVE'",
                        String.class, source.value(), ref.name())
                .stream()
                .findFirst()
                .map(value -> new CommitSha(java.util.Objects.requireNonNull(value)));
    }

    List<RefKind> activeRefs(SourceId source) {
        return jdbc.queryForList(
                        "select ref from source_snapshot where source_id = ? and status = 'ACTIVE'",
                        String.class, source.value())
                .stream()
                .map(value -> RefKind.valueOf(java.util.Objects.requireNonNull(value)))
                .toList();
    }

    List<String> queued(String type) {
        return jdbc.queryForList(
                        "select idempotency_key from job where type = ? and status = 'QUEUED' order by id", String.class, type)
                .stream()
                .map(java.util.Objects::requireNonNull)
                .toList();
    }

    /** Runs the queued sync jobs through the real handler, as the worker would. */
    void drain() throws Exception {
        for (Map<String, Object> row : jdbc.queryForList(
                "select id, payload::text as payload from job where type = 'sync' and status = 'QUEUED' order by id")) {
            handler.handle(json.readValue((String) row.get("payload"), SyncJob.class));
            jdbc.update("update job set status = 'DONE' where id = ?", row.get("id"));
        }
    }
}
