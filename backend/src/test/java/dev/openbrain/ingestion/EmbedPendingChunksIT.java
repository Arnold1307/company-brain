package dev.openbrain.ingestion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.openbrain.catalog.AiSettings;
import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.CatalogHolder;
import dev.openbrain.ingestion.application.EmbedPendingChunks;
import dev.openbrain.testsupport.FakeAi;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;

@Import(EmbedPendingChunksIT.Config.class)
class EmbedPendingChunksIT extends SyncTestBase {
    @TestConfiguration static class Config {
        @Bean @Primary FakeAi fakeAi() { return new FakeAi(); }
    }
    @Autowired EmbedPendingChunks embed;
    @Autowired FakeAi ai;
    @Autowired org.springframework.jdbc.core.JdbcTemplate db;
    @Autowired dev.openbrain.ingestion.application.SyncSource syncSource;
    @Autowired CatalogHolder catalogHolder;

    SyncTestRemote repo;

    @BeforeEach void prepare() throws Exception {
        ai.reset();
        db.update("delete from embedding_state");
        repo = new SyncTestRemote(tmp, "embedding").commit("README.md", "# Shop\n\nRetoure binnen 30 Tagen moeglich.\n\n## Zugang\nt=glpat-abcdefghij123456789012345").commit("CHANGELOG.md", "# Changelog\n\n- Start").publish("prod");
        REMOTES.put(SHOP_PATH, repo.bare);
    }

    @Test void embedsOnlyChunksWithoutEmbedding() throws Exception {
        syncSource.sync(shop, RefKind.DEVELOP);
        AiSettings aiSettings = catalogHolder.require().ai();
        db.update("insert into embedding_state(singleton, active_model, active_dimensions, target_model, target_dimensions, rebuilding) values (true, ?, ?, ?, ?, false)", aiSettings.embeddingModel(), aiSettings.embeddingDimensions(), aiSettings.embeddingModel(), aiSettings.embeddingDimensions());
        db.update("update chunk set embedding = '[0.2,0.3]' where id = (select min(c.id) from chunk c join document d on d.id = c.document_id join source_snapshot s on s.id = d.snapshot_id where s.status = 'ACTIVE')");
        int pending = java.util.Objects.requireNonNull(db.queryForObject("select count(*) from chunk c join document d on d.id = c.document_id join source_snapshot s on s.id = d.snapshot_id where s.status = 'ACTIVE' and c.embedding is null", Integer.class));
        embed.run();
        assertThat(ai.embeddedTexts()).hasSize(pending);
    }

    @Test void secretsAreMaskedBeforeEmbeddingAndPersistence() throws Exception {
        syncSource.sync(shop, RefKind.DEVELOP);
        embed.run();
        assertThat(ai.embeddedTexts()).noneMatch(t -> t.contains("glpat-"));
        assertThat(db.queryForList("select text from chunk", String.class)).noneMatch(t -> t.contains("glpat-"));
        assertThat(embed.notes()).anyMatch(n -> n.message().contains("Secret"));
    }

    @Test void embeddingOutageLeavesFullTextUsableAndRetryable() throws Exception {
        syncSource.sync(shop, RefKind.DEVELOP);
        ai.fail();
        assertThatThrownBy(() -> embed.run()).isInstanceOf(dev.openbrain.platform.jobs.RetryLater.class);
        assertThat(db.queryForList("select text from chunk where tsv @@ plainto_tsquery('german', 'Retoure')", String.class)).isNotEmpty();
        assertThat(embed.notes()).anyMatch(n -> n.message().contains("KI nicht erreichbar"));
    }

    @Test void changedDimensionReindexesAndKeepsOldUsable() throws Exception {
        syncSource.sync(shop, RefKind.DEVELOP);
        AiSettings current = catalogHolder.require().ai();
        AiSettings resized = withDimensions(current, 768);
        embed.run(current);
        assertThat(activeDimensions()).isEqualTo(current.embeddingDimensions());

        ai.dimensions(768);
        writer.beginEmbeddingReindex(resized.embeddingModel(), resized.embeddingDimensions());
        // until the shadow build completes, the old embeddings keep serving search
        assertThat(db.queryForList("select text from chunk where tsv @@ plainto_tsquery('german', 'Retoure')", String.class)).isNotEmpty();
        assertThat(activeChunksWithDimensions(current.embeddingDimensions())).isPositive();

        embed.run(resized);
        assertThat(activeDimensions()).isEqualTo(768);
        assertThat(activeChunksWithDimensions(768)).isPositive();
        assertThat(db.queryForObject(
                "select count(*) from chunk c join document d on d.id = c.document_id join source_snapshot s on s.id = d.snapshot_id"
                        + " where s.status = 'ACTIVE' and vector_dims(c.embedding) <> 768", Integer.class)).isZero();
    }

    @Test void reuseTakesOnlyEmbeddingsOfTheConfiguredModelAndDimension() throws Exception {
        syncSource.sync(shop, RefKind.DEVELOP);
        embed.run();
        // the stored embeddings now claim another model: an unchanged section must not copy them
        db.update("update chunk set embedding_model = 'other-model'");
        repo.commit("CHANGELOG.md", "# Changelog\n\n- Neu");
        syncSource.sync(shop, RefKind.DEVELOP);
        assertThat(db.queryForObject(
                "select count(*) from chunk c join document d on d.id = c.document_id join source_snapshot s on s.id = d.snapshot_id"
                        + " where s.status = 'ACTIVE' and c.embedding_model = 'other-model'", Integer.class)).isZero();
        assertThat(db.queryForObject(
                "select count(*) from chunk c join document d on d.id = c.document_id join source_snapshot s on s.id = d.snapshot_id"
                        + " where s.status = 'ACTIVE' and c.embedding is null", Integer.class)).isPositive();
    }

    private int activeDimensions() {
        return java.util.Objects.requireNonNull(
                db.queryForObject("select active_dimensions from embedding_state where singleton = true", Integer.class));
    }

    private int activeChunksWithDimensions(int dimensions) {
        return java.util.Objects.requireNonNull(db.queryForObject(
                "select count(*) from chunk c join document d on d.id = c.document_id join source_snapshot s on s.id = d.snapshot_id"
                        + " where s.status = 'ACTIVE' and vector_dims(c.embedding) = ?", Integer.class, dimensions));
    }

    private static AiSettings withDimensions(AiSettings base, int dimensions) {
        return new AiSettings(base.baseUrl(), base.apiKey(), base.chatModel(), base.embeddingModel(), dimensions,
                base.dailyDriftCheckLimit(), base.chatTimeout(), base.embeddingTimeout());
    }
}
