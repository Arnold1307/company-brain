package dev.openbrain.ingestion.application;

import dev.openbrain.catalog.Catalog;
import dev.openbrain.catalog.CatalogHolder;
import dev.openbrain.catalog.ProjectSource;
import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.platform.jobs.JobQueue;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Optional;

/**
 * The nightly check that makes up for lost webhooks: queues a sync for every ref of every source. The key holds the
 * day, so running it twice a day adds nothing; the job itself finds out whether the branch moved and does nothing
 * when it did not. Reconcile jobs run after the ones started by a webhook.
 */
public final class ReconcileAll {

    static final int PRIORITY = 0;

    private final CatalogHolder catalogHolder;
    private final JobQueue queue;
    private final Clock clock;

    public ReconcileAll(CatalogHolder catalogHolder, JobQueue queue, Clock clock) {
        this.catalogHolder = catalogHolder;
        this.queue = queue;
        this.clock = clock;
    }

    public void run() {
        Optional<Catalog> maybe = catalogHolder.current();
        if (maybe.isEmpty()) {
            return;
        }
        Catalog catalog = maybe.get();
        String day = "reconcile-" + LocalDate.now(clock.withZone(ZoneOffset.UTC));
        enqueue(catalog.vault().id(), RefKind.MAIN, day);
        for (ProjectSource project : catalog.projects()) {
            enqueue(project.ref().id(), RefKind.DEVELOP, day);
            enqueue(project.ref().id(), RefKind.LIVE, day);
        }
    }

    private void enqueue(SourceId source, RefKind ref, String suffix) {
        queue.enqueue(
                SyncJob.TYPE, source.value() + ":" + ref + ":" + suffix, new SyncJob(source.value(), ref),
                clock.instant(), PRIORITY);
    }
}
