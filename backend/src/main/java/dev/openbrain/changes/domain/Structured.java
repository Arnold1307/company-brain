package dev.openbrain.changes.domain;

import java.util.List;

public record Structured(List<ChangelogEntry> entries) implements ChangelogParseResult {
    public Structured {
        entries = List.copyOf(entries);
    }
}
