package dev.openbrain.setup;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * Generates and verifies the 8-character setup code (alphabet {@code [A-HJ-NP-Z2-9]}) in constant time, enforcing a
 * sliding lockout of at most 10 failed attempts per 15 minutes and client IP.
 */
public class SetupCode {

    static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    static final int CODE_LENGTH = 8;
    static final int MAX_FAILURES = 10;
    static final Duration LOCKOUT_WINDOW = Duration.ofMinutes(15);

    public enum CheckResult {
        MATCHED,
        INVALID,
        LOCKED_OUT
    }

    private final Clock clock;
    private final Map<String, Deque<Instant>> failures = new HashMap<>();
    private volatile @Nullable String code;

    public SetupCode() {
        this(Clock.systemUTC());
    }

    public SetupCode(Clock clock) {
        this.clock = clock;
        this.code = generate();
    }

    public String current() {
        String c = code;
        return c == null ? "" : c;
    }

    public String formatted() {
        String c = current();
        if (c.length() != CODE_LENGTH) {
            return c;
        }
        return c.substring(0, 4) + "-" + c.substring(4);
    }

    public synchronized CheckResult check(@Nullable String candidate, String clientIp) {
        Instant now = clock.instant();
        pruneExpired(now);
        Deque<Instant> ipFailures = failures.computeIfAbsent(clientIp, k -> new ArrayDeque<>());
        if (ipFailures.size() >= MAX_FAILURES) {
            return CheckResult.LOCKED_OUT;
        }
        String active = this.code;
        if (active == null || candidate == null) {
            ipFailures.addLast(now);
            return CheckResult.INVALID;
        }
        String normalized = candidate.replace("-", "").replace(" ", "").toUpperCase(Locale.ROOT);
        byte[] expectedBytes = active.getBytes(StandardCharsets.UTF_8);
        byte[] candidateBytes = normalized.getBytes(StandardCharsets.UTF_8);
        if (MessageDigest.isEqual(expectedBytes, candidateBytes)) {
            return CheckResult.MATCHED;
        }
        ipFailures.addLast(now);
        return CheckResult.INVALID;
    }

    public boolean matches(@Nullable String candidate, String clientIp) {
        return check(candidate, clientIp) == CheckResult.MATCHED;
    }

    public void invalidate() {
        this.code = null;
    }

    private void pruneExpired(Instant now) {
        Instant cutoff = now.minus(LOCKOUT_WINDOW);
        for (Iterator<Deque<Instant>> it = failures.values().iterator(); it.hasNext(); ) {
            Deque<Instant> q = it.next();
            while (!q.isEmpty() && !q.peekFirst().isAfter(cutoff)) {
                q.pollFirst();
            }
            if (q.isEmpty()) {
                it.remove();
            }
        }
    }

    private static String generate() {
        SecureRandom rng = new SecureRandom();
        StringBuilder sb = new StringBuilder(CODE_LENGTH);
        for (int i = 0; i < CODE_LENGTH; i++) {
            sb.append(ALPHABET.charAt(rng.nextInt(ALPHABET.length())));
        }
        return sb.toString();
    }
}
