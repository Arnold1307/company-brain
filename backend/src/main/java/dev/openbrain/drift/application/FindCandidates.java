package dev.openbrain.drift.application;

import dev.openbrain.catalog.Catalog;
import dev.openbrain.catalog.CatalogHolder;
import dev.openbrain.catalog.ProjectSource;
import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.identity.AccessScope;
import dev.openbrain.knowledge.application.port.KnowledgeStore;
import dev.openbrain.knowledge.application.SearchKnowledge;
import dev.openbrain.knowledge.application.SearchHit;
import dev.openbrain.knowledge.application.SearchQuery;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;

/** Finds likely vault counterparts without ever searching outside the caller's readable source scope. */
@Service
public class FindCandidates {
    private static final int LIMIT = 8;
    /**
     * Without a vault mapping only contradictions are checked, with a stricter candidate cut-off: fewer
     * candidates and a minimum normalised score (see {@link SearchKnowledge}). 0.75 needs a top rank when only
     * full-text contributes, and agreement of full-text and vector ranking when both contribute (a hit found by
     * one list alone scores at most 0.5).
     */
    static final int UNMAPPED_LIMIT = 3;
    static final double UNMAPPED_MIN_SCORE = 0.75;
    private final CatalogHolder catalogHolder;
    private final KnowledgeStore knowledge;
    private final SearchKnowledge search;

    public FindCandidates(CatalogHolder catalogHolder, KnowledgeStore knowledge, SearchKnowledge search) {
        this.catalogHolder = catalogHolder;
        this.knowledge = knowledge;
        this.search = search;
    }

    public CandidateSet forChange(AccessScope scope, ChangeSubject change) {
        Catalog catalog = catalogHolder.current().orElse(null);
        if (catalog == null) return CandidateSet.nothingSearched();
        SourceId projectId = change.source();
        SourceId vaultId = catalog.vault().id();
        if (!scope.canRead(projectId) || !scope.canRead(vaultId)) return CandidateSet.nothingSearched();
        ProjectSource project = catalog.projects().stream().filter(p -> p.ref().id().equals(projectId)).findFirst().orElse(null);
        if (project == null) return CandidateSet.nothingSearched();

        List<String> mappedNotes = knowledge.projectMentions(scope).stream()
                .filter(m -> m.project().equalsIgnoreCase(project.ref().project())
                        || m.displayName().equalsIgnoreCase(project.displayName()))
                .map(KnowledgeStore.ProjectMention::notePath)
                .distinct().toList();
        LinkedHashSet<String> paths = new LinkedHashSet<>(project.vaultPaths());
        paths.addAll(mappedNotes);
        boolean mapped = !paths.isEmpty();
        String queryText = change.text().isBlank() ? change.path() : change.text();
        SearchQuery query = new SearchQuery(queryText, Set.of(vaultId), mapped ? List.copyOf(paths) : List.of(),
                Set.of(RefKind.MAIN), mapped ? LIMIT : UNMAPPED_LIMIT, mapped ? 0d : UNMAPPED_MIN_SCORE);
        List<SearchHit> hits = search.search(scope, query);
        return new CandidateSet(mapped, vaultId, mapped ? List.copyOf(paths) : List.of("**"),
                hits.stream().map(Candidate::new).toList());
    }
}
