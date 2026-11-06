package dev.openbrain.identity;

/**
 * The account has no valid GitLab connection (none, removed or expired). Answered with 403 and the code
 * {@code GITLAB_CONNECTION_REQUIRED}; the person stays signed in and connects again.
 */
public final class GitLabConnectionRequired extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public GitLabConnectionRequired() {
        super("GITLAB_CONNECTION_REQUIRED", null, false, false);
    }
}
