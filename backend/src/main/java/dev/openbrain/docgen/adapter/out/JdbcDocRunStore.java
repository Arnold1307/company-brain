package dev.openbrain.docgen.adapter.out;

import dev.openbrain.catalog.CommitSha;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.docgen.application.port.DocRunStore;
import dev.openbrain.docgen.domain.DocFile;
import dev.openbrain.docgen.domain.DocGrouping;
import dev.openbrain.docgen.domain.DocRun;
import dev.openbrain.docgen.domain.DocRunId;
import dev.openbrain.docgen.domain.DocRunStatus;
import dev.openbrain.docgen.domain.DocTemplate;
import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.SqlArrayValue;
import org.springframework.transaction.support.TransactionOperations;

/** PostgreSQL persistence for {@code doc_run}, {@code doc_run_file}, {@code doc_summary}, and daily quota. */
public final class JdbcDocRunStore implements DocRunStore {

    private static final int MAX_ERROR_LENGTH = 1000;

    private final JdbcClient jdbc;
    private final TransactionOperations tx;

    public JdbcDocRunStore(JdbcClient jdbc, TransactionOperations tx) {
        this.jdbc = jdbc;
        this.tx = tx;
    }

    @Override
    public DocRun createQueued(
            SourceId sourceId,
            String projectPath,
            DocTemplate template,
            String targetKind,
            String targetFolder,
            @Nullable DocRunId baseRunId,
            long createdBy,
            Instant createdAt) {
        Long id = jdbc.sql("""
                        insert into doc_run (source_id, template, target_kind, target_folder, base_run_id, status,
                                             masked_secrets, created_by, created_at)
                        values (:sourceId, :template, :targetKind, :targetFolder, :baseRunId, 'QUEUED', 0, :createdBy, :createdAt)
                        returning id
                        """)
                .param("sourceId", sourceId.value())
                .param("template", template.name())
                .param("targetKind", targetKind)
                .param("targetFolder", targetFolder)
                .param("baseRunId", baseRunId == null ? null : baseRunId.value())
                .param("createdBy", createdBy)
                .param("createdAt", Timestamp.from(createdAt))
                .query(Long.class)
                .single();
        return new DocRun(
                new DocRunId(Objects.requireNonNull(id)),
                sourceId,
                projectPath,
                template,
                targetKind,
                targetFolder,
                null,
                baseRunId,
                DocRunStatus.QUEUED,
                null,
                0,
                createdBy,
                createdAt,
                null,
                List.of());
    }

    @Override
    public Optional<DocRun> findById(DocRunId id) {
        Optional<RunHeader> header = jdbc.sql("""
                        select r.id, r.source_id, s.gitlab_path, r.template, r.target_kind, r.target_folder,
                               r.commit_sha, r.base_run_id, r.status, r.error, r.masked_secrets,
                               r.created_by, r.created_at, r.finished_at
                        from doc_run r
                        join source s on s.id = r.source_id
                        where r.id = :id
                        """)
                .param("id", id.value())
                .query(this::mapHeader)
                .optional();
        return header.map(h -> h.toRun(loadFiles(id)));
    }

    @Override
    public Optional<DocRun> findLatestDone(SourceId sourceId, DocTemplate template) {
        Optional<RunHeader> header = jdbc.sql("""
                        select r.id, r.source_id, s.gitlab_path, r.template, r.target_kind, r.target_folder,
                               r.commit_sha, r.base_run_id, r.status, r.error, r.masked_secrets,
                               r.created_by, r.created_at, r.finished_at
                        from doc_run r
                        join source s on s.id = r.source_id
                        where r.source_id = :sourceId
                          and r.template = :template
                          and r.status = 'DONE'
                        order by r.created_at desc, r.id desc
                        limit 1
                        """)
                .param("sourceId", sourceId.value())
                .param("template", template.name())
                .query(this::mapHeader)
                .optional();
        return header.map(h -> h.toRun(loadFiles(new DocRunId(h.id()))));
    }

    @Override
    public List<DocRun> listForSources(Set<SourceId> readableSources, @Nullable SourceId filterSource, int limit) {
        if (readableSources.isEmpty()) {
            return List.of();
        }
        SqlArrayValue readable = new SqlArrayValue("bigint", readableSources.stream().map(SourceId::value).toArray());
        List<RunHeader> headers = filterSource != null
                ? jdbc.sql("""
                        select r.id, r.source_id, s.gitlab_path, r.template, r.target_kind, r.target_folder,
                               r.commit_sha, r.base_run_id, r.status, r.error, r.masked_secrets,
                               r.created_by, r.created_at, r.finished_at
                        from doc_run r
                        join source s on s.id = r.source_id
                        where r.source_id = any(:readable)
                          and r.source_id = :filterSource
                        order by r.created_at desc, r.id desc
                        limit :limit
                        """)
                        .param("readable", readable)
                        .param("filterSource", filterSource.value())
                        .param("limit", limit)
                        .query(this::mapHeader)
                        .list()
                : jdbc.sql("""
                        select r.id, r.source_id, s.gitlab_path, r.template, r.target_kind, r.target_folder,
                               r.commit_sha, r.base_run_id, r.status, r.error, r.masked_secrets,
                               r.created_by, r.created_at, r.finished_at
                        from doc_run r
                        join source s on s.id = r.source_id
                        where r.source_id = any(:readable)
                        order by r.created_at desc, r.id desc
                        limit :limit
                        """)
                        .param("readable", readable)
                        .param("limit", limit)
                        .query(this::mapHeader)
                        .list();
        return headers.stream().map(h -> h.toRun(List.of())).toList();
    }

    @Override
    public void markRunning(DocRunId id) {
        jdbc.sql("update doc_run set status = 'RUNNING', error = null where id = :id")
                .param("id", id.value())
                .update();
    }

    @Override
    public void markDone(DocRunId id, CommitSha commit, int maskedSecrets, List<DocFile> files, Instant finishedAt) {
        tx.executeWithoutResult(status -> {
            jdbc.sql("""
                            update doc_run
                               set status = 'DONE',
                                   commit_sha = :commit,
                                   masked_secrets = :maskedSecrets,
                                   error = null,
                                   finished_at = :finishedAt
                             where id = :id
                            """)
                    .param("id", id.value())
                    .param("commit", commit.value())
                    .param("maskedSecrets", maskedSecrets)
                    .param("finishedAt", Timestamp.from(finishedAt))
                    .update();
            jdbc.sql("delete from doc_run_file where run_id = :id").param("id", id.value()).update();
            for (DocFile file : files) {
                jdbc.sql("""
                                insert into doc_run_file (run_id, path, content, content_hash, source_paths)
                                values (:runId, :path, :content, :hash, :sourcePaths)
                                """)
                        .param("runId", id.value())
                        .param("path", file.path())
                        .param("content", file.content())
                        .param("hash", file.contentHash())
                        .param("sourcePaths", new SqlArrayValue("text", file.sourcePaths().toArray()))
                        .update();
            }
        });
    }

    @Override
    public void markFailed(
            DocRunId id, @Nullable CommitSha commit, int maskedSecrets, String error, Instant finishedAt) {
        String trimmed = error.length() > MAX_ERROR_LENGTH ? error.substring(0, MAX_ERROR_LENGTH) : error;
        jdbc.sql("""
                        update doc_run
                           set status = 'FAILED',
                               commit_sha = coalesce(:commit, commit_sha),
                               masked_secrets = :maskedSecrets,
                               error = :error,
                               finished_at = :finishedAt
                         where id = :id
                        """)
                .param("id", id.value())
                .param("commit", commit == null ? null : commit.value())
                .param("maskedSecrets", maskedSecrets)
                .param("error", trimmed)
                .param("finishedAt", Timestamp.from(finishedAt))
                .update();
    }

    @Override
    public Optional<String> findCachedSummary(String contentHash, String model) {
        return jdbc.sql("""
                        select summary::text
                        from doc_summary
                        where content_hash = :hash and model = :model
                        """)
                .param("hash", cacheKey(contentHash, model))
                .param("model", model)
                .query(String.class)
                .optional();
    }

    @Override
    public void saveCachedSummary(String contentHash, String model, String summaryJson, Instant createdAt) {
        jdbc.sql("""
                        insert into doc_summary (content_hash, model, summary, created_at)
                        values (:hash, :model, cast(:summary as jsonb), :createdAt)
                        on conflict (content_hash) do update
                           set model = excluded.model,
                               summary = excluded.summary,
                               created_at = excluded.created_at
                        """)
                .param("hash", cacheKey(contentHash, model))
                .param("model", model)
                .param("summary", summaryJson)
                .param("createdAt", Timestamp.from(createdAt))
                .update();
    }

    @Override
    public boolean tryConsumeDailyFiles(LocalDate day, int filesCount, int dailyLimit) {
        if (filesCount <= 0) {
            return true;
        }
        if (filesCount > dailyLimit) {
            return false;
        }
        Optional<Integer> updated = jdbc.sql("""
                        insert into docgen_daily_usage (usage_date, files_processed)
                        values (:day, :count)
                        on conflict (usage_date) do update
                           set files_processed = docgen_daily_usage.files_processed + excluded.files_processed
                           where docgen_daily_usage.files_processed + excluded.files_processed <= :limit
                        returning files_processed
                        """)
                .param("day", java.sql.Date.valueOf(day))
                .param("count", filesCount)
                .param("limit", dailyLimit)
                .query(Integer.class)
                .optional();
        return updated.isPresent();
    }

    private List<DocFile> loadFiles(DocRunId runId) {
        return jdbc.sql("""
                        select path, content, content_hash, source_paths
                        from doc_run_file
                        where run_id = :runId
                        order by path
                        """)
                .param("runId", runId.value())
                .query(this::mapFile)
                .list();
    }

    private RunHeader mapHeader(ResultSet rs, int rowNum) throws SQLException {
        long baseRaw = rs.getLong("base_run_id");
        Long baseRunId = rs.wasNull() ? null : baseRaw;
        Timestamp finished = rs.getTimestamp("finished_at");
        return new RunHeader(
                rs.getLong("id"),
                rs.getLong("source_id"),
                rs.getString("gitlab_path"),
                DocTemplate.valueOf(rs.getString("template")),
                rs.getString("target_kind"),
                rs.getString("target_folder"),
                rs.getString("commit_sha"),
                baseRunId,
                DocRunStatus.valueOf(rs.getString("status")),
                rs.getString("error"),
                rs.getInt("masked_secrets"),
                rs.getLong("created_by"),
                rs.getTimestamp("created_at").toInstant(),
                finished == null ? null : finished.toInstant());
    }

    private DocFile mapFile(ResultSet rs, int rowNum) throws SQLException {
        Array arr = rs.getArray("source_paths");
        List<String> sources = arr == null ? List.of() : List.of((String[]) arr.getArray());
        return new DocFile(rs.getString("path"), rs.getString("content"), rs.getString("content_hash"), sources);
    }

    private static String cacheKey(String contentHash, String model) {
        return DocGrouping.sha256(contentHash + "\0" + model);
    }

    private record RunHeader(
            long id,
            long sourceId,
            String projectPath,
            DocTemplate template,
            String targetKind,
            String targetFolder,
            @Nullable String commitSha,
            @Nullable Long baseRunId,
            DocRunStatus status,
            @Nullable String error,
            int maskedSecrets,
            long createdBy,
            Instant createdAt,
            @Nullable Instant finishedAt) {

        DocRun toRun(List<DocFile> files) {
            return new DocRun(
                    new DocRunId(id),
                    new SourceId(sourceId),
                    projectPath,
                    template,
                    targetKind,
                    targetFolder,
                    commitSha == null ? null : new CommitSha(commitSha),
                    baseRunId == null ? null : new DocRunId(baseRunId),
                    status,
                    error,
                    maskedSecrets,
                    createdBy,
                    createdAt,
                    finishedAt,
                    files);
        }
    }
}
