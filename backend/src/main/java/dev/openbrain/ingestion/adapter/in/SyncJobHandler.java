package dev.openbrain.ingestion.adapter.in;

import dev.openbrain.catalog.SourceId;
import dev.openbrain.ingestion.application.SyncJob;
import dev.openbrain.ingestion.application.SyncSource;
import dev.openbrain.platform.jobs.JobHandler;
import org.springframework.stereotype.Component;

/** Runs the job type {@code sync}. Public so that the tests can run a job exactly as the worker does. */
@Component
public class SyncJobHandler implements JobHandler<SyncJob> {

    private final SyncSource sync;

    SyncJobHandler(SyncSource sync) {
        this.sync = sync;
    }

    @Override
    public String type() {
        return SyncJob.TYPE;
    }

    @Override
    public Class<SyncJob> payloadType() {
        return SyncJob.class;
    }

    @Override
    public void handle(SyncJob job) {
        sync.sync(new SourceId(job.source()), job.ref());
    }
}
