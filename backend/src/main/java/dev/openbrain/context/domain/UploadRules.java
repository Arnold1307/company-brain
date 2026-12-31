package dev.openbrain.context.domain;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.jspecify.annotations.Nullable;
import java.util.Set;

/** Limits for Ad-hoc-Uploads: size and content type are checked before anything is stored. */
public final class UploadRules {
    public static final long MAX_BYTES = 10L * 1024 * 1024;
    public static final Set<String> CONTENT_TYPES = Set.of(
            "text/plain", "text/markdown", "application/json", "application/pdf");

    private UploadRules() {}

    /** Returns the file name without any directory part; refuses an empty name. */
    public static String fileName(@Nullable String raw) {
        if (raw == null || raw.isBlank()) throw new InvalidUpload("Dateiname fehlt.");
        String name = raw.replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1).strip();
        if (name.isEmpty() || name.equals(".") || name.equals("..")) throw new InvalidUpload("Dateiname ist ungültig.");
        if (name.length() > 500) throw new InvalidUpload("Dateiname ist zu lang.");
        return name;
    }

    public static String contentType(@Nullable String raw) {
        String type = raw == null ? "" : raw.split(";", 2)[0].strip().toLowerCase(Locale.ROOT);
        if (!CONTENT_TYPES.contains(type)) throw new InvalidUpload("Dateityp wird nicht unterstützt.");
        return type;
    }

    public static void checkSize(long bytes) {
        if (bytes <= 0) throw new InvalidUpload("Datei ist leer.");
        if (bytes > MAX_BYTES) throw new InvalidUpload("Datei ist größer als 10 MB.");
    }

    /** Strict UTF-8 decoding: binary content in a text upload is refused. */
    public static String utf8Text(byte[] content) {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(content)).toString();
        } catch (CharacterCodingException notText) {
            throw new InvalidUpload("Textdatei ist nicht als UTF-8 lesbar.");
        }
    }

    public static final class InvalidUpload extends RuntimeException {
        public InvalidUpload(String message) { super(message); }
    }
}
