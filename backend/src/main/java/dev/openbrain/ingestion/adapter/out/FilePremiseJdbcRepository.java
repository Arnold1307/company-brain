package dev.openbrain.ingestion.adapter.out;

import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.identity.AccessScope;
import dev.openbrain.identity.UserId;
import dev.openbrain.ingestion.application.port.FilePremises;
import dev.openbrain.ingestion.domain.FilePremise;
import dev.openbrain.ingestion.domain.FilePremiseState;
import dev.openbrain.ingestion.domain.FilePremiseStateChange;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.SqlArrayValue;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionOperations;

@Repository
class FilePremiseJdbcRepository implements FilePremises {
    private static final String COLUMNS = """
            id, source_id, ref, path, created_by, created_at, state, checked_commit, checked_at,
            ever_held, last_present_commit, reason
            """;

    private final JdbcClient jdbc;
    private final NamedParameterJdbcTemplate named;
    private final TransactionOperations tx;

    FilePremiseJdbcRepository(JdbcClient jdbc, NamedParameterJdbcTemplate named, TransactionOperations tx) {
        this.jdbc = jdbc;
        this.named = named;
        this.tx = tx;
    }

    @Override
    public long create(SourceId source, RefKind ref, String path, UserId creator, Instant at) {
        return tx.execute(status -> {
            Long id = jdbc.sql("""
                            insert into file_premise (source_id, ref, path, created_by, created_at)
                            values (:source, :ref, :path, :creator, :at)
                            returning id
                            """)
                    .param("source", source.value())
                    .param("ref", ref.name())
                    .param("path", path)
                    .param("creator", creator.value())
                    .param("at", Timestamp.from(at))
                    .query(Long.class)
                    .single();
            jdbc.sql("""
                            insert into file_premise_state_history (premise_id, state, checked_at, reason)
                            values (:id, 'UNCHECKABLE', :at, 'Noch nicht geprüft.')
                            """)
                    .param("id", id)
                    .param("at", Timestamp.from(at))
                    .update();
            return java.util.Objects.requireNonNull(id);
        });
    }

    @Override
    public List<FilePremise> list(AccessScope scope) {
        return named.query("""
                        select %s from file_premise
                        where source_id = any(:readable)
                        order by created_at desc, id desc
                        """.formatted(COLUMNS),
                new org.springframework.jdbc.core.namedparam.MapSqlParameterSource()
                        .addValue("readable", new SqlArrayValue("bigint", scope.readable().stream().map(SourceId::value).toArray())),
                (rs, row) -> map(rs));
    }

    @Override
    public Optional<FilePremise> find(long premiseId, AccessScope scope) {
        return named.query("""
                        select %s from file_premise
                        where id = :id and source_id = any(:readable)
                        """.formatted(COLUMNS),
                new org.springframework.jdbc.core.namedparam.MapSqlParameterSource()
                        .addValue("id", premiseId)
                        .addValue("readable", new SqlArrayValue("bigint", scope.readable().stream().map(SourceId::value).toArray())),
                (rs, row) -> map(rs)).stream().findFirst();
    }

    @Override
    public List<FilePremiseStateChange> history(long premiseId) {
        return jdbc.sql("""
                        select state, commit_sha, checked_at, reason
                        from file_premise_state_history
                        where premise_id = :id
                        order by id
                        """)
                .param("id", premiseId)
                .query((rs, row) -> new FilePremiseStateChange(
                        FilePremiseState.valueOf(rs.getString("state")),
                        rs.getString("commit_sha"),
                        rs.getTimestamp("checked_at").toInstant(),
                        rs.getString("reason")))
                .list();
    }

    @Override
    public void recordCheck(
            long premiseId,
            FilePremiseState state,
            @Nullable String checkedCommit,
            Instant at,
            @Nullable String reason) {
        tx.executeWithoutResult(status -> {
            String previous = jdbc.sql("select state from file_premise where id = :id for update")
                    .param("id", premiseId)
                    .query(String.class)
                    .single();
            jdbc.sql("""
                            update file_premise
                            set state = :state,
                                checked_commit = :commit,
                                checked_at = :at,
                                ever_held = ever_held or :isHeld,
                                last_present_commit = case when :isHeld then :commit else last_present_commit end,
                                reason = :reason
                            where id = :id
                            """)
                    .param("id", premiseId)
                    .param("state", state.name())
                    .param("commit", checkedCommit)
                    .param("at", Timestamp.from(at))
                    .param("isHeld", state == FilePremiseState.HOLDS)
                    .param("reason", reason)
                    .update();
            if (!previous.equals(state.name())) {
                jdbc.sql("""
                                insert into file_premise_state_history (premise_id, state, commit_sha, checked_at, reason)
                                values (:id, :state, :commit, :at, :reason)
                                """)
                        .param("id", premiseId)
                        .param("state", state.name())
                        .param("commit", checkedCommit)
                        .param("at", Timestamp.from(at))
                        .param("reason", reason)
                        .update();
            }
        });
    }

    @Override
    public boolean delete(long premiseId, UserId creator, AccessScope scope) {
        return named.update("""
                        delete from file_premise
                        where id = :id and created_by = :creator and source_id = any(:readable)
                        """,
                new org.springframework.jdbc.core.namedparam.MapSqlParameterSource()
                        .addValue("id", premiseId)
                        .addValue("creator", creator.value())
                        .addValue("readable", new SqlArrayValue("bigint", scope.readable().stream().map(SourceId::value).toArray()))) == 1;
    }

    private static FilePremise map(java.sql.ResultSet rs) throws java.sql.SQLException {
        Timestamp checkedAt = rs.getTimestamp("checked_at");
        return new FilePremise(
                rs.getLong("id"),
                new SourceId(rs.getLong("source_id")),
                RefKind.valueOf(rs.getString("ref")),
                rs.getString("path"),
                new UserId(rs.getLong("created_by")),
                rs.getTimestamp("created_at").toInstant(),
                FilePremiseState.valueOf(rs.getString("state")),
                rs.getString("checked_commit"),
                checkedAt == null ? null : checkedAt.toInstant(),
                rs.getBoolean("ever_held"),
                rs.getString("last_present_commit"),
                rs.getString("reason"));
    }
}
