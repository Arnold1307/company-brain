package dev.openbrain.proposals.domain;

import dev.openbrain.catalog.CommitSha;
import dev.openbrain.identity.UserId;

public record Proposal(long id, UserId author, String path, String branch, CommitSha baseCommit,
        CommitSha proposalCommit, String origin) {}
