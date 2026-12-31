package dev.openbrain.platform.ai;

/**
 * The model answered, but its output is not the requested structure (for example invalid JSON). Not an outage: a retry
 * with the same input would most likely fail the same way. Never includes the model output or the prompt.
 */
public final class AiInvalidOutputException extends RuntimeException {
    public AiInvalidOutputException() { super("KI-Antwort hat ein ungültiges Format", null, false, false); }
}
