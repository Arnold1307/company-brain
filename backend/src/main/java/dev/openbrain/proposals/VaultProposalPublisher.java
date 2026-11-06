package dev.openbrain.proposals;

import dev.openbrain.catalog.CommitSha;

public interface VaultProposalPublisher {
    PublishResult publish(ProposalCommit commit);

    sealed interface PublishResult permits Published, BranchExists, BaseChanged, PushDenied {}

    record Published(String branch, CommitSha commit) implements PublishResult {}

    record BranchExists(String branch) implements PublishResult {}

    record BaseChanged(CommitSha expected, String actual) implements PublishResult {}

    record PushDenied(String branch) implements PublishResult {}
}
