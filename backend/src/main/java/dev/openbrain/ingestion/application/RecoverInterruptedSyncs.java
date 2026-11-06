package dev.openbrain.ingestion.application;

import dev.openbrain.knowledge.KnowledgeWriter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Startup cleanup (one instance is assumed): a snapshot still BUILDING was left by a process that died. It is marked
 * failed so the status page does not show it as running; the active snapshot of every source stays as it is. The
 * interrupted sync job itself is queued again by the job queue.
 */
public final class RecoverInterruptedSyncs {

    static final String REASON = "Durch einen Neustart unterbrochen";
    private static final Logger LOG = LoggerFactory.getLogger(RecoverInterruptedSyncs.class);

    private final KnowledgeWriter writer;

    public RecoverInterruptedSyncs(KnowledgeWriter writer) {
        this.writer = writer;
    }

    /** Returns the number of snapshots marked failed. */
    public int run() {
        int failed = writer.failInterruptedBuilds(REASON);
        if (failed > 0) {
            LOG.warn("{} snapshots were still being built when the last process stopped and are marked failed", failed);
        }
        return failed;
    }
}
