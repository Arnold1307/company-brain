package dev.openbrain.drift.application;

import dev.openbrain.catalog.Catalog;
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
    private static final double UNMAPPED_MIN_SCORE = 0.05;
    private final Catalog catalog;
    private final KnowledgeStore knowledge;
    private final SearchKnowledge search;

    public FindCandidates(Catalog catalog, KnowledgeStore knowledge, SearchKnowledge search) {
        this.catalog = catalog;
        this.knowledge = knowledge;
        this.search = search;
    }

    public CandidateSet forChange(AccessScope scope, ChangeSubject change) {
        SourceId projectId = change.source();
        SourceId vaultId = catalog.vault().id();
        if (!scope.canRead(projectId) || !scope.canRead(vaultId)) return new CandidateSet(false, List.of(), List.of());
        ProjectSource project = catalog.projects().stream().filter(p -> p.ref().id().equals(projectId)).findFirst().orElse(null);
        if (project == null) return new CandidateSet(false, List.of(), List.of());

        List<String> mappedNotes = knowledge.projectMentions(scope).stream()
                .filter(m -> m.project().equalsIgnoreCase(project.ref().project())
                        || m.displayName().equalsIgnoreCase(project.displayName()))
                .map(dev.openbrain.knowledge.application.port.KnowledgeStore.ProjectMention::notePath)
                .distinct().toList();
        LinkedHashSet<String> paths = new LinkedHashSet<>(project.vaultPaths());
        paths.addAll(mappedNotes);
        boolean mapped = !paths.isEmpty();
        String queryText = change.text().isBlank() ? change.path() : change.text();
        SearchQuery query = new SearchQuery(queryText, Set.of(vaultId), mapped ? List.copyOf(paths) : List.of(),
                Set.of(RefKind.MAIN), LIMIT, mapped ? 0d : UNMAPPED_MIN_SCORE);
        List<SearchHit> hits = search.search(scope, query);
        return new CandidateSet(mapped, mapped ? List.copyOf(paths) : List.of("**"),
                hits.stream().map(Candidate::new).toList());
    }
}
