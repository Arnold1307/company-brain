package dev.openbrain.ingestion.adapter.out;

import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.ingestion.application.port.SyncStates;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.SqlArrayValue;
import org.springframework.stereotype.Repository;

/** {@link SyncStates} in the table {@code sync_status}: one row per source and ref. */
@Repository
class SyncStatesJdbcRepository implements SyncStates {

    private final JdbcClient jdbc;

    SyncStatesJdbcRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void succeeded(SourceId source, RefKind ref, Instant at, List<String> warnings) {
        jdbc.sql("""
                        insert into sync_status (source_id, ref, last_attempt_at, last_success_at, error, warnings)
                        values (:source, :ref, :at, :at, null, :warnings)
                        on conflict (source_id, ref) do update
                           set last_attempt_at = :at, last_success_at = :at, error = null, warnings = :warnings
                        """)
                .param("source", source.value())
                .param("ref", ref.name())
                .param("at", Timestamp.from(at))
                .param("warnings", new SqlArrayValue("text", warnings.toArray()))
                .update();
    }

    @Override
    public void unchanged(SourceId source, RefKind ref, Instant at) {
        jdbc.sql("""
                        insert into sync_status (source_id, ref, last_attempt_at, last_success_at, error)
                        values (:source, :ref, :at, :at, null)
                        on conflict (source_id, ref) do update
                           set last_attempt_at = :at, last_success_at = :at, error = null
                        """)
                .param("source", source.value())
                .param("ref", ref.name())
                .param("at", Timestamp.from(at))
                .update();
    }

    @Override
    public void failed(SourceId source, RefKind ref, Instant at, String error) {
        jdbc.sql("""
                        insert into sync_status (source_id, ref, last_attempt_at, error)
                        values (:source, :ref, :at, :error)
                        on conflict (source_id, ref) do update set last_attempt_at = :at, error = :error
                        """)
                .param("source", source.value())
                .param("ref", ref.name())
                .param("at", Timestamp.from(at))
                .param("error", error)
                .update();
    }

    @Override
    public List<State> all() {
        return jdbc.sql("select source_id, ref, last_attempt_at, last_success_at, error, warnings from sync_status")
                .query((rs, n) -> {
                    Timestamp success = rs.getTimestamp("last_success_at");
                    return new State(
                            new SourceId(rs.getLong("source_id")),
                            RefKind.valueOf(rs.getString("ref")),
                            rs.getTimestamp("last_attempt_at").toInstant(),
                            success == null ? null : success.toInstant(),
                            rs.getString("error"),
                            List.of((String[]) rs.getArray("warnings").getArray()));
                })
                .list();
    }
}
