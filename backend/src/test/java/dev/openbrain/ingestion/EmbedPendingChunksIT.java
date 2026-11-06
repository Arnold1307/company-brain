package dev.openbrain.ingestion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.Catalog;
import dev.openbrain.ingestion.application.EmbedPendingChunks;
import dev.openbrain.platform.SecretScanner;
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
    @Autowired Catalog catalog;

    SyncTestRemote repo;

    @BeforeEach void prepare() throws Exception {
        db.update("delete from embedding_state");
        repo = new SyncTestRemote(tmp, "embedding").commit("README.md", "# Shop\n\nRetoure binnen 30 Tagen moeglich.\n\n## Zugang\nt=glpat-abcdefghij123456789012345").commit("CHANGELOG.md", "# Changelog\n\n- Start").publish("prod");
        REMOTES.put(SHOP_PATH, repo.bare);
    }

    @Test void embedsOnlyChunksWithoutEmbedding() throws Exception {
        syncSource.sync(shop, RefKind.DEVELOP);
        db.update("insert into embedding_state(singleton, active_model, active_dimensions, target_model, target_dimensions, rebuilding) values (true, ?, ?, ?, ?, false)", catalog.ai().embeddingModel(), catalog.ai().embeddingDimensions(), catalog.ai().embeddingModel(), catalog.ai().embeddingDimensions());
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
    }

    @Test void embeddingOutageLeavesFullTextUsableAndRetryable() throws Exception {
        syncSource.sync(shop, RefKind.DEVELOP);
        ai.fail();
        assertThatThrownBy(embed::run).isInstanceOf(dev.openbrain.platform.jobs.RetryLater.class);
        assertThat(db.queryForList("select text from chunk where tsv @@ plainto_tsquery('german', 'Retoure')", String.class)).isNotEmpty();
    }
}
