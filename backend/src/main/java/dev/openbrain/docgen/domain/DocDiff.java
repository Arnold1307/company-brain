package dev.openbrain.docgen.domain;

import dev.openbrain.catalog.CommitSha;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** Comparison between a documentation run and its predecessor base run. */
public record DocDiff(
        @Nullable DocRunId base,
        DocRunId head,
        @Nullable CommitSha baseCommit,
        @Nullable CommitSha headCommit,
        List<String> codeCommits,
        List<FileChange> files) {

    public DocDiff {
        codeCommits = List.copyOf(codeCommits);
        files = List.copyOf(files);
    }

    public record FileChange(String path, ChangeKind kind, String before, String after) {}

    public enum ChangeKind {
        ADDED,
        CHANGED,
        REMOVED,
        UNCHANGED
    }
}
