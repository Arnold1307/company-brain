package dev.openbrain.wiki.adapter.out;

import dev.openbrain.catalog.SourceId;
import dev.openbrain.identity.AccessScope;
import dev.openbrain.wiki.application.port.WikiQueryPort;
import java.sql.Array;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.SqlArrayValue;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionOperations;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Scoped JDBC queries for Wiki-Ref resolution and commit-pinned context tarballs, plus service-token-gated local page
 * upserts ({@code /api/local/pages}). User-facing queries filter by {@code s.source_id = any(:readable)} so unreadable
 * projects are indistinguishable from missing ones.
 */
@Repository
class WikiJdbcAdapter implements WikiQueryPort {
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};

    private final JdbcClient jdbc;
    private final TransactionOperations tx;
    private final JsonMapper json;

    WikiJdbcAdapter(JdbcClient jdbc, TransactionOperations tx, JsonMapper json) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.json = json;
    }

    @Override
    public Optional<ProjectMatch> findReadableProjectById(AccessScope scope, long id) {
        return jdbc.sql("""
                        select id, gitlab_path from source
                        where id = :id and active and id = any(:readable)
                        """)
                .param("id", id)
                .param("readable", readable(scope))
                .query((rs, row) -> new ProjectMatch(
                        new SourceId(rs.getLong("id")),
                        Objects.requireNonNull(rs.getString("gitlab_path"))))
                .optional();
    }

    @Override
    public Optional<ProjectMatch> findReadableProjectByPath(AccessScope scope, String gitlabPath) {
        return jdbc.sql("""
                        select id, gitlab_path from source
                        where lower(gitlab_path) = lower(:path) and active and id = any(:readable)
                        """)
                .param("path", gitlabPath)
                .param("readable", readable(scope))
                .query((rs, row) -> new ProjectMatch(
                        new SourceId(rs.getLong("id")),
                        Objects.requireNonNull(rs.getString("gitlab_path"))))
                .optional();
    }

    @Override
    public Optional<SnapshotDoc> findDocumentAtShaOrActive(
            AccessScope scope,
            SourceId source,
            String pagePath,
            String candidateAltPath,
            @Nullable String requestedSha) {
        Optional<String> latestSha = jdbc.sql("""
                        select commit_sha from source_snapshot
                        where source_id = :source and status = 'ACTIVE' and source_id = any(:readable)
                        order by case when ref = 'LIVE' then 0 when ref = 'MAIN' then 1 else 2 end
                        limit 1
                        """)
                .param("source", source.value())
                .param("readable", readable(scope))
                .query(String.class)
                .optional();
        if (latestSha.isEmpty()) return Optional.empty();

        String targetSha = requestedSha == null || requestedSha.isBlank() ? latestSha.get() : requestedSha;
        Optional<DocHeader> doc = jdbc.sql("""
                        select d.id, d.title, d.frontmatter::text as frontmatter, s.commit_sha
                        from document d
                        join source_snapshot s on s.id = d.snapshot_id
                        join source src on src.id = s.source_id
                        where s.source_id = :source
                          and src.active
                          and s.source_id = any(:readable)
                          and s.status in ('ACTIVE', 'SUPERSEDED')
                          and s.commit_sha = :sha
                          and (d.path = :p1 or d.path = :p2)
                        order by case when d.path = :p1 then 0 else 1 end, s.id desc
                        limit 1
                        """)
                .param("source", source.value())
                .param("readable", readable(scope))
                .param("sha", targetSha)
                .param("p1", pagePath)
                .param("p2", candidateAltPath)
                .query((rs, row) -> new DocHeader(
                        rs.getLong("id"),
                        Objects.requireNonNull(rs.getString("title")),
                        parseFrontmatter(rs.getString("frontmatter")),
                        Objects.requireNonNull(rs.getString("commit_sha"))))
                .optional();
        if (doc.isEmpty()) return Optional.empty();

        List<SectionRow> sections = sectionsFor(scope, doc.get().id());
        return Optional.of(new SnapshotDoc(
                doc.get().sha(), latestSha.get(), doc.get().title(), doc.get().frontmatter(), sections));
    }

    @Override
    public Optional<SnapshotDocs> findSnapshotDocsAtSha(AccessScope scope, SourceId source, String sha) {
        Optional<Long> snapshotId = jdbc.sql("""
                        select s.id from source_snapshot s
                        join source src on src.id = s.source_id
                        where s.source_id = :source
                          and src.active
                          and s.source_id = any(:readable)
                          and s.status in ('ACTIVE', 'SUPERSEDED')
                          and s.commit_sha = :sha
                        order by case when s.status = 'ACTIVE' then 0 else 1 end, s.id desc
                        limit 1
                        """)
                .param("source", source.value())
                .param("readable", readable(scope))
                .param("sha", sha)
                .query(Long.class)
                .optional();
        if (snapshotId.isEmpty()) return Optional.empty();

        List<DocIdAndPath> docs = jdbc.sql("""
                        select id, path, title from document
                        where snapshot_id = :snap order by path
                        """)
                .param("snap", snapshotId.get())
                .query((rs, row) -> new DocIdAndPath(
                        rs.getLong("id"),
                        Objects.requireNonNull(rs.getString("path")),
                        Objects.requireNonNull(rs.getString("title"))))
                .list();

        List<DocFileEntry> entries = docs.stream()
                .map(d -> new DocFileEntry(d.path(), d.title(), sectionsFor(scope, d.id())))
                .toList();
        return Optional.of(new SnapshotDocs(sha, entries));
    }

    @Override
    public Optional<StoredLocalPage> findPageUnscoped(
            String projectPath, String pagePath, String candidateAltPath, @Nullable String requestedSha) {
        Optional<ProjectMatch> project = jdbc.sql("""
                        select id, gitlab_path from source
                        where lower(gitlab_path) = lower(:path) and active
                        """)
                .param("path", projectPath)
                .query((rs, row) -> new ProjectMatch(
                        new SourceId(rs.getLong("id")),
                        Objects.requireNonNull(rs.getString("gitlab_path"))))
                .optional();
        if (project.isEmpty()) return Optional.empty();

        long sourceId = project.get().id().value();
        Optional<String> latestSha = jdbc.sql("""
                        select commit_sha from source_snapshot
                        where source_id = :source and status = 'ACTIVE'
                        order by case when ref = 'LIVE' then 0 when ref = 'MAIN' then 1 else 2 end
                        limit 1
                        """)
                .param("source", sourceId)
                .query(String.class)
                .optional();
        if (latestSha.isEmpty()) return Optional.empty();

        String targetSha = requestedSha == null || requestedSha.isBlank() ? latestSha.get() : requestedSha;
        Optional<DocHeaderWithPath> doc = jdbc.sql("""
                        select d.id, d.path, d.title, d.frontmatter::text as frontmatter, s.commit_sha
                        from document d
                        join source_snapshot s on s.id = d.snapshot_id
                        join source src on src.id = s.source_id
                        where s.source_id = :source
                          and src.active
                          and s.status in ('ACTIVE', 'SUPERSEDED')
                          and s.commit_sha = :sha
                          and (d.path = :p1 or d.path = :p2)
                        order by case when d.path = :p1 then 0 else 1 end, s.id desc
                        limit 1
                        """)
                .param("source", sourceId)
                .param("sha", targetSha)
                .param("p1", pagePath)
                .param("p2", candidateAltPath)
                .query((rs, row) -> new DocHeaderWithPath(
                        rs.getLong("id"),
                        Objects.requireNonNull(rs.getString("path")),
                        Objects.requireNonNull(rs.getString("title")),
                        parseFrontmatter(rs.getString("frontmatter")),
                        Objects.requireNonNull(rs.getString("commit_sha"))))
                .optional();
        if (doc.isEmpty()) return Optional.empty();

        List<SectionRow> sections = sectionsUnscoped(doc.get().id());
        return Optional.of(new StoredLocalPage(
                sourceId,
                project.get().gitlabPath(),
                doc.get().path(),
                doc.get().sha(),
                latestSha.get(),
                doc.get().title(),
                doc.get().frontmatter(),
                sections));
    }

    @Override
    public StoredLocalPage upsertLocalPage(UpsertPageCommand cmd) {
        return Objects.requireNonNull(tx.execute(status -> {
            Long sourceId = jdbc.sql("""
                            insert into source (kind, gitlab_path, display_name, active, config)
                            values ('PROJECT', :path, :display, true, '{}'::jsonb)
                            on conflict (gitlab_path) do update
                                set active = true, updated_at = now()
                            returning id
                            """)
                    .param("path", cmd.projectPath())
                    .param("display", cmd.projectPath())
                    .query(Long.class)
                    .single();
            long srcId = Objects.requireNonNull(sourceId);

            Optional<Long> existingSnap = jdbc.sql("""
                            select id from source_snapshot
                            where source_id = :source and ref = 'LIVE' and commit_sha = :sha
                              and status in ('ACTIVE', 'SUPERSEDED')
                            order by id desc
                            limit 1
                            """)
                    .param("source", srcId)
                    .param("sha", cmd.sha())
                    .query(Long.class)
                    .optional();

            // Supersede any other active LIVE snapshot without deleting its documents, so @sha and since= queries work.
            jdbc.sql("""
                            update source_snapshot set status = 'SUPERSEDED', finished_at = now()
                            where source_id = :source and ref = 'LIVE' and status = 'ACTIVE'
                              and commit_sha <> :sha
                            """)
                    .param("source", srcId)
                    .param("sha", cmd.sha())
                    .update();

            long snapshotId;
            if (existingSnap.isPresent()) {
                snapshotId = existingSnap.get();
                jdbc.sql("update source_snapshot set status = 'ACTIVE', finished_at = now() where id = :id")
                        .param("id", snapshotId)
                        .update();
            } else {
                Long insertedSnap = jdbc.sql("""
                                insert into source_snapshot (source_id, ref, commit_sha, status, finished_at)
                                values (:source, 'LIVE', :sha, 'ACTIVE', now())
                                returning id
                                """)
                        .param("source", srcId)
                        .param("sha", cmd.sha())
                        .query(Long.class)
                        .single();
                snapshotId = Objects.requireNonNull(insertedSnap);
            }

            jdbc.sql("delete from document where snapshot_id = :snap and path = :path")
                    .param("snap", snapshotId)
                    .param("path", cmd.canonicalPagePath())
                    .update();

            Long docId = jdbc.sql("""
                            insert into document (snapshot_id, path, type, title, frontmatter, tags,
                                                  last_commit, last_changed_at, last_author)
                            values (:snap, :path, 'DOC', :title, cast(:frontmatter as jsonb), :tags,
                                    :sha, :now, 'company-brain')
                            returning id
                            """)
                    .param("snap", snapshotId)
                    .param("path", cmd.canonicalPagePath())
                    .param("title", cmd.title())
                    .param("frontmatter", json.writeValueAsString(cmd.frontmatter()))
                    .param("tags", new SqlArrayValue("text", new Object[0]))
                    .param("sha", cmd.sha())
                    .param("now", Timestamp.from(Instant.now()))
                    .query(Long.class)
                    .single();
            long documentId = Objects.requireNonNull(docId);

            int pos = 0;
            for (SectionWrite section : cmd.sections()) {
                jdbc.sql("""
                                insert into chunk (document_id, position, heading_path, anchor, text,
                                                   content_hash, secret_masked)
                                values (:doc, :pos, :headings, :anchor, :text, :hash, :masked)
                                """)
                        .param("doc", documentId)
                        .param("pos", pos++)
                        .param("headings", new SqlArrayValue("text", section.headingPath().toArray()))
                        .param("anchor", section.anchor())
                        .param("text", section.text())
                        .param("hash", section.contentHash())
                        .param("masked", section.secretMasked())
                        .update();
            }

            List<SectionRow> storedSections = cmd.sections().stream()
                    .map(s -> new SectionRow(s.headingPath(), s.anchor(), s.text()))
                    .toList();
            return new StoredLocalPage(
                    srcId,
                    cmd.projectPath(),
                    cmd.canonicalPagePath(),
                    cmd.sha(),
                    cmd.sha(),
                    cmd.title(),
                    cmd.frontmatter(),
                    storedSections);
        }));
    }

    private List<SectionRow> sectionsFor(AccessScope scope, long documentId) {
        return jdbc.sql("""
                        select c.heading_path, c.anchor, c.text
                        from chunk c
                        join document d on d.id = c.document_id
                        join source_snapshot s on s.id = d.snapshot_id
                        where c.document_id = :doc and s.source_id = any(:readable)
                        order by c.position
                        """)
                .param("doc", documentId)
                .param("readable", readable(scope))
                .query((rs, row) -> new SectionRow(
                        strings(rs.getArray("heading_path")),
                        Objects.requireNonNull(rs.getString("anchor")),
                        Objects.requireNonNull(rs.getString("text"))))
                .list();
    }

    private List<SectionRow> sectionsUnscoped(long documentId) {
        return jdbc.sql("""
                        select c.heading_path, c.anchor, c.text
                        from chunk c
                        where c.document_id = :doc
                        order by c.position
                        """)
                .param("doc", documentId)
                .query((rs, row) -> new SectionRow(
                        strings(rs.getArray("heading_path")),
                        Objects.requireNonNull(rs.getString("anchor")),
                        Objects.requireNonNull(rs.getString("text"))))
                .list();
    }

    private Map<String, Object> parseFrontmatter(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return Map.of();
        }
        return json.readValue(raw, MAP_TYPE);
    }

    private static SqlArrayValue readable(AccessScope scope) {
        return new SqlArrayValue("bigint", scope.readable().stream().map(SourceId::value).toArray());
    }

    private static List<String> strings(Array array) throws SQLException {
        return List.of((String[]) array.getArray());
    }

    private record DocHeader(long id, String title, Map<String, Object> frontmatter, String sha) {}

    private record DocHeaderWithPath(long id, String path, String title, Map<String, Object> frontmatter, String sha) {}

    private record DocIdAndPath(long id, String path, String title) {}
}
