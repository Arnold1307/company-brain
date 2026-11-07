package dev.openbrain.proposals.application.port;

import dev.openbrain.catalog.CommitSha;
import dev.openbrain.proposals.ProposalCommit;

public interface VaultProposalPublisher {
    /**
     * @throws VaultUnavailableException if the Vault cannot be read or written for a reason other than a refusal
     * @throws IllegalArgumentException if the request names a branch, path or namespace the publisher will not write
     */
    PublishResult publish(ProposalCommit commit);

    sealed interface PublishResult permits Published, BranchExists, BaseChanged, PushDenied {}

    record Published(String branch, CommitSha commit) implements PublishResult {}

    record BranchExists(String branch) implements PublishResult {}

    record BaseChanged(CommitSha expected, String actual) implements PublishResult {}

    /** The remote refused the push. The reason is git's own scrubbed message, never a token. */
    record PushDenied(String branch, String reason) implements PublishResult {}
}
