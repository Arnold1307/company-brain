package dev.openbrain.drift;

import static dev.openbrain.identity.AccessScopeTestSupport.scopeOf;
import static org.assertj.core.api.Assertions.assertThat;

import dev.openbrain.PostgresTestBase;
import dev.openbrain.catalog.Catalog;
import dev.openbrain.catalog.CatalogHolder;
import dev.openbrain.catalog.CommitSha;
import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.changes.domain.ChangelogEntry;
import dev.openbrain.drift.application.ChangeSubject;
import dev.openbrain.drift.application.FindCandidates;
import dev.openbrain.identity.AccessScope;
import dev.openbrain.knowledge.DocumentInput;
import dev.openbrain.knowledge.DocumentType;
import dev.openbrain.knowledge.KnowledgeWriter;
import dev.openbrain.knowledge.SectionInput;
import dev.openbrain.knowledge.application.port.KnowledgeStore;
import dev.openbrain.knowledge.application.SearchKnowledge;
import dev.openbrain.testsupport.CatalogHolders;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class FindCandidatesIT extends PostgresTestBase {
    @Autowired CatalogHolder catalogHolder;
    @Autowired KnowledgeStore store;
    @Autowired SearchKnowledge search;
    @Autowired KnowledgeWriter writer;
    @Autowired JdbcTemplate jdbc;

    private SourceId project;
    private SourceId vault;

    @BeforeEach void prepare() {
        jdbc.update("delete from source_snapshot");
        jdbc.update("delete from embedding_state");
        project = sourceId("shop/backend");
        vault = sourceId("wissen/company-vault");
    }

    @Test void mappingComesFromVaultPaths() {
        addVault("fachlich/checkout/retoure.md", Map.of(), "Retourenfrist beträgt vierzehn Tage");
        var result = new FindCandidates(catalogHolder, store, search).forChange(scopeOf(project, vault), change("Retourenfrist"));
        assertThat(result.mapped()).isTrue();
        assertThat(result.candidates()).extracting(c -> c.hit().path()).contains("fachlich/checkout/retoure.md");
    }

    @Test void mappingComesFromFrontmatterNote() {
        Catalog catalog = catalogHolder.require();
        var withoutPaths = new Catalog(catalog.vault(), catalog.vaultSettings(), catalog.projects().stream()
                .map(p -> new dev.openbrain.catalog.ProjectSource(p.ref(), p.displayName(), p.developBranch(), p.liveBranch(),
                        p.changelog(), p.readme(), p.docs(), List.of(), p.driftIgnorePaths())).toList(),
                catalog.ai(), catalog.gitlab(), catalog.auth());
        addVault("wissen/checkout.md", Map.of("projects", List.of("shop/backend")), "Retourenfrist beträgt vierzehn Tage");
        var result = new FindCandidates(CatalogHolders.fixed(withoutPaths), store, search).forChange(scopeOf(project, vault), change("Retourenfrist"));
        assertThat(result.mapped()).isTrue();
        assertThat(result.searchedPaths()).contains("wissen/checkout.md");
    }

    @Test void unmappedProjectGetsNoGapChecksAndUsesHigherThreshold() {
        Catalog catalog = catalogHolder.require();
        var withoutPaths = new Catalog(catalog.vault(), catalog.vaultSettings(), catalog.projects().stream()
                .map(p -> new dev.openbrain.catalog.ProjectSource(p.ref(), p.displayName(), p.developBranch(), p.liveBranch(),
                        p.changelog(), p.readme(), p.docs(), List.of(), p.driftIgnorePaths())).toList(),
                catalog.ai(), catalog.gitlab(), catalog.auth());
        addVault("wissen/allgemein.md", Map.of(), "Retourenfrist beträgt vierzehn Tage");
        var result = new FindCandidates(CatalogHolders.fixed(withoutPaths), store, search).forChange(scopeOf(project, vault), change("Retourenfrist"));
        assertThat(result.mapped()).isFalse();
        assertThat(result.searchedPaths()).containsExactly("**");
    }

    @Test void unmappedProjectStillGetsRelevantContradictionCandidates() {
        Catalog catalog = catalogHolder.require();
        var withoutPaths = new Catalog(catalog.vault(), catalog.vaultSettings(), catalog.projects().stream()
                .map(p -> new dev.openbrain.catalog.ProjectSource(p.ref(), p.displayName(), p.developBranch(), p.liveBranch(),
                        p.changelog(), p.readme(), p.docs(), List.of(), p.driftIgnorePaths())).toList(),
                catalog.ai(), catalog.gitlab(), catalog.auth());
        addVault("wissen/allgemein.md", Map.of(), "Retourenfrist beträgt vierzehn Tage");
        var result = new FindCandidates(CatalogHolders.fixed(withoutPaths), store, search).forChange(scopeOf(project, vault), change("Retourenfrist"));
        assertThat(result.mapped()).isFalse();
        assertThat(result.candidates()).extracting(c -> c.hit().path()).containsExactly("wissen/allgemein.md");
    }

    @Test void refusesCandidateSearchWhenVaultIsUnreadable() {
        var result = new FindCandidates(catalogHolder, store, search).forChange(scopeOf(project), change("Retourenfrist"));
        assertThat(result.candidates()).isEmpty();
        assertThat(result.mapped()).isFalse();
    }

    private ChangeSubject change(String text) {
        return new ChangeSubject(1, project, "CHANGELOG", RefKind.DEVELOP,
                "a".repeat(40), "CHANGELOG.md", text, "ADDED", false);
    }

    private void addVault(String path, Map<String, Object> frontmatter, String text) {
        var snapshot = writer.beginSnapshot(vault, RefKind.MAIN, new CommitSha("b".repeat(40)));
        var doc = new DocumentInput(path, DocumentType.NOTE, path, frontmatter, List.of(), List.of(),
                List.of(new SectionInput(List.of("Terms"), "terms", text, "hash")),
                new CommitSha("b".repeat(40)), Instant.parse("2026-01-01T00:00:00Z"), "Mara");
        writer.addDocument(snapshot, doc);
        writer.activate(snapshot);
    }

    private SourceId sourceId(String path) {
        return new SourceId(Objects.requireNonNull(jdbc.queryForObject("select id from source where gitlab_path = ?", Long.class, path)));
    }
}
