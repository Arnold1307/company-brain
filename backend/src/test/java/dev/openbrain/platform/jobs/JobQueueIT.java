package dev.openbrain.platform.jobs;

import static org.assertj.core.api.Assertions.assertThat;

import dev.openbrain.PostgresTestBase;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicReference;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

@Import(JobQueueIT.Config.class)
@TestPropertySource(properties = "open-brain.jobs.enabled=false")
class JobQueueIT extends PostgresTestBase {

    record Ping(String id) {}

    static final class MutableClock extends Clock {
        private final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-11-05T08:00:00Z"));

        void plus(Duration d) {
            now.updateAndGet(i -> i.plus(d));
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now.get();
        }
    }

    /** Records every call; the handlers can be told to fail or to ask for a later retry. */
    static final class Recorder {
        final ConcurrentLinkedQueue<String> calls = new ConcurrentLinkedQueue<>();
        volatile boolean failAlways;
        volatile @Nullable Instant retryAt;
        volatile long workMillis;

        void reset() {
            calls.clear();
            failAlways = false;
            retryAt = null;
            workMillis = 0;
        }
    }

    static final class RecordingHandler implements JobHandler<Ping> {
        private final String type;
        private final Recorder recorder;

        RecordingHandler(String type, Recorder recorder) {
            this.type = type;
            this.recorder = recorder;
        }

        @Override
        public String type() {
            return type;
        }

        @Override
        public Class<Ping> payloadType() {
            return Ping.class;
        }

        @Override
        public void handle(Ping payload) throws Exception {
            recorder.calls.add(payload.id());
            if (recorder.workMillis > 0) {
                Thread.sleep(recorder.workMillis);
            }
            if (recorder.failAlways) {
                throw new IllegalStateException("boom " + payload.id());
            }
            Instant at = recorder.retryAt;
            if (at != null) {
                recorder.retryAt = null;
                throw new RetryLater(at);
            }
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Config {
        @Bean
        @Primary
        MutableClock testClock() {
            return new MutableClock();
        }

        @Bean
        Recorder recorder() {
            return new Recorder();
        }

        @Bean
        JobHandler<Ping> syncHandler(Recorder r) {
            return new RecordingHandler("test-sync", r);
        }

        @Bean
        JobHandler<Ping> dHandler(Recorder r) {
            return new RecordingHandler("d", r);
        }
    }

    @Autowired JobQueue queue;
    @Autowired JobWorker worker;
    @Autowired Recorder handler;
    @Autowired MutableClock clock;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void clean() {
        jdbc.update("delete from job");
        handler.reset();
    }

    private void enqueue(String type, String key) {
        queue.enqueue(type, key, new Ping(key), clock.instant(), 0);
    }

    /** Runs the jobs that are due now; the clock stays where it is. */
    private int drain() {
        int ran = 0;
        while (worker.runOnce()) {
            ran++;
        }
        return ran;
    }

    /** Runs everything, moving the clock a day forward after each pass, so backoff does not matter. */
    private void drainWithTimeTravel() {
        for (int i = 0; i < 20; i++) {
            drain();
            clock.plus(Duration.ofDays(1));
        }
    }

    private String status() {
        return Objects.requireNonNull(jdbc.queryForObject("select status from job", String.class));
    }

    private int attempts() {
        return Objects.requireNonNull(jdbc.queryForObject("select attempts from job", Integer.class));
    }

    private String lastError() {
        return Objects.requireNonNull(jdbc.queryForObject("select last_error from job", String.class));
    }

    private Instant notBefore() {
        return Objects.requireNonNull(jdbc.queryForObject("select not_before from job", java.sql.Timestamp.class))
                .toInstant();
    }

    @Test
    void sameIdempotencyKeyRunsOnce() {
        enqueue("test-sync", "1:abc");
        enqueue("test-sync", "1:abc");
        drain();
        enqueue("test-sync", "1:abc"); // also after it finished
        drain();
        assertThat(handler.calls).hasSize(1);
        assertThat(jdbc.queryForObject("select count(*) from job", Integer.class)).isEqualTo(1);
    }

    @Test
    void failedKeyCanBeEnqueuedAgainAndRunsAgain() {
        handler.failAlways = true;
        enqueue("test-sync", "f");
        drainWithTimeTravel();
        assertThat(status()).isEqualTo("FAILED");
        assertThat(handler.calls).hasSize(5);

        handler.failAlways = false;
        enqueue("test-sync", "f");
        assertThat(status()).isEqualTo("QUEUED");
        assertThat(attempts()).isZero();
        drain();
        assertThat(status()).isEqualTo("DONE");
        assertThat(handler.calls).hasSize(6);
    }

    @Test
    void queuedAndRunningDuplicatesStayNoOps() {
        enqueue("test-sync", "q");
        jdbc.update("update job set last_error = 'keep', attempts = 2");
        enqueue("test-sync", "q");
        assertThat(attempts()).isEqualTo(2);
        assertThat(lastError()).isEqualTo("keep");
        jdbc.update("update job set status = 'RUNNING'");
        enqueue("test-sync", "q");
        assertThat(status()).isEqualTo("RUNNING");
    }

    @Test
    void sameKeyInOtherTypeIsAnotherJob() {
        enqueue("test-sync", "k");
        enqueue("d", "k");
        drain();
        assertThat(handler.calls).hasSize(2);
    }

    @Test
    void twoWorkersDoNotShareAJob() throws Exception {
        handler.workMillis = 5;
        for (int i = 0; i < 50; i++) {
            enqueue("test-sync", "p" + i);
        }
        List<Thread> threads = new ArrayList<>();
        for (int w = 0; w < 4; w++) {
            threads.add(Thread.ofVirtual().start(() -> {
                while (worker.runOnce()) {
                    // keep claiming until nothing is due
                }
            }));
        }
        for (Thread t : threads) {
            t.join();
        }
        assertThat(handler.calls).hasSize(50);
        assertThat(handler.calls.stream().distinct().count()).isEqualTo(50);
        assertThat(jdbc.queryForObject("select count(*) from job where status = 'DONE'", Integer.class))
                .isEqualTo(50);
    }

    @Test
    void failedJobRetriesWithBackoffThenFails() {
        handler.failAlways = true;
        enqueue("test-sync", "x");
        Instant start = clock.instant();

        assertThat(worker.runOnce()).isTrue();
        assertThat(status()).isEqualTo("QUEUED");
        Instant first = notBefore();
        assertThat(first).isAfter(start);
        assertThat(worker.runOnce()).as("not due during backoff").isFalse();

        clock.plus(Duration.between(start, first));
        assertThat(worker.runOnce()).isTrue();
        Instant second = notBefore();
        assertThat(Duration.between(first, second)).isGreaterThan(Duration.between(start, first));

        drainWithTimeTravel();
        assertThat(status()).isEqualTo("FAILED");
        assertThat(attempts()).isEqualTo(5);
        assertThat(handler.calls).hasSize(5);
        assertThat(lastError()).contains("boom x");
    }

    @Test
    void retryLaterMovesTheJobWithoutCountingAnAttempt() {
        Instant later = clock.instant().plus(Duration.ofHours(2));
        handler.retryAt = later;
        enqueue("test-sync", "r");

        assertThat(worker.runOnce()).isTrue();
        assertThat(status()).isEqualTo("QUEUED");
        assertThat(attempts()).isZero();
        assertThat(notBefore()).isEqualTo(later);
        assertThat(worker.runOnce()).isFalse();

        clock.plus(Duration.ofHours(2));
        assertThat(worker.runOnce()).isTrue();
        assertThat(status()).isEqualTo("DONE");
        assertThat(attempts()).isEqualTo(1);
    }

    @Test
    void jobOfUnknownTypeFailsInsteadOfBlockingTheQueue() {
        enqueue("nobody-handles-this", "u");
        enqueue("test-sync", "ok");
        drainWithTimeTravel();
        assertThat(handler.calls).containsExactly("ok");
        assertThat(jdbc.queryForObject("select status from job where type = 'nobody-handles-this'", String.class))
                .isEqualTo("FAILED");
    }

    @Test
    void runningJobsAreRequeuedOnStartup() {
        jdbc.update("""
                insert into job (type, idempotency_key, payload, status, priority, attempts, not_before, created_at, updated_at)
                values ('test-sync', 'r1', '{"id":"r1"}', 'RUNNING', 0, 1, now(), now(), now())
                """);
        int n = queue.requeueInterrupted();
        assertThat(n).isEqualTo(1);
        assertThat(status()).isEqualTo("QUEUED");
        assertThat(lastError()).contains("interrupted by restart");
        clock.plus(Duration.ofDays(1)); // the row was written with the database clock
        drain();
        assertThat(handler.calls).containsExactly("r1");
    }

    @Test
    void interruptedJobWithNoAttemptsLeftFailsForGood() {
        jdbc.update("""
                insert into job (type, idempotency_key, payload, status, priority, attempts, not_before, created_at, updated_at)
                values ('test-sync', 'r2', '{"id":"r2"}', 'RUNNING', 0, 5, now(), now(), now())
                """);
        queue.requeueInterrupted();
        assertThat(status()).isEqualTo("FAILED");
        assertThat(lastError()).contains("interrupted by restart");
    }

    @Test
    void higherPriorityRunsFirst() {
        queue.enqueue("d", "low", new Ping("low"), clock.instant(), 0);
        queue.enqueue("d", "high", new Ping("high"), clock.instant(), 10);
        assertThat(worker.runOnce()).isTrue();
        assertThat(handler.calls).containsExactly("high");
    }

    @Test
    void notBeforeIsRespected() {
        queue.enqueue("test-sync", "later", new Ping("later"), clock.instant().plus(Duration.ofMinutes(5)), 0);
        drain();
        assertThat(handler.calls).isEmpty();
        clock.plus(Duration.ofMinutes(5));
        drain();
        assertThat(handler.calls).containsExactly("later");
    }
}
