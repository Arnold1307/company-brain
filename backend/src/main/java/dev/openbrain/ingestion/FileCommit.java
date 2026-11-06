package dev.openbrain.ingestion;

import dev.openbrain.catalog.CommitSha;
import java.time.Instant;

/** One commit that touched a file. */
public record FileCommit(CommitSha sha, Instant at, String author, String subject) {}
