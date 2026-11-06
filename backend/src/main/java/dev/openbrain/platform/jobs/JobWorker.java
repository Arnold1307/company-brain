package dev.openbrain.platform.jobs;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Runs the queued jobs on virtual threads (default 2 in parallel, {@code open-brain.jobs.concurrency}). At startup it
 * first re-queues jobs a dead process left RUNNING. On shutdown it lets running jobs finish, then interrupts them and
 * gives the attempt back.
 */
@Component
public class JobWorker implements SmartLifecycle {

    private static final Logger LOG = LoggerFactory.getLogger(JobWorker.class);
    private static final Duration GRACE = Duration.ofSeconds(30);

    private final JobQueue queue;
    private final JsonMapper json;
    private final Clock clock;
    private final Map<String, JobHandler<?>> handlers = new HashMap<>();
    private final int concurrency;
    private final boolean enabled;
    private final Duration pollInterval;
    private final List<Thread> threads = new ArrayList<>();
    private volatile boolean running;

    JobWorker(
            JobQueue queue,
            List<JobHandler<?>> handlers,
            JsonMapper json,
            Clock clock,
            @Value("${open-brain.jobs.concurrency:2}") int concurrency,
            @Value("${open-brain.jobs.enabled:true}") boolean enabled,
            @Value("${open-brain.jobs.poll-interval:1s}") Duration pollInterval) {
        this.queue = queue;
        this.json = json;
        this.clock = clock;
        this.concurrency = concurrency;
        this.enabled = enabled;
        this.pollInterval = pollInterval;
        for (JobHandler<?> handler : handlers) {
            if (this.handlers.put(handler.type(), handler) != null) {
                throw new IllegalStateException("Two job handlers for type " + handler.type());
            }
        }
    }

    /** Claims and runs one job. Returns false when nothing was due. */
    boolean runOnce() {
        Optional<JobQueue.Claimed> claimed = queue.claim();
        if (claimed.isEmpty()) {
            return false;
        }
        JobQueue.Claimed job = claimed.get();
        try {
            run(job);
            queue.done(job);
        } catch (RetryLater later) {
            withoutInterrupt(() -> queue.postponed(job, later.at()));
        } catch (InterruptedException e) {
            withoutInterrupt(() -> queue.postponed(job, clock.instant()));
            Thread.currentThread().interrupt();
        } catch (Exception | Error e) {
            LOG.warn("Job {} ({}) failed on attempt {}", job.id(), job.type(), job.attempts(), e);
            withoutInterrupt(() -> queue.failed(job, e));
        }
        return true;
    }

    /** A pending interrupt would make the JDBC write fail; clear it for the write and restore it afterwards. */
    private static void withoutInterrupt(Runnable write) {
        boolean interrupted = Thread.interrupted();
        try {
            write.run();
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private <P> void run(JobQueue.Claimed job) throws Exception {
        @SuppressWarnings("unchecked")
        JobHandler<P> handler = (JobHandler<P>) handlers.get(job.type());
        if (handler == null) {
            throw new IllegalStateException("No handler for job type " + job.type());
        }
        handler.handle(json.readValue(job.payload(), handler.payloadType()));
    }

    @Override
    public synchronized void start() {
        if (!enabled || running) {
            return;
        }
        int recovered = queue.requeueInterrupted();
        if (recovered > 0) {
            LOG.warn("{} jobs were running when the last process stopped and are handled again", recovered);
        }
        running = true;
        for (int i = 0; i < concurrency; i++) {
            threads.add(Thread.ofVirtual().name("job-worker-" + i).start(this::loop));
        }
    }

    private void loop() {
        while (running) {
            try {
                if (!runOnce()) {
                    Thread.sleep(pollInterval);
                }
            } catch (InterruptedException e) {
                return;
            } catch (RuntimeException | Error e) {
                // the database is unreachable or similar: keep the worker alive and try again
                LOG.error("Job worker could not reach the queue", e);
                try {
                    Thread.sleep(pollInterval);
                } catch (InterruptedException stop) {
                    return;
                }
            }
        }
    }

    @Override
    public synchronized void stop() {
        running = false;
        long deadline = System.nanoTime() + GRACE.toNanos();
        for (Thread thread : threads) {
            try {
                thread.join(Duration.ofNanos(Math.max(deadline - System.nanoTime(), 1)));
                if (thread.isAlive()) {
                    thread.interrupt();
                    thread.join(Duration.ofSeconds(5));
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                thread.interrupt();
            }
        }
        threads.clear();
    }

    @Override
    public boolean isRunning() {
        return running;
    }
}
