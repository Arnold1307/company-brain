package dev.openbrain.identity.adapter.in;

import dev.openbrain.identity.application.PurgeInactivePats;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Runs the 90-day rule for stored PATs once a day. */
@Component
class PurgeInactivePatsJob {

    private static final Logger LOG = LoggerFactory.getLogger(PurgeInactivePatsJob.class);

    private final PurgeInactivePats purge;

    PurgeInactivePatsJob(PurgeInactivePats purge) {
        this.purge = purge;
    }

    @Scheduled(cron = "0 15 3 * * *")
    void run() {
        int purged = purge.purge();
        LOG.info("Deleted {} stored PATs after 90 days without sign-in", purged);
    }
}
