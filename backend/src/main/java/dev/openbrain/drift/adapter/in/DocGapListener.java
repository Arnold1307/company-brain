package dev.openbrain.drift.adapter.in;

import dev.openbrain.drift.application.CheckDocGap;
import dev.openbrain.ingestion.events.SnapshotActivated;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Runs the documentation-gap check after a sync; a failing check never fails the sync that published the event. */
@Component
public class DocGapListener {
    private static final Logger LOG = LoggerFactory.getLogger(DocGapListener.class);

    private final CheckDocGap checkDocGap;

    public DocGapListener(CheckDocGap checkDocGap) {
        this.checkDocGap = checkDocGap;
    }

    @EventListener
    public void onSnapshotActivated(SnapshotActivated event) {
        try {
            checkDocGap.onSnapshot(event);
        } catch (RuntimeException e) {
            // only identifiers and the exception type: messages may carry repository content or credentials
            LOG.warn("Documentation-gap check failed for source {} ref {}: {}",
                    event.source().value(), event.ref(), e.getClass().getSimpleName());
        }
    }
}
