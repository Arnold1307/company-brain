package dev.openbrain.identity;

/** Published when an administrator deactivates an account; listeners drop what belongs to it (sessions, PAT). */
public record UserDeactivated(UserId id) {}
