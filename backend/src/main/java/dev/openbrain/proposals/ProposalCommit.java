package dev.openbrain.proposals;

import dev.openbrain.catalog.CommitSha;

/**
 * A single-file proposal request. The PAT is passed only to GitProcess as an askpass environment secret.
 * {@code ownerUsername} is the GitLab username of the authenticated requester; the publisher only writes branches in that
 * user's namespace {@code open-brain/<ownerUsername>/}.
 */
public record ProposalCommit(
        String pat,
        GitIdentity author,
        String ownerUsername,
        String branch,
        String path,
        String newContent,
        CommitSha baseCommit,
        String title,
        String description,
        String originTrailer) {

    public ProposalCommit withBranch(String value) {
        return new ProposalCommit(pat, author, ownerUsername, value, path, newContent, baseCommit, title, description, originTrailer);
    }

    public ProposalCommit withPath(String value) {
        return new ProposalCommit(pat, author, ownerUsername, branch, value, newContent, baseCommit, title, description, originTrailer);
    }

    public ProposalCommit withBaseCommit(CommitSha value) {
        return new ProposalCommit(pat, author, ownerUsername, branch, path, newContent, value, title, description, originTrailer);
    }

    public ProposalCommit withDescription(String value) {
        return new ProposalCommit(pat, author, ownerUsername, branch, path, newContent, baseCommit, title, value, originTrailer);
    }

    /** The PAT never appears in a string form, so a logged or printed proposal cannot leak it. */
    @Override
    public String toString() {
        return "ProposalCommit[owner=" + ownerUsername + ", branch=" + branch + ", path=" + path + ", pat=***]";
    }
}
