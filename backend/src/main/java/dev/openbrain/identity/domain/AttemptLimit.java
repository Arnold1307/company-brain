package dev.openbrain.identity.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * At most {@code max} attempts per key (the client address) within a sliding window. Refused attempts are not
 * counted, so a client may try again once its oldest attempt leaves the window. Keeps only keys seen within the
 * window, so memory is bounded by recent traffic.
 */
public final class AttemptLimit {

    private static final int PRUNE_EVERY = 1_000;

    private final int max;
    private final Duration window;
    private final Map<String, Deque<Instant>> attempts = new HashMap<>();
    private int callsSincePrune;

    public AttemptLimit(int max, Duration window) {
        if (max < 1 || window.isNegative() || window.isZero()) {
            throw new IllegalArgumentException("max must be positive and window longer than zero");
        }
        this.max = max;
        this.window = window;
    }

    /** Records an attempt and returns true, or returns false when the key has used up its attempts. */
    public synchronized boolean tryAcquire(String key, Instant now) {
        if (++callsSincePrune >= PRUNE_EVERY) {
            pruneAll(now);
        }
        Deque<Instant> recent = attempts.computeIfAbsent(key, k -> new ArrayDeque<>());
        dropExpired(recent, now);
        if (recent.size() >= max) {
            return false;
        }
        recent.addLast(now);
        return true;
    }

    private void pruneAll(Instant now) {
        callsSincePrune = 0;
        for (Iterator<Deque<Instant>> it = attempts.values().iterator(); it.hasNext(); ) {
            Deque<Instant> recent = it.next();
            dropExpired(recent, now);
            if (recent.isEmpty()) {
                it.remove();
            }
        }
    }

    private void dropExpired(Deque<Instant> recent, Instant now) {
        Instant cutoff = now.minus(window);
        while (!recent.isEmpty() && !recent.peekFirst().isAfter(cutoff)) {
            recent.pollFirst();
        }
    }
}
