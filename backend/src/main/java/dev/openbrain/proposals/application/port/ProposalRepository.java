package dev.openbrain.proposals.application.port;

import dev.openbrain.catalog.CommitSha;
import dev.openbrain.identity.UserId;
import dev.openbrain.proposals.domain.Proposal;

public interface ProposalRepository {
    Proposal save(UserId author, String path, String branch, CommitSha base, CommitSha commit, String origin);
}
