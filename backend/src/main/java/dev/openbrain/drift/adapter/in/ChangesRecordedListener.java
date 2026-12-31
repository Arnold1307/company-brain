package dev.openbrain.drift.adapter.in;

import dev.openbrain.drift.application.RecheckFindings;
import dev.openbrain.drift.application.RunBaselineCheck;
import dev.openbrain.platform.events.ChangesRecorded;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
public class ChangesRecordedListener {
    private final RecheckFindings rechecks;
    private final RunBaselineCheck baselines;

    public ChangesRecordedListener(RecheckFindings rechecks, RunBaselineCheck baselines) {
        this.rechecks = rechecks;
        this.baselines = baselines;
    }

    @EventListener
    public void on(ChangesRecorded event) {
        if (event.baseline()) baselines.run(event);
        else rechecks.recorded(event);
    }
}
