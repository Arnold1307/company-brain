package dev.openbrain.identity.domain;

import dev.openbrain.identity.CurrentUser;
import dev.openbrain.identity.Role;
import dev.openbrain.identity.UserId;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * An account of the own user database. Holds the sign-in protection: after {@value #MAX_FAILURES} failed attempts the
 * account is locked for {@link #LOCK_DURATION}; attempts during the lock are refused and do not extend it.
 */
public record Account(
        UserId id,
        String email,
        String name,
        Role role,
        Status status,
        @Nullable String passwordHash,
        int failedAttempts,
        @Nullable Instant lockedUntil,
        @Nullable String gitlabUsername) {

    public Account(
            UserId id,
            String email,
            String name,
            Role role,
            Status status,
            @Nullable String passwordHash,
            int failedAttempts,
            @Nullable Instant lockedUntil) {
        this(id, email, name, role, status, passwordHash, failedAttempts, lockedUntil, null);
    }

    public static final int MAX_FAILURES = 5;
    public static final Duration LOCK_DURATION = Duration.ofMinutes(15);

    private static final int MAX_EMAIL_LENGTH = 254;
    private static final Pattern EMAIL = Pattern.compile("[^@\\s]+@[^@\\s]+\\.[^@\\s]+");

    public enum Status {
        /** Created by an administrator, password not set yet. */
        INVITED,
        ACTIVE,
        DEACTIVATED
    }

    /** The outcome of one sign-in attempt: the account state to store and whether access is granted. */
    public record Attempt(Account account, boolean granted, boolean lockedNow) {}

    /** Emails are compared case-insensitively; they are stored in this form. */
    public static String normalizeEmail(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }

    public static boolean isValidEmail(String normalizedEmail) {
        return normalizedEmail.length() <= MAX_EMAIL_LENGTH && EMAIL.matcher(normalizedEmail).matches();
    }

    public boolean isLocked(Instant now) {
        return lockedUntil != null && now.isBefore(lockedUntil);
    }

    /** Whether this account signs in with a password at all (set and not deactivated). */
    public boolean usesPassword() {
        return status == Status.ACTIVE && passwordHash != null;
    }

    /**
     * Applies one attempt. {@code passwordMatches} is the result of comparing against {@link #passwordHash()}; it is
     * ignored while the account is locked or cannot use a password.
     */
    public Attempt attempt(boolean passwordMatches, Instant now) {
        if (isLocked(now)) {
            return new Attempt(this, false, false);
        }
        if (passwordMatches && usesPassword()) {
            return new Attempt(withFailures(0, null), true, false);
        }
        int failures = failedAttempts + 1;
        if (failures >= MAX_FAILURES) {
            return new Attempt(withFailures(0, now.plus(LOCK_DURATION)), false, true);
        }
        return new Attempt(withFailures(failures, null), false, false);
    }

    /** The status after an administrator lifts a deactivation: without a password the invitation is still open. */
    public Status reactivatedStatus() {
        return passwordHash == null ? Status.INVITED : Status.ACTIVE;
    }

    public CurrentUser asCurrentUser() {
        return new CurrentUser(id, email, name, role);
    }

    private Account withFailures(int failures, @Nullable Instant until) {
        return new Account(id, email, name, role, status, passwordHash, failures, until, gitlabUsername);
    }

    @Override
    public String toString() {
        return "Account[id=" + id.value() + ", role=" + role + ", status=" + status + "]";
    }
}
