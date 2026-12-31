package dev.openbrain.ingestion;

import dev.openbrain.catalog.CommitSha;
import java.time.Instant;

/** A documentation file at a commit, with the commit that last changed it. */
public record RepoFile(String path, String content, CommitSha lastCommit, Instant lastChangedAt, String lastAuthor) {}
