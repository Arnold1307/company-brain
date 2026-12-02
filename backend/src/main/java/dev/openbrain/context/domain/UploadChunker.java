package dev.openbrain.context.domain;

import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** Splits extracted upload text into bounded, overlapping chunks for full-text indexing. */
public final class UploadChunker {
    public static final int DEFAULT_MAX_CHARS = 1200;
    public static final int DEFAULT_OVERLAP_CHARS = 120;

    private UploadChunker() {}

    /** Splits {@code text} using {@link #DEFAULT_MAX_CHARS} and {@link #DEFAULT_OVERLAP_CHARS}. */
    public static List<String> chunk(@Nullable String text) {
        return chunk(text, DEFAULT_MAX_CHARS, DEFAULT_OVERLAP_CHARS);
    }

    /** Splits {@code text} into non-blank chunks of at most {@code maxChars} characters with bounded overlap. */
    public static List<String> chunk(@Nullable String text, int maxChars, int overlapChars) {
        if (maxChars <= 0) {
            throw new IllegalArgumentException("maxChars muss positiv sein.");
        }
        if (overlapChars < 0 || overlapChars >= maxChars) {
            throw new IllegalArgumentException("overlapChars muss zwischen 0 und maxChars - 1 liegen.");
        }
        if (text == null || text.isBlank()) {
            return List.of();
        }
        String normalized = text.replace("\r\n", "\n").replace('\r', '\n').strip();
        if (normalized.isEmpty()) {
            return List.of();
        }
        if (normalized.length() <= maxChars) {
            return List.of(normalized);
        }

        List<String> chunks = new ArrayList<>();
        int start = 0;
        int len = normalized.length();
        while (start < len) {
            int rawEnd = Math.min(len, start + maxChars);
            int end = rawEnd;
            if (rawEnd < len) {
                int minBreak = start + Math.max(1, maxChars / 2);
                int nl = normalized.lastIndexOf('\n', rawEnd);
                int ws = normalized.lastIndexOf(' ', rawEnd);
                int split = Math.max(nl, ws);
                if (split >= minBreak) {
                    end = split;
                }
            }
            String piece = normalized.substring(start, end).strip();
            if (!piece.isEmpty()) {
                chunks.add(piece);
            }
            if (end >= len) {
                break;
            }
            int nextStart = Math.max(start + 1, end - overlapChars);
            while (nextStart < len && Character.isWhitespace(normalized.charAt(nextStart))) {
                nextStart++;
            }
            start = nextStart;
        }
        return List.copyOf(chunks);
    }
}
