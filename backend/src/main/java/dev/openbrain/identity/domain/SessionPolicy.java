package dev.openbrain.identity.domain;

import java.time.Duration;
import java.time.Instant;

/** A session ends after {@link #IDLE_TIMEOUT} without use and at the latest {@link #MAX_AGE} after sign-in. */
public final class SessionPolicy {

    public static final Duration IDLE_TIMEOUT = Duration.ofHours(12);
    public static final Duration MAX_AGE = Duration.ofDays(7);

    private SessionPolicy() {}

    public static boolean isValid(Instant signedInAt, Instant lastSeenAt, Instant now) {
        return !now.isBefore(signedInAt)
                && now.isBefore(signedInAt.plus(MAX_AGE))
                && now.isBefore(lastSeenAt.plus(IDLE_TIMEOUT));
    }
}
