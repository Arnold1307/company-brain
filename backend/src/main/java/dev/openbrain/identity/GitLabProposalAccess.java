package dev.openbrain.identity;

/** The only identity data the proposal feature needs before it may request a PAT. */
public interface GitLabProposalAccess {
    boolean canPropose(UserId user);
}
