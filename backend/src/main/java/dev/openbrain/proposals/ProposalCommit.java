package dev.openbrain.proposals;

import dev.openbrain.catalog.CommitSha;

/** A single-file proposal request. The PAT is passed only to GitProcess as an askpass environment secret. */
public record ProposalCommit(
        String pat,
        GitIdentity author,
        String branch,
        String path,
        String newContent,
        CommitSha baseCommit,
        String title,
        String description,
        String originTrailer) {
    public ProposalCommit withBranch(String value) {
        return new ProposalCommit(pat, author, value, path, newContent, baseCommit, title, description, originTrailer);
    }

    public ProposalCommit withPath(String value) {
        return new ProposalCommit(pat, author, branch, value, newContent, baseCommit, title, description, originTrailer);
    }

    public ProposalCommit withBaseCommit(CommitSha value) {
        return new ProposalCommit(pat, author, branch, path, newContent, value, title, description, originTrailer);
    }

    public ProposalCommit withDescription(String value) {
        return new ProposalCommit(pat, author, branch, path, newContent, baseCommit, title, value, originTrailer);
    }
}
