package dev.openbrain.platform.jobs;

import dev.openbrain.platform.LogSanitizer;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Jobs in PostgreSQL. {@code (type, idempotencyKey)} is unique: a second enqueue of the same work is ignored, also after
 * the first one finished. Claiming uses {@code FOR UPDATE SKIP LOCKED}, so two workers never get the same job.
 */
@Component
public class JobQueue {

    static final int MAX_ATTEMPTS = 5;
    private static final Duration BACKOFF_BASE = Duration.ofSeconds(30);
    private static final Duration BACKOFF_MAX = Duration.ofHours(1);
    private static final int MAX_ERROR_LENGTH = 2000;
    static final String INTERRUPTED = "interrupted by restart";

    /** A claimed job: already RUNNING, {@code attempts} includes the current run. */
    record Claimed(long id, String type, String payload, int attempts) {}

    private final JdbcTemplate jdbc;
    private final JsonMapper json;
    private final Clock clock;

    JobQueue(JdbcTemplate jdbc, JsonMapper json, Clock clock) {
        this.jdbc = jdbc;
        this.json = json;
        this.clock = clock;
    }

    /**
     * Adds a job unless one with the same type and key is QUEUED, RUNNING or DONE (those are no-ops). A FAILED one is
     * queued again with fresh attempts. It runs at {@code notBefore} or later; a higher {@code priority} runs first.
     * Returns nothing: callers do not need to know whether a job was added.
     */
    public void enqueue(String type, String idempotencyKey, Object payload, Instant notBefore, int priority) {
        OffsetDateTime now = now();
        jdbc.update("""
                insert into job (type, idempotency_key, payload, status, priority, attempts, not_before, created_at, updated_at)
                values (?, ?, ?::jsonb, 'QUEUED', ?, 0, ?, ?, ?)
                on conflict (type, idempotency_key) do update
                   set status = 'QUEUED', attempts = 0, not_before = excluded.not_before, last_error = null,
                       updated_at = excluded.updated_at
                   where job.status = 'FAILED'
                """,
                type, idempotencyKey, json.writeValueAsString(payload), priority, utc(notBefore), now, now);
    }

    /** Raises a queued job's priority without changing its payload or bundle deadline. */
    public void promote(String type, String idempotencyKey, int priority) {
        jdbc.update("update job set priority = greatest(priority, ?), updated_at = ? where type = ? and idempotency_key = ? and status = 'QUEUED'",
                priority, now(), type, idempotencyKey);
    }

    /** Takes the next due job and marks it RUNNING in one statement; empty when nothing is due. */
    Optional<Claimed> claim() {
        OffsetDateTime now = now();
        List<Claimed> claimed = jdbc.query("""
                update job set status = 'RUNNING', attempts = attempts + 1, started_at = ?, updated_at = ?
                where status = 'QUEUED' and id = (
                    select id from job
                    where status = 'QUEUED' and not_before <= ?
                    order by priority desc, not_before, id
                    for update skip locked
                    limit 1)
                returning id, type, payload::text, attempts
                """,
                (rs, i) -> new Claimed(rs.getLong("id"), rs.getString("type"), rs.getString("payload"), rs.getInt("attempts")),
                now, now, now);
        return claimed.stream().findFirst();
    }

    void done(Claimed job) {
        jdbc.update("update job set status = 'DONE', last_error = null, updated_at = ? where id = ?", now(), job.id());
    }

    /** Counts the attempt as failed: back to the queue after an exponential backoff, or FAILED when none is left. */
    void failed(Claimed job, Throwable error) {
        String message = LogSanitizer.clean(error.getClass().getSimpleName() + ": " + error.getMessage());
        if (message.length() > MAX_ERROR_LENGTH) {
            message = message.substring(0, MAX_ERROR_LENGTH);
        }
        if (job.attempts() >= MAX_ATTEMPTS) {
            jdbc.update("update job set status = 'FAILED', last_error = ?, updated_at = ? where id = ?",
                    message, now(), job.id());
            return;
        }
        Instant next = clock.instant().plus(backoff(job.attempts()));
        jdbc.update("update job set status = 'QUEUED', last_error = ?, not_before = ?, updated_at = ? where id = ?",
                message, utc(next), now(), job.id());
    }

    /** Puts the job back for {@code at} and gives the attempt back (RetryLater, or a worker that is shutting down). */
    void postponed(Claimed job, Instant at) {
        jdbc.update("update job set status = 'QUEUED', attempts = attempts - 1, not_before = ?, updated_at = ? where id = ?",
                utc(at), now(), job.id());
    }

    /** Delay before the next try after the {@code attempts}-th failure: 30 s, 1 min, 2 min, 4 min ... at most 1 h. */
    static Duration backoff(int attempts) {
        long factor = 1L << Math.min(Math.max(attempts - 1, 0), 20);
        Duration delay = BACKOFF_BASE.multipliedBy(factor);
        return delay.compareTo(BACKOFF_MAX) > 0 ? BACKOFF_MAX : delay;
    }

    /**
     * Startup recovery: jobs still RUNNING belong to a process that died. They go back to QUEUED, or to FAILED when
     * their attempts are used up (so a job that kills the process cannot loop forever). Returns the number touched.
     */
    public int requeueInterrupted() {
        OffsetDateTime now = now();
        return jdbc.update("""
                update job set
                    status = case when attempts >= ? then 'FAILED' else 'QUEUED' end,
                    last_error = ?, not_before = ?, updated_at = ?
                where status = 'RUNNING'
                """,
                MAX_ATTEMPTS, INTERRUPTED, now, now);
    }

    private OffsetDateTime now() {
        return utc(clock.instant());
    }

    private static OffsetDateTime utc(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }
}
