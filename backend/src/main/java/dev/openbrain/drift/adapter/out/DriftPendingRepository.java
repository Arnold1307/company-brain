package dev.openbrain.drift.adapter.out;

import dev.openbrain.catalog.SourceId;
import dev.openbrain.platform.events.RecordedChange;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

/** Pending drift checks, their bundle window per source and the content hash of the last completed check. */
@Repository
public class DriftPendingRepository {
    public record Bundle(Instant started, Instant ends) {}

    /** A pending change locked for the current transaction. */
    public record Locked(RecordedChange change, boolean charged) {}

    private final JdbcTemplate jdbc;
    private final JsonMapper json;

    public DriftPendingRepository(JdbcTemplate jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /** Adds the changes; a change that is still pending gets the newer content and the higher priority. */
    public void add(List<RecordedChange> changes, boolean baseline) {
        int priority = baseline ? 0 : 10;
        for (RecordedChange change : changes) {
            jdbc.update("""
                    insert into drift_pending_change(change_id, source_id, payload, priority)
                    values (?, ?, ?::jsonb, ?)
                    on conflict (change_id) do update
                       set payload = excluded.payload,
                           priority = greatest(drift_pending_change.priority, excluded.priority)
                    """, change.id(), change.source().value(), json.writeValueAsString(change), priority);
        }
    }

    /** The bundle window of the source: a running window is reused, an expired one starts again at {@code now}. */
    public Bundle bundle(SourceId source, Instant now) {
        OffsetDateTime start = now.atOffset(ZoneOffset.UTC);
        OffsetDateTime end = now.plusSeconds(300).atOffset(ZoneOffset.UTC);
        jdbc.update("insert into drift_bundle(source_id, window_started, window_ends) values (?, ?, ?) on conflict do nothing",
                source.value(), start, end);
        int advanced = jdbc.update("update drift_bundle set window_started = ?, window_ends = ? where source_id = ? and window_ends <= ?",
                start, end, source.value(), start);
        if (advanced == 1) {
            return new Bundle(start.toInstant(), end.toInstant());
        }
        return Objects.requireNonNull(jdbc.queryForObject(
                "select window_started, window_ends from drift_bundle where source_id = ?",
                (rs, row) -> new Bundle(rs.getTimestamp(1).toInstant(), rs.getTimestamp(2).toInstant()),
                source.value()));
    }

    /** Pending change ids of the source, new changes before the baseline. */
    public List<Long> pendingIds(SourceId source) {
        return jdbc.query(
                "select change_id from drift_pending_change where source_id = ? order by priority desc, created_at, change_id",
                (rs, row) -> rs.getLong(1), source.value());
    }

    /**
     * Locks one pending change until the transaction ends. Empty when it is gone or another job holds it: two jobs for
     * one source never analyse or charge the same change.
     */
    public Optional<Locked> lock(long id) {
        return jdbc.query("""
                        select payload::text, budget_charged from drift_pending_change
                        where change_id = ? for update skip locked
                        """,
                (rs, row) -> new Locked(json.readValue(rs.getString(1), RecordedChange.class), rs.getBoolean(2)), id)
                .stream().findFirst();
    }

    public void markCharged(long id) {
        jdbc.update("update drift_pending_change set budget_charged = true where change_id = ?", id);
    }

    public void remove(long id) { jdbc.update("delete from drift_pending_change where change_id = ?", id); }

    public void clearBundleIfEmpty(SourceId source) {
        jdbc.update("delete from drift_bundle where source_id = ? and not exists (select 1 from drift_pending_change where source_id = ?)",
                source.value(), source.value());
    }

    /** True when the last completed check of this change saw exactly this content. */
    public boolean checkedUnchanged(long id, String contentHash) {
        return !jdbc.queryForList("select 1 from drift_checked_change where change_id = ? and content_hash = ?",
                Integer.class, id, contentHash).isEmpty();
    }

    public void markChecked(RecordedChange change, String contentHash, Instant at) {
        jdbc.update("""
                insert into drift_checked_change(change_id, source_id, content_hash, payload, checked_at)
                values (?, ?, ?, ?::jsonb, ?)
                on conflict (change_id) do update
                   set content_hash = excluded.content_hash, payload = excluded.payload, checked_at = excluded.checked_at
                """, change.id(), change.source().value(), contentHash, json.writeValueAsString(change), Timestamp.from(at));
    }

    /**
     * Keeps a change that could not be searched, so the next vault state queues it again. The empty hash never equals
     * a real content hash, so the change is not taken for checked and a new recording of it is checked as usual.
     */
    public void park(RecordedChange change, Instant at) {
        jdbc.update("""
                insert into drift_checked_change(change_id, source_id, content_hash, payload, checked_at)
                values (?, ?, '', ?::jsonb, ?)
                on conflict (change_id) do update
                   set content_hash = '', payload = excluded.payload, checked_at = excluded.checked_at
                """, change.id(), change.source().value(), json.writeValueAsString(change), Timestamp.from(at));
    }

    /**
     * Queues the changes of all open findings again and forgets their hashes, so the next check really asks the model.
     * Returns the sources that got pending changes.
     */
    public List<SourceId> requeueOpenFindings() {
        return jdbc.query("""
                        with open as (
                          select distinct c.change_id, c.source_id, c.payload
                          from drift_checked_change c
                          join drift_finding f on f.change_id = c.change_id
                          where f.status in ('OFFEN', 'IN_BEARBEITUNG')
                        ), forgotten as (
                          delete from drift_checked_change c using open o where c.change_id = o.change_id
                          returning c.change_id
                        ), queued as (
                          insert into drift_pending_change(change_id, source_id, payload, priority)
                          select change_id, source_id, payload, 10 from open
                          on conflict (change_id) do nothing
                          returning source_id
                        )
                        select distinct source_id from open
                        """, (rs, row) -> new SourceId(rs.getLong(1)));
    }
}
