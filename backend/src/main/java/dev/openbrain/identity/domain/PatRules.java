package dev.openbrain.identity.domain;

import java.time.LocalDate;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * What makes a personal access token (PAT) usable for an account. Scopes: {@code read_api} (or the full {@code api})
 * is needed to read, {@code write_repository} (or {@code api}) to propose. Unknown scopes (GitLab did not tell them)
 * are left to GitLab: reading is checked on every access, proposing at the first push.
 */
public final class PatRules {

    /** Longer input is not a token; it is refused before it reaches GitLab. */
    public static final int MAX_LENGTH = 1024;

    private static final int MAX_USERNAME_LENGTH = 255;
    private static final Pattern USERNAME = Pattern.compile("[A-Za-z0-9_.-]+");

    private PatRules() {}

    /** Visible ASCII only: no spaces, no line breaks (it travels in an HTTP header). */
    public static boolean isWellFormed(String pat) {
        if (pat.isEmpty() || pat.length() > MAX_LENGTH) {
            return false;
        }
        for (int i = 0; i < pat.length(); i++) {
            char c = pat.charAt(i);
            if (c < '!' || c > '~') {
                return false;
            }
        }
        return true;
    }

    public static boolean canRead(@Nullable Set<String> scopes) {
        return scopes == null || scopes.contains("read_api") || scopes.contains("api");
    }

    public static boolean canPropose(@Nullable Set<String> scopes) {
        return scopes == null || scopes.contains("write_repository") || scopes.contains("api");
    }

    /** The full {@code api} scope grants more than this system needs; accepted, but the person is told. */
    public static boolean isBroad(@Nullable Set<String> scopes) {
        return scopes != null && scopes.contains("api");
    }

    /** GitLab tokens stop working on their expiry date. No date: the token does not expire. */
    public static boolean isExpired(@Nullable LocalDate expiresAt, LocalDate today) {
        return expiresAt != null && !today.isBefore(expiresAt);
    }

    /*
     * The GitLab account is the person's own when its primary email equals the account email, or when an
     * administrator assigned exactly this GitLab username to the account. Without email only the username can match.
     */

    /** The GitLab primary email equals the account email, case and surrounding spaces ignored. */
    public static boolean emailMatches(String accountEmail, @Nullable String gitlabEmail) {
        return gitlabEmail != null && !gitlabEmail.isBlank() && normalize(gitlabEmail).equals(normalize(accountEmail));
    }

    /** The GitLab username equals the one an administrator assigned, case ignored. */
    public static boolean usernameMatches(@Nullable String assignedUsername, @Nullable String gitlabUsername) {
        return assignedUsername != null && gitlabUsername != null && assignedUsername.equalsIgnoreCase(gitlabUsername);
    }

    public static boolean isValidUsername(String username) {
        return username.length() <= MAX_USERNAME_LENGTH && USERNAME.matcher(username).matches();
    }

    private static String normalize(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
