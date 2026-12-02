package dev.openbrain.docgen.application;

import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.docgen.domain.DocRunId;
import dev.openbrain.docgen.domain.DocTemplate;
import dev.openbrain.identity.AccessScope;
import dev.openbrain.identity.CurrentUser;
import dev.openbrain.platform.jobs.JobQueue;
import java.time.Clock;
import org.jspecify.annotations.Nullable;

/** Queues a source sync before starting a fresh documentation run. */
public final class RefreshAndRegenerate {

    private static final String SYNC_JOB_TYPE = "sync";
    private static final int SYNC_PRIORITY = 10;

    record SyncPayload(long source, RefKind ref) {}

    private final StartDocRun startDocRun;
    private final JobQueue queue;
    private final Clock clock;

    public RefreshAndRegenerate(StartDocRun startDocRun, JobQueue queue, Clock clock) {
        this.startDocRun = startDocRun;
        this.queue = queue;
        this.clock = clock;
    }

    public DocRunId run(
            AccessScope scope,
            CurrentUser user,
            SourceId sourceId,
            DocTemplate template,
            @Nullable String targetFolder) {
        startDocRun.findReadableProject(scope, sourceId);
        DocRunId runId = startDocRun.start(scope, user, sourceId, template, targetFolder);
        queue.enqueue(
                SYNC_JOB_TYPE,
                sourceId.value() + ":" + RefKind.DEVELOP + ":docgen-" + runId.value(),
                new SyncPayload(sourceId.value(), RefKind.DEVELOP),
                clock.instant(),
                SYNC_PRIORITY);
        return runId;
    }
}
