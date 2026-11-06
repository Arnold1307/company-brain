package dev.openbrain.identity.application.port;

import java.time.LocalDate;
import java.util.Optional;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * Asks GitLab about a personal access token (PAT), with the token of the person. Every call has a time limit. The PAT
 * is sent only as a request header, never in a URL, and never appears in a result or an exception.
 */
public interface PatGateway {

    /** The GitLab account the PAT belongs to; {@code email} is its primary address and may be missing. */
    record GitLabAccount(long id, String username, String name, @Nullable String email) {}

    /** What GitLab says about the PAT itself. No expiry date: the PAT does not expire. */
    record TokenInfo(@Nullable LocalDate expiresAt, Set<String> scopes, boolean active) {

        public TokenInfo {
            scopes = Set.copyOf(scopes);
        }
    }

    /** Why GitLab did not answer as hoped. */
    enum Failure {
        /** Unknown, revoked or otherwise refused token. */
        INVALID,
        EXPIRED,
        /** The token is valid but may not use this call (missing scope). */
        FORBIDDEN,
        /** GitLab could not be reached, timed out or answered with a server error or nonsense. */
        UNAVAILABLE
    }

    /** A failed GitLab call. Carries only the kind of failure: no token, no URL, no response body. */
    final class GitLabCallFailed extends RuntimeException {

        private static final long serialVersionUID = 1L;

        private final Failure failure;

        public GitLabCallFailed(Failure failure) {
            super(failure.name(), null, false, false);
            this.failure = failure;
        }

        public Failure failure() {
            return failure;
        }
    }

    /** {@code GET /api/v4/user}. Throws {@link GitLabCallFailed}. */
    GitLabAccount account(String pat);

    /**
     * {@code GET /api/v4/personal_access_tokens/self}. Empty when GitLab refuses to tell (403); throws
     * {@link GitLabCallFailed} for every other failure.
     */
    Optional<TokenInfo> tokenInfo(String pat);

    /**
     * {@code GET /api/v4/projects/:path/repository/tree?per_page=1}: true only when GitLab answers 200, so the PAT can
     * read the repository's files. 403 (for example the role Guest) and 404 (unknown, hidden or empty repository) give
     * false. Throws {@link GitLabCallFailed} for every other answer, including 401 (token no longer accepted).
     */
    boolean canReadRepository(String pat, String projectPath);
}
