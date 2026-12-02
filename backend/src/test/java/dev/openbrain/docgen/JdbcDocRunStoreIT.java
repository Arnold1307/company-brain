package dev.openbrain.docgen;

import static org.assertj.core.api.Assertions.assertThat;

import dev.openbrain.PostgresTestBase;
import dev.openbrain.catalog.CommitSha;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.docgen.application.port.DocRunStore;
import dev.openbrain.docgen.domain.DocFile;
import dev.openbrain.docgen.domain.DocGrouping;
import dev.openbrain.docgen.domain.DocRun;
import dev.openbrain.docgen.domain.DocRunStatus;
import dev.openbrain.docgen.domain.DocTemplate;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class JdbcDocRunStoreIT extends PostgresTestBase {

    @Autowired
    private DocRunStore store;

    @Autowired
    private JdbcTemplate jdbc;

    private SourceId sourceId;
    private long userId;

    @BeforeEach
    void setUp() {
        jdbc.update("delete from doc_run_file");
        jdbc.update("delete from doc_run");
        jdbc.update("delete from doc_summary");
        jdbc.update("delete from docgen_daily_usage");
        jdbc.update("delete from app_user");
        Long uid = jdbc.queryForObject("""
                insert into app_user (email, name, role, status, created_at, updated_at)
                values ('docgen@firma.de', 'DocGen', 'USER', 'ACTIVE', now(), now())
                returning id
                """, Long.class);
        userId = Objects.requireNonNull(uid);
        Long sid = jdbc.queryForObject("select id from source where gitlab_path = 'shop/backend'", Long.class);
        sourceId = new SourceId(Objects.requireNonNull(sid));
    }

    @Test
    void persistsRunLifecycleFilesCachedSummariesAndDailyLimit() {
        Instant t0 = Instant.parse("2026-12-02T08:00:00Z");
        DocRun queued = store.createQueued(
                sourceId, "shop/backend", DocTemplate.SPEC, "VAULT", "generiert/shop-backend/", null, userId, t0);
        assertThat(queued.status()).isEqualTo(DocRunStatus.QUEUED);

        store.markRunning(queued.id());
        assertThat(store.findById(queued.id()).orElseThrow().status()).isEqualTo(DocRunStatus.RUNNING);

        CommitSha sha = new CommitSha("a".repeat(40));
        DocFile index = new DocFile(
                "spezifikation/index.md", "# Index", DocGrouping.sha256("# Index"), List.of("src/Order.java"));
        store.markDone(queued.id(), sha, 2, List.of(index), t0.plusSeconds(5));

        DocRun loaded = store.findById(queued.id()).orElseThrow();
        assertThat(loaded.status()).isEqualTo(DocRunStatus.DONE);
        assertThat(loaded.maskedSecrets()).isEqualTo(2);
        assertThat(loaded.files()).containsExactly(index);
        assertThat(store.findLatestDone(sourceId, DocTemplate.SPEC)).map(DocRun::id).contains(queued.id());
        assertThat(store.listForSources(Set.of(sourceId), null, 10)).hasSize(1);
        assertThat(store.listForSources(Set.of(), null, 10)).isEmpty();

        store.saveCachedSummary("hash-1", "gpt-test", "{\"module\":\"order\"}", t0);
        assertThat(store.findCachedSummary("hash-1", "gpt-test"))
                .isPresent()
                .get()
                .satisfies(json -> assertThat(json.replace(" ", "")).isEqualTo("{\"module\":\"order\"}"));
        assertThat(store.findCachedSummary("hash-1", "other-model")).isEmpty();

        LocalDate today = LocalDate.of(2026, 12, 2);
        assertThat(store.tryConsumeDailyFiles(today, 3, 5)).isTrue();
        assertThat(store.tryConsumeDailyFiles(today, 2, 5)).isTrue();
        assertThat(store.tryConsumeDailyFiles(today, 1, 5)).isFalse();
    }
}
