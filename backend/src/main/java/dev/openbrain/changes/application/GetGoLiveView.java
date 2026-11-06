package dev.openbrain.changes.application;

import dev.openbrain.catalog.Catalog;
import dev.openbrain.catalog.CommitSha;
import dev.openbrain.catalog.ProjectSource;
import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.changes.LiveStage;
import dev.openbrain.changes.adapter.out.ChangeJdbcRepository;
import dev.openbrain.changes.application.port.OpenLiveMergeRequests;
import dev.openbrain.drift.application.FindingFilter;
import dev.openbrain.drift.application.ListFindings;
import dev.openbrain.identity.AccessScope;
import dev.openbrain.ingestion.FileCommit;
import dev.openbrain.ingestion.application.port.GitRepositoryReader;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.jspecify.annotations.Nullable;

@Service
public class GetGoLiveView {
    public static final class ProjectNotFound extends RuntimeException {}

    private final Catalog catalog;
    private final ChangeJdbcRepository changes;
    private final ListFindings findings;
    private final GitRepositoryReader git;
    private final OpenLiveMergeRequests mergeRequests;

    public GetGoLiveView(Catalog catalog, ChangeJdbcRepository changes, ListFindings findings,
            GitRepositoryReader git, OpenLiveMergeRequests mergeRequests) {
        this.catalog = catalog;
        this.changes = changes;
        this.findings = findings;
        this.git = git;
        this.mergeRequests = mergeRequests;
    }

    public List<ProjectView> projects(AccessScope scope) {
        return catalog.projects().stream().filter(p -> scope.canRead(p.ref().id()))
                .map(p -> new ProjectView(p.ref().id(), p.displayName(), p.ref().project())).toList();
    }

    public GoLiveView get(AccessScope scope, SourceId id) {
        ProjectSource project = catalog.projects().stream().filter(p -> p.ref().id().equals(id)).findFirst()
                .filter(p -> scope.canRead(p.ref().id())).orElseThrow(ProjectNotFound::new);
        List<ChangeView> notLive = changes.list(scope,
                new ChangeFilter(project.ref().project(), null, null, LiveStage.NOT_LIVE, null));
        Map<String, Long> counts = findings.countByType(scope,
                new FindingFilter(null, project.ref().project(), null));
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
        if (project.readme() == null || project.readme().isBlank()) return null;
        try {
            List<FileCommit> history = git.history(project, project.developBranch(), project.readme(), Instant.EPOCH);
            if (history.isEmpty()) return null;
            FileCommit latest = history.getFirst();
            return Math.max(0, git.commitsSince(project, project.developBranch(), latest.sha()));
        } catch (RuntimeException ignored) {
            return null;
        }
    }
}
