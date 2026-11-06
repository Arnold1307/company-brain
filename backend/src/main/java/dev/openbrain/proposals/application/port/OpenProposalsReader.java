package dev.openbrain.proposals.application.port;

import java.util.List;

/** Reads open proposals from the configured vault for a user's read-only GitLab credential. */
public interface OpenProposalsReader {
    record Proposal(long iid, String title, String url, String sourceBranch, String createdAt) {}
    final class NotReadable extends RuntimeException { private static final long serialVersionUID = 1L; }
    final class Unavailable extends RuntimeException { private static final long serialVersionUID = 1L; }
    List<Proposal> list(String userReadApiPat);
}
