package dev.openbrain.proposals.application.port;

import java.util.List;

/** Reads open proposals of the configured vault for a user's read-only GitLab credential. Nothing else is read. */
public interface OpenProposalsReader {
    /** One changed file. {@code diff} is GitLab's unified diff of the file, cut to a size limit when {@code truncated}. */
    record FileDiff(String oldPath, String newPath, boolean newFile, boolean deletedFile, boolean renamedFile,
            boolean truncated, String diff) {}

    /** An open merge request; {@code status} is {@code OPEN} or {@code DRAFT}. */
    record MergeRequest(long iid, String title, String url, String sourceBranch, String status, String author,
            String createdAt, List<FileDiff> diff) {}

    /** A proposal branch that has no open merge request yet; {@code status} is {@code BRANCH}. */
    record Branch(String name, String url, String status, String author, String createdAt, List<FileDiff> diff) {}

    record OpenProposals(List<MergeRequest> mergeRequests, List<Branch> branches) {
        public static final OpenProposals EMPTY = new OpenProposals(List.of(), List.of());

        public OpenProposals {
            mergeRequests = List.copyOf(mergeRequests);
            branches = List.copyOf(branches);
        }
    }

    final class NotReadable extends RuntimeException { private static final long serialVersionUID = 1L; }
    final class Unavailable extends RuntimeException { private static final long serialVersionUID = 1L; }

    OpenProposals list(String userReadApiPat);
}
