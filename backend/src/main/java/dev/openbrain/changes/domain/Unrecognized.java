package dev.openbrain.changes.domain;

public record Unrecognized(String content) implements ChangelogParseResult {}
