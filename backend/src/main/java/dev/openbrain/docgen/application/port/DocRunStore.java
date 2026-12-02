package dev.openbrain.docgen.application.port;

import dev.openbrain.catalog.CommitSha;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.docgen.domain.DocFile;
import dev.openbrain.docgen.domain.DocRun;
import dev.openbrain.docgen.domain.DocRunId;
import dev.openbrain.docgen.domain.DocTemplate;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/** Persistence port for documentation runs, cached summaries, and daily AI file quota. */
public interface DocRunStore {

    DocRun createQueued(
            SourceId sourceId,
            String projectPath,
            DocTemplate template,
            String targetKind,
            String targetFolder,
            @Nullable DocRunId baseRunId,
            long createdBy,
            Instant createdAt);

    Optional<DocRun> findById(DocRunId id);

    Optional<DocRun> findLatestDone(SourceId sourceId, DocTemplate template);

    List<DocRun> listForSources(Set<SourceId> readableSources, @Nullable SourceId filterSource, int limit);

    void markRunning(DocRunId id);

    void markDone(DocRunId id, CommitSha commit, int maskedSecrets, List<DocFile> files, Instant finishedAt);

    void markFailed(DocRunId id, @Nullable CommitSha commit, int maskedSecrets, String error, Instant finishedAt);

    Optional<String> findCachedSummary(String contentHash, String model);

    void saveCachedSummary(String contentHash, String model, String summaryJson, Instant createdAt);

    boolean tryConsumeDailyFiles(LocalDate day, int filesCount, int dailyLimit);
}
