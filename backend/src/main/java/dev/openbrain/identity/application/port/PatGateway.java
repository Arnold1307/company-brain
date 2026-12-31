package dev.openbrain.identity.application.port;

import java.time.LocalDate;
import java.util.List;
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

    /** A GitLab project visible to the PAT during setup/source selection. */
    record GitLabProject(
            long id,
            String pathWithNamespace,
            String name,
            String defaultBranch,
            List<String> branches) {

        public GitLabProject {
            branches = List.copyOf(branches);
        }
    }

    /** A single page of readable GitLab projects. */
    record ProjectPage(List<GitLabProject> items, boolean hasMore) {

        public ProjectPage {
            items = List.copyOf(items);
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

    /** {@code GET {baseUrl}/api/v4/user}. Throws {@link GitLabCallFailed}. */
    default GitLabAccount account(String baseUrl, String pat) {
        return account(pat);
    }

    /**
     * {@code GET /api/v4/personal_access_tokens/self}. Empty when GitLab refuses to tell (403); throws
     * {@link GitLabCallFailed} for every other failure.
     */
    Optional<TokenInfo> tokenInfo(String pat);

    /**
     * {@code GET {baseUrl}/api/v4/personal_access_tokens/self}. Empty when GitLab refuses to tell (403); throws
     * {@link GitLabCallFailed} for every other failure.
     */
    default Optional<TokenInfo> tokenInfo(String baseUrl, String pat) {
        return tokenInfo(pat);
    }

    /**
     * {@code GET /api/v4/projects/:path/repository/tree?per_page=1}: true only when GitLab answers 200, so the PAT can
     * read the repository's files. 403 (for example the role Guest) and 404 (unknown, hidden or empty repository) give
     * false. Throws {@link GitLabCallFailed} for every other answer, including 401 (token no longer accepted).
     */
    boolean canReadRepository(String pat, String projectPath);

    /**
     * Lists readable projects ({@code membership=true&min_access_level=20&simple=true&per_page=50}) and checks for live
     * branch candidates ({@code prod}, {@code production}, {@code live}, {@code release}).
     */
    default ProjectPage projects(String baseUrl, String pat, String search, int page) {
        return new ProjectPage(List.of(), false);
    }
}
