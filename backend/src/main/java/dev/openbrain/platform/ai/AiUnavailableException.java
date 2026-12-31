package dev.openbrain.platform.ai;

/** Safe, provider-independent failure; intentionally never includes request or credential details. */
public final class AiUnavailableException extends RuntimeException {
    public AiUnavailableException() { super("KI-Dienst ist derzeit nicht verfügbar"); }
}
