package dev.openbrain.docgen.domain;

import dev.openbrain.catalog.CommitSha;
import dev.openbrain.catalog.SourceId;
import java.time.Instant;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** Recorded documentation generation run and its produced files. */
public record DocRun(
        DocRunId id,
        SourceId sourceId,
        String projectPath,
        DocTemplate template,
        String targetKind,
        String targetFolder,
        @Nullable CommitSha commit,
        @Nullable DocRunId baseRunId,
        DocRunStatus status,
        @Nullable String error,
        int maskedSecrets,
        long createdBy,
        Instant createdAt,
        @Nullable Instant finishedAt,
        List<DocFile> files) {

    public DocRun {
        files = List.copyOf(files);
    }

    public DocFile file(String path) {
        return files.stream()
                .filter(f -> f.path().equals(path))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("File not found in DocRun: " + path));
    }
}
