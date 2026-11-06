package dev.openbrain.drift.application;

import dev.openbrain.platform.events.ChangesRecorded;
import org.springframework.stereotype.Service;

/** Recheck entry point used by event listeners; idempotency is enforced by the change and bundle keys. */
@Service
public final class RecheckFindings {
    private final CheckDrift checks;
    public RecheckFindings(CheckDrift checks) { this.checks = checks; }
    public void recorded(ChangesRecorded event) { checks.enqueue(event); }
}
