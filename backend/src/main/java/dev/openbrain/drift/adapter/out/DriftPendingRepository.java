package dev.openbrain.drift.adapter.out;

import dev.openbrain.catalog.SourceId;
import dev.openbrain.platform.events.ChangesRecorded;
import dev.openbrain.platform.events.RecordedChange;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

@Repository
public class DriftPendingRepository {
    public record Bundle(Instant started, Instant ends) {}

    private final JdbcTemplate jdbc;
    private final JsonMapper json;

    public DriftPendingRepository(JdbcTemplate jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public Bundle add(ChangesRecorded event, Instant now) {
        for (RecordedChange change : event.changes()) {
            int priority = event.baseline() ? 0 : 10;
            jdbc.update("""
                    insert into drift_pending_change(change_id, source_id, payload, priority)
                    values (?, ?, ?::jsonb, ?)
                    on conflict (change_id) do nothing
                    """, change.id(), change.source().value(), json.writeValueAsString(change), priority);
        }
        OffsetDateTime start = now.atOffset(ZoneOffset.UTC);
        OffsetDateTime end = now.plusSeconds(300).atOffset(ZoneOffset.UTC);
        jdbc.update("insert into drift_bundle(source_id, window_started, window_ends) values (?, ?, ?) on conflict do nothing",
                event.source().value(), start, end);
        int advanced = jdbc.update("update drift_bundle set window_started = ?, window_ends = ? where source_id = ? and window_ends <= ?",
                start, end, event.source().value(), start);
        if (advanced == 1) {
            return new Bundle(start.toInstant(), end.toInstant());
        }
        return jdbc.queryForObject("select window_started, window_ends from drift_bundle where source_id = ?",
                (rs, row) -> new Bundle(rs.getTimestamp(1).toInstant(), rs.getTimestamp(2).toInstant()),
                event.source().value());
    }

    public List<RecordedChange> pending(SourceId source) {
        return jdbc.query("select payload::text from drift_pending_change where source_id = ? order by priority desc, created_at, change_id",
                (rs, row) -> json.readValue(rs.getString(1), RecordedChange.class), source.value());
    }

    public boolean charged(long id) {
        Integer value = jdbc.queryForObject("select case when budget_charged then 1 else 0 end from drift_pending_change where change_id = ?",
                Integer.class, id);
        return value != null && value == 1;
    }

    public void markCharged(long id) {
        jdbc.update("update drift_pending_change set budget_charged = true where change_id = ?", id);
    }

    public void remove(long id) { jdbc.update("delete from drift_pending_change where change_id = ?", id); }

    public void clearBundleIfEmpty(SourceId source) {
        jdbc.update("delete from drift_bundle where source_id = ? and not exists (select 1 from drift_pending_change where source_id = ?)",
                source.value(), source.value());
    }
}
