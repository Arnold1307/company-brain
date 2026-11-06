package dev.openbrain.assistant.application;

public final class TranslationUnavailable {
    private TranslationUnavailable() {}

    public static final class ChangeNotReadable extends RuntimeException {
        public ChangeNotReadable() { super("Änderung nicht gefunden"); }
    }

    public static final class AiUnavailable extends RuntimeException {
        public AiUnavailable() { super("KI-Dienst ist derzeit nicht verfügbar"); }
    }
}
