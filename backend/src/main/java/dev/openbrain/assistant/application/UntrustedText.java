package dev.openbrain.assistant.application;

/**
 * Makes untrusted text (questions, vault text, finding text) harmless inside the prompt's data blocks. Every
 * '<' becomes '&lt;', so the text can never open or close a delimiter tag such as {@code </FRAGE>}.
 */
final class UntrustedText {
    private UntrustedText() {}

    static String escape(String text) {
        return text == null ? "" : text.replace("<", "&lt;");
    }
}
