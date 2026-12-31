package dev.openbrain.platform.jobs;

/**
 * Does the work of one kind of job. Register an implementation as a Spring bean; the worker finds it by {@link #type()}.
 * Throw {@link RetryLater} to postpone without using up an attempt, any other exception to count a failed attempt.
 */
public interface JobHandler<P> {

    String type();

    Class<P> payloadType();

    void handle(P payload) throws Exception;
}
