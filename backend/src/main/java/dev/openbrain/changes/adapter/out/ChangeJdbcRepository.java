package dev.openbrain.changes.adapter.out;

import dev.openbrain.catalog.SourceId;
import dev.openbrain.changes.ChangeId;
import dev.openbrain.changes.ChangeKind;
import dev.openbrain.changes.LiveStage;
import dev.openbrain.changes.application.ChangeFilter;
import dev.openbrain.changes.application.ChangeView;
import dev.openbrain.changes.application.port.ChangeRepository;
import dev.openbrain.identity.AccessScope;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.SqlArrayValue;
import org.springframework.stereotype.Repository;

@Repository
public class ChangeJdbcRepository implements ChangeRepository {

    public record Candidate(
            SourceId source,
            ChangeKind kind,
            String key,
            Instant occurredAt,
            String author,
            String commit,
            String path,
            @Nullable String version,
            String text) {}

    private final JdbcClient jdbc;
    private final NamedParameterJdbcTemplate named;

    public ChangeJdbcRepository(JdbcClient jdbc, NamedParameterJdbcTemplate named) {
        this.jdbc = jdbc;
        this.named = named;
    }

    @Override
    public UpsertResult upsert(ChangeRepository.Candidate candidate, LiveStage stage, Instant now) {
        return jdbc.sql("""
                        insert into change_entry (source_id, kind, normalized_key, occurred_at, author, commit_sha,
                                                  path, version, text, stage, live_since)
                        values (:source, :kind, :key, :occurred, :author, :commit, :path, :version, :text,
                                :stage, case when :stage = 'LIVE' then cast(:now as timestamptz) else null end)
                        on conflict (source_id, kind, normalized_key) do update set
                            occurred_at = least(change_entry.occurred_at, excluded.occurred_at),
                            author = case when excluded.occurred_at < change_entry.occurred_at then excluded.author else change_entry.author end,
                            commit_sha = case when excluded.occurred_at < change_entry.occurred_at then excluded.commit_sha else change_entry.commit_sha end,
                            path = excluded.path,
                            version = excluded.version,
                            text = excluded.text,
                            stage = excluded.stage,
                            live_since = case
                                when excluded.stage = 'NOT_LIVE' then null
                                when change_entry.stage = 'NOT_LIVE' then cast(:now as timestamptz)
                                else change_entry.live_since
                            end
                        returning id, (xmax = 0) as created, stage, live_since
                        """)
                .param("source", candidate.source().value())
                .param("kind", candidate.kind().name())
                .param("key", candidate.key())
                .param("occurred", Timestamp.from(candidate.occurredAt()))
                .param("author", candidate.author())
                .param("commit", candidate.commit())
                .param("path", candidate.path())
                .param("version", candidate.version())
                .param("text", candidate.text())
                .param("stage", stage.name())
                .param("now", Timestamp.from(now))
                .query((rs, rowNum) -> {
                    boolean created = rs.getBoolean("created");
                    Timestamp liveSince = rs.getTimestamp("live_since");
                    boolean stageChanged = !created && "LIVE".equals(rs.getString("stage"))
                            && liveSince != null && Math.abs(liveSince.getTime() - now.toEpochMilli()) < 1000;
                    return new UpsertResult(new ChangeId(rs.getLong("id")), created, stageChanged);
                })
                .single();
    }

    @Override
    public void setLiveStage(SourceId source, List<String> liveKeys, Instant now) {
        if (liveKeys.isEmpty()) {
            jdbc.sql("""
                            update change_entry set stage = 'NOT_LIVE', live_since = null
                            where source_id = :source and kind = 'CHANGELOG' and stage = 'LIVE'
                            """)
                    .param("source", source.value())
                    .update();
            return;
        }
        jdbc.sql("""
                        update change_entry
                        set stage = case when normalized_key = any(:keys) then 'LIVE' else 'NOT_LIVE' end,
                            live_since = case
                                when normalized_key = any(:keys) and stage = 'NOT_LIVE' then cast(:now as timestamptz)
                                when normalized_key = any(:keys) then live_since
                                else null
                            end
                        where source_id = :source and kind = 'CHANGELOG'
                        """)
                .param("source", source.value())
                .param("keys", new SqlArrayValue("text", liveKeys.toArray()))
                .param("now", Timestamp.from(now))
                .update();
    }

    @Override
    public Optional<String> activeCommit(SourceId source, String ref) {
        return jdbc.sql("""
                        select commit_sha from source_snapshot
                        where source_id = :source and ref = :ref and status = 'ACTIVE'
                        """)
                .param("source", source.value())
                .param("ref", ref)
                .query(String.class)
                .optional();
    }

    @Override
    public List<ChangeView> list(AccessScope scope, ChangeFilter filter) {
        List<SourceId> readable = List.copyOf(scope.readable());
        if (readable.isEmpty()) return List.of();
        StringBuilder sql = new StringBuilder("""
                select c.id, c.source_id, c.kind, c.occurred_at, c.author, c.commit_sha, c.path, c.version,
                       c.text, c.stage, c.live_since
                from change_entry c join source s on s.id = c.source_id
                where c.source_id in (:readable)
                """);
        var params = new MapSqlParameterSource("readable", readable.stream().map(SourceId::value).toList());
        if (filter.project() != null && !filter.project().isBlank()) {
            sql.append(" and s.gitlab_path = :project");
            params.addValue("project", filter.project());
        }
        if (filter.from() != null) {
            sql.append(" and c.occurred_at >= :from");
            params.addValue("from", filter.from().atStartOfDay(java.time.ZoneOffset.UTC).toInstant());
        }
        if (filter.to() != null) {
            sql.append(" and c.occurred_at < :to");
            params.addValue("to", filter.to().plusDays(1).atStartOfDay(java.time.ZoneOffset.UTC).toInstant());
        }
        if (filter.stage() != null) {
            sql.append(" and c.stage = :stage");
            params.addValue("stage", filter.stage().name());
        }
        if (filter.kind() != null) {
            sql.append(" and c.kind = :kind");
            params.addValue("kind", filter.kind().name());
        }
        int limit = filter.pageSize() > 0 ? Math.min(filter.pageSize(), ChangeFilter.MAX_PAGE_SIZE) : ChangeFilter.MAX_PAGE_SIZE;
        int offset = Math.max(0, filter.page()) * limit;
        sql.append(" order by c.occurred_at desc, c.id desc limit :limit offset :offset");
        params.addValue("limit", limit);
        params.addValue("offset", offset);

        return named.query(sql.toString(), params, (rs, row) -> new ChangeView(
                        new ChangeId(rs.getLong("id")),
                        new SourceId(rs.getLong("source_id")),
                        ChangeKind.valueOf(rs.getString("kind")),
                        rs.getTimestamp("occurred_at").toInstant(),
                        rs.getString("author"),
                        rs.getString("commit_sha"),
                        rs.getString("path"),
                        Optional.ofNullable(rs.getString("version")),
                        rs.getString("text"),
                        LiveStage.valueOf(rs.getString("stage")),
                        rs.getTimestamp("live_since") == null ? null : rs.getTimestamp("live_since").toInstant()));
    }

    @Override
    public Optional<ChangeView> findReadableById(AccessScope scope, ChangeId id) {
        List<SourceId> readable = scope.readable().stream().toList();
        if (readable.isEmpty()) return Optional.empty();
        return named.query("""
                select c.id, c.source_id, c.kind, c.occurred_at, c.author, c.commit_sha,
                       c.path, c.version, c.text, c.stage, c.live_since
                from change_entry c
                where c.id = :id and c.source_id in (:readable)
                """, new MapSqlParameterSource("id", id.value())
                .addValue("readable", readable.stream().map(SourceId::value).toList()),
                (rs, row) -> new ChangeView(
                        new ChangeId(rs.getLong("id")),
                        new SourceId(rs.getLong("source_id")),
                        ChangeKind.valueOf(rs.getString("kind")),
                        rs.getTimestamp("occurred_at").toInstant(),
                        rs.getString("author"),
                        rs.getString("commit_sha"),
                        rs.getString("path"),
                        Optional.ofNullable(rs.getString("version")),
                        rs.getString("text"),
                        LiveStage.valueOf(rs.getString("stage")),
                        rs.getTimestamp("live_since") == null ? null : rs.getTimestamp("live_since").toInstant()))
                .stream().findFirst();
    }
}
