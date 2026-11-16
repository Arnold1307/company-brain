package dev.openbrain.wiki.adapter.out;

import dev.openbrain.catalog.SourceId;
import dev.openbrain.identity.AccessScope;
import dev.openbrain.wiki.application.port.WikiQueryPort;
import java.sql.Array;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.SqlArrayValue;
import org.springframework.stereotype.Repository;

/**
 * Scoped JDBC queries for Wiki-Ref resolution and commit-pinned context tarballs. Every query filters by
 * {@code s.source_id = any(:readable)} so unreadable projects are indistinguishable from missing ones.
 */
@Repository
class WikiJdbcAdapter implements WikiQueryPort {
    private final JdbcClient jdbc;

    WikiJdbcAdapter(JdbcClient jdbc) {
        this.jdbc = jdbc;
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
                        select d.id, d.title, s.commit_sha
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
                        Objects.requireNonNull(rs.getString("commit_sha"))))
                .optional();
        if (doc.isEmpty()) return Optional.empty();

        List<SectionRow> sections = sectionsFor(scope, doc.get().id());
        return Optional.of(new SnapshotDoc(doc.get().sha(), latestSha.get(), doc.get().title(), sections));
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

    private static SqlArrayValue readable(AccessScope scope) {
        return new SqlArrayValue("bigint", scope.readable().stream().map(SourceId::value).toArray());
    }

    private static List<String> strings(Array array) throws SQLException {
        return List.of((String[]) array.getArray());
    }

    private record DocHeader(long id, String title, String sha) {}

    private record DocIdAndPath(long id, String path, String title) {}
}
