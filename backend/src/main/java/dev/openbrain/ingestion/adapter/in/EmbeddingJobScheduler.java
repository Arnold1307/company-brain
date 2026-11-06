package dev.openbrain.ingestion.adapter.in;

import dev.openbrain.ingestion.application.EmbeddingJob;
import dev.openbrain.ingestion.events.SnapshotActivated;
import dev.openbrain.platform.jobs.JobQueue;
import java.time.Clock;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
public final class EmbeddingJobScheduler {
    private final JobQueue jobs;
    private final Clock clock;
    public EmbeddingJobScheduler(JobQueue jobs, Clock clock) { this.jobs = jobs; this.clock = clock; }
    @EventListener public void activated(SnapshotActivated event) {
        String key = event.source().value() + ":" + event.ref() + ":" + event.commit().value();
        jobs.enqueue("embed", key, new EmbeddingJob(event.source(), event.ref(), event.commit()), clock.instant(), 0);
    }
}
