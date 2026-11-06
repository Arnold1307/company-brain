package dev.openbrain.changes.domain;

import java.time.LocalDate;
import java.util.Optional;

public record ChangelogEntry(
        Optional<String> version,
        Optional<LocalDate> statedDate,
        Category category,
        String text,
        String normalizedKey) {

    public enum Category {
        ADDED,
        CHANGED,
        DEPRECATED,
        REMOVED,
        FIXED,
        SECURITY,
        OTHER
    }
}
