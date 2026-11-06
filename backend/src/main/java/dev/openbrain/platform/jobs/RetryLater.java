package dev.openbrain.platform.jobs;

import java.time.Instant;

/** Thrown by a handler to run the job again at {@code at} without counting a failed attempt (e.g. a rate limit). */
public final class RetryLater extends RuntimeException {

    private final Instant at;

    public RetryLater(Instant at) {
        super("retry at " + at, null, false, false);
        this.at = at;
    }

    public Instant at() {
        return at;
    }
}
