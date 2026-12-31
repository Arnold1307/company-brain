package dev.openbrain.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static dev.openbrain.identity.AccessScopeTestSupport.scopeOf;

import dev.openbrain.PostgresTestBase;
import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.identity.AccessScope;
import dev.openbrain.knowledge.application.SearchKnowledge;
import dev.openbrain.knowledge.application.SearchQuery;
import dev.openbrain.knowledge.application.SearchHit;
import dev.openbrain.ingestion.application.EmbedPendingChunks;
import dev.openbrain.testsupport.FakeAi;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;

@Import(SearchKnowledgeIT.Config.class)
class SearchKnowledgeIT extends PostgresTestBase {
    @TestConfiguration
    static class Config {
        @Bean @Primary FakeAi fakeAi() { return new FakeAi(); }
    }

    @Autowired KnowledgeWriter writer;
    @Autowired SearchKnowledge search;
    @Autowired EmbedPendingChunks embed;
    @Autowired FakeAi ai;
    @Autowired JdbcTemplate jdbc;

    private SourceId shop;
    private SourceId vault;

    @BeforeEach void clean() {
        jdbc.update("delete from source_snapshot");
        jdbc.update("delete from embedding_state");
        shop = KnowledgeTestData.sourceId(jdbc, "shop/backend");
        vault = KnowledgeTestData.sourceId(jdbc, "wissen/company-vault");
        ai.recover();
    }

    @Test void foreignSourceNeverReturned() {
        add(shop, RefKind.LIVE, "README.md", "Retourenfrist beträgt 30 Tage");
        assertThat(query(scopeOf(vault), "Retourenfrist")).isEmpty();
    }

    @Test void vaultSearchesMainOnly() {
        add(vault, RefKind.MAIN, "fachlich/Retoure.md", "Retoure im Vault");
        add(vault, RefKind.DEVELOP, "fachlich/Entwurf.md", "Retoure nur im Entwurf");
        assertThat(query(scopeOf(vault), "Retoure")).extracting(SearchHit::ref).doesNotContain(RefKind.DEVELOP);
    }

    @Test void projectPrefersLiveAndMarksDevelopDifference() {
        add(shop, RefKind.LIVE, "CHANGELOG.md", "Retourenfrist 14 Tage");
        add(shop, RefKind.DEVELOP, "CHANGELOG.md", "Retourenfrist 30 Tage");
        List<SearchHit> hits = query(scopeOf(shop), "Retourenfrist");
        assertThat(hits).anyMatch(x -> x.ref() == RefKind.LIVE && !x.notLive());
        assertThat(hits).anyMatch(x -> x.ref() == RefKind.DEVELOP && x.notLive());
    }

    @Test void identicalDevelopChunkIsNotDuplicated() {
        add(shop, RefKind.LIVE, "README.md", "Retouren sind moeglich");
        add(shop, RefKind.DEVELOP, "README.md", "Retouren sind moeglich");
        assertThat(query(scopeOf(shop), "Retouren")).hasSize(1);
    }

    @Test void findsGermanInflection() {
        add(vault, RefKind.MAIN, "fachlich/Retoure.md", "Retouren sind möglich");
        assertThat(query(scopeOf(vault), "Retoure")).isNotEmpty();
    }

    @Test void fallsBackToFullTextWhenEmbeddingsFail() {
        add(vault, RefKind.MAIN, "fachlich/Retoure.md", "Retourenfrist ist wichtig");
        ai.fail();
        assertThat(query(scopeOf(vault), "Retourenfrist")).isNotEmpty();
    }

    @Test void scoreIsNormalisedSoTheTopHitReachesOne() {
        add(vault, RefKind.MAIN, "fachlich/Retoure.md", "Retourenfrist ist wichtig");
        ai.fail();
        assertThat(query(scopeOf(vault), "Retourenfrist")).first().extracting(SearchHit::score).isEqualTo(1d);
    }

    @Test void emptyQueryReturnsEmpty() {
        assertThat(query(scopeOf(shop, vault), " ")).isEmpty();
    }

    @Test void sqlMetacharactersAreHarmless() {
        add(shop, RefKind.LIVE, "README.md", "normal text");
        assertThat(query(scopeOf(shop), "x'); DROP TABLE chunk;--")).allMatch(hit -> hit.source().equals(shop));
        assertThat(jdbc.queryForObject("select to_regclass('public.chunk') is not null", Boolean.class)).isTrue();
    }

    private List<SearchHit> query(AccessScope scope, String text) {
        return search.search(scope, new SearchQuery(text, Set.of(), List.of(), Set.of(), 20, 0));
    }

    private void add(SourceId source, RefKind ref, String path, String text) {
        var snapshot = writer.beginSnapshot(source, ref, KnowledgeTestData.sha((int) (System.nanoTime() & 0x7fffffff)));
        writer.addDocument(snapshot, KnowledgeTestData.doc(path, DocumentType.DOC, text));
        writer.activate(snapshot);
        embed.run();
    }
}
