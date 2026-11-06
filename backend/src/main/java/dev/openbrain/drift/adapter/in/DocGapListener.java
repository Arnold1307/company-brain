package dev.openbrain.drift.adapter.in;

import dev.openbrain.drift.application.CheckDocGap;
import dev.openbrain.ingestion.events.SnapshotActivated;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
public class DocGapListener {
    private final CheckDocGap checkDocGap;

    public DocGapListener(CheckDocGap checkDocGap) {
        this.checkDocGap = checkDocGap;
    }

    @EventListener
    public void onSnapshotActivated(SnapshotActivated event) {
        checkDocGap.onSnapshot(event);
    }
}
