package dev.openbrain.catalog;

/** Identifies a source (vault or project) by id and GitLab project path. */
public record SourceRef(SourceId id, SourceKind kind, String project) {}
