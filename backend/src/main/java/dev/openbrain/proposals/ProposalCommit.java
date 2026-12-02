package dev.openbrain.proposals;

import dev.openbrain.catalog.CommitSha;
import java.util.List;

/**
 * A single- or multi-file proposal request. The PAT is passed only to GitProcess as an askpass environment secret.
 * {@code ownerUsername} is the GitLab username of the authenticated requester; the publisher only writes branches in that
 * user's namespace {@code open-brain/<ownerUsername>/}.
 */
public record ProposalCommit(
        String pat,
        GitIdentity author,
        String ownerUsername,
        String branch,
        List<FileChange> files,
        boolean allowOutsideProposalFolder,
        CommitSha baseCommit,
        String title,
        String description,
        String originTrailer) {

    public record FileChange(String path, String newContent) {}

    public ProposalCommit {
        files = List.copyOf(files);
    }

    public ProposalCommit(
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
        this(
                pat,
                author,
                ownerUsername,
                branch,
                List.of(new FileChange(path, newContent)),
                false,
                baseCommit,
                title,
                description,
                originTrailer);
    }

    public String path() {
        return files.isEmpty() ? "" : files.getFirst().path();
    }

    public String newContent() {
        return files.isEmpty() ? "" : files.getFirst().newContent();
    }

    public ProposalCommit withBranch(String value) {
        return new ProposalCommit(
                pat, author, ownerUsername, value, files, allowOutsideProposalFolder, baseCommit, title, description, originTrailer);
    }

    public ProposalCommit withPath(String value) {
        return new ProposalCommit(
                pat,
                author,
                ownerUsername,
                branch,
                List.of(new FileChange(value, newContent())),
                allowOutsideProposalFolder,
                baseCommit,
                title,
                description,
                originTrailer);
    }

    public ProposalCommit withBaseCommit(CommitSha value) {
        return new ProposalCommit(
                pat, author, ownerUsername, branch, files, allowOutsideProposalFolder, value, title, description, originTrailer);
    }

    public ProposalCommit withDescription(String value) {
        return new ProposalCommit(
                pat, author, ownerUsername, branch, files, allowOutsideProposalFolder, baseCommit, title, value, originTrailer);
    }

    /** The PAT never appears in a string form, so a logged or printed proposal cannot leak it. */
    @Override
    public String toString() {
        return "ProposalCommit[owner=" + ownerUsername + ", branch=" + branch + ", files=" + files.size() + ", pat=***]";
    }
}
