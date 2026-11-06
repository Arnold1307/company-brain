package dev.openbrain.drift.application;

import dev.openbrain.platform.events.ChangesRecorded;
import org.springframework.stereotype.Service;

/** Baseline events use lower queue priority and are handled only for projects with an explicit vault mapping. */
@Service
public final class RunBaselineCheck {
    private final CheckDrift checks;
    public RunBaselineCheck(CheckDrift checks) { this.checks = checks; }
    public void run(ChangesRecorded event) {
        if (event.baseline()) checks.enqueue(event);
    }
}
