package dev.openbrain.docgen.application;

import dev.openbrain.catalog.CatalogHolder;
import dev.openbrain.catalog.ProjectSource;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.docgen.application.port.DocRunStore;
import dev.openbrain.docgen.domain.DocGenException;
import dev.openbrain.docgen.domain.DocGrouping;
import dev.openbrain.docgen.domain.DocRun;
import dev.openbrain.docgen.domain.DocRunId;
import dev.openbrain.docgen.domain.DocTemplate;
import dev.openbrain.identity.AccessScope;
import dev.openbrain.identity.CurrentUser;
import dev.openbrain.platform.jobs.JobQueue;
import java.time.Clock;
import org.jspecify.annotations.Nullable;

/** Validates access and code-path opt-in, stores a queued run, and enqueues the {@code docgen} job. */
public final class StartDocRun {

    private static final int JOB_PRIORITY = 5;

    private final CatalogHolder catalogHolder;
    private final DocRunStore store;
    private final JobQueue queue;
    private final Clock clock;

    public StartDocRun(CatalogHolder catalogHolder, DocRunStore store, JobQueue queue, Clock clock) {
        this.catalogHolder = catalogHolder;
        this.store = store;
        this.queue = queue;
        this.clock = clock;
    }

    public DocRunId start(
            AccessScope scope,
            CurrentUser user,
            SourceId sourceId,
            DocTemplate template,
            @Nullable String targetFolder) {
        ProjectSource project = findReadableProject(scope, sourceId);
        if (project.codePaths().isEmpty()) {
            throw new DocGenException(
                    DocGenException.Code.DOCGEN_CODE_DISABLED,
                    "Für dieses Projekt sind keine Code-Pfade für Doku freigeschaltet.");
        }
        String normalizedFolder = DocGrouping.normalizeTargetFolder(targetFolder, project.ref().project());
        DocRunId baseRunId = store.findLatestDone(sourceId, template).map(DocRun::id).orElse(null);
        DocRun created = store.createQueued(
                sourceId,
                project.ref().project(),
                template,
                "VAULT",
                normalizedFolder,
                baseRunId,
                user.id().value(),
                clock.instant());
        queue.enqueue(
                DocRunJobPayload.TYPE,
                "docgen-" + created.id().value(),
                new DocRunJobPayload(created.id().value()),
                clock.instant(),
                JOB_PRIORITY);
        return created.id();
    }

    ProjectSource findReadableProject(AccessScope scope, SourceId sourceId) {
        if (!scope.canRead(sourceId)) {
            throw new DocGenException(DocGenException.Code.DOCGEN_NOT_FOUND, "Projekt nicht gefunden.");
        }
        return catalogHolder.require().projects().stream()
                .filter(p -> p.ref().id().equals(sourceId))
                .findFirst()
                .orElseThrow(() -> new DocGenException(DocGenException.Code.DOCGEN_NOT_FOUND, "Projekt nicht gefunden."));
    }
}
