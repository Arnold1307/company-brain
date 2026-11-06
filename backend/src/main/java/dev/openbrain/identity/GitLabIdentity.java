package dev.openbrain.identity;

/** The GitLab account connected to an account: GitLab id, username and display name. */
public record GitLabIdentity(long id, String username, String name) {}
