package dev.openbrain.changes.application;

import dev.openbrain.catalog.Catalog;
import dev.openbrain.catalog.CatalogHolder;
import dev.openbrain.ingestion.FileCommit;
import dev.openbrain.catalog.ProjectSource;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.changes.LiveStage;
import dev.openbrain.changes.application.port.ChangeRepository;
import dev.openbrain.changes.application.port.OpenLiveMergeRequests;
import dev.openbrain.drift.application.FindingFilter;
import dev.openbrain.drift.application.ListFindings;
import dev.openbrain.identity.AccessScope;
import dev.openbrain.ingestion.application.port.GitRepositoryReader;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

@Service
public class GetGoLiveView {
    public static final class ProjectNotFound extends RuntimeException {}

    private final CatalogHolder catalogHolder;
    private final ChangeRepository changes;
    private final ListFindings findings;
    private final GitRepositoryReader git;
    private final OpenLiveMergeRequests mergeRequests;

    public GetGoLiveView(CatalogHolder catalogHolder, ChangeRepository changes, ListFindings findings,
            GitRepositoryReader git, OpenLiveMergeRequests mergeRequests) {
        this.catalogHolder = catalogHolder;
        this.changes = changes;
        this.findings = findings;
        this.git = git;
        this.mergeRequests = mergeRequests;
    }

    public List<ProjectView> projects(AccessScope scope) {
        return catalogHolder.require().projects().stream().filter(p -> scope.canRead(p.ref().id()))
                .map(p -> new ProjectView(p.ref().id(), p.displayName(), p.ref().project())).toList();
    }

    public GoLiveView get(AccessScope scope, SourceId id) {
        ProjectSource project = catalogHolder.require().projects().stream()
                .filter(p -> p.ref().id().equals(id)).findFirst()
                .filter(p -> scope.canRead(p.ref().id())).orElseThrow(ProjectNotFound::new);
        List<ChangeView> notLive = changes.list(scope,
                new ChangeFilter(project.ref().project(), null, null, LiveStage.NOT_LIVE, null));
        Map<String, Long> counts = findings.countOpenByType(scope, project.ref().project());
        List<String> owners = findings.list(scope, new FindingFilter(null, project.ref().project(), null)).items().stream()
                .flatMap(finding -> finding.owners().stream()).distinct().sorted(String.CASE_INSENSITIVE_ORDER).toList();
        boolean openMr;
        try {
            openMr = mergeRequests.hasOpen(project);
        } catch (RuntimeException ignored) {
            openMr = false;
        }
        Integer freshness = readmeFreshness(project);
        return new GoLiveView(id, project.displayName(), notLive, counts, owners, openMr, freshness);
    }

    private @Nullable Integer readmeFreshness(ProjectSource project) {
        try {
            List<dev.openbrain.ingestion.FileCommit> history = git.history(project, project.developBranch(), project.readme(), Instant.EPOCH);
            if (history.isEmpty()) return null;
            long days = Duration.between(history.getFirst().at(), Instant.now()).toDays();
            return (int) days;
        } catch (RuntimeException failed) {
            return null;
        }
    }
}
