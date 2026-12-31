package dev.openbrain.changes.domain;

public sealed interface ChangelogParseResult permits Structured, Unrecognized {}
