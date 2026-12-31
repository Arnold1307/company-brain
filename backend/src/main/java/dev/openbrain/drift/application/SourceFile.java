package dev.openbrain.drift.application;

import dev.openbrain.catalog.SourceId;

/** A source plus an optional repository-relative document path from finding evidence. */
public record SourceFile(SourceId source, String path) {}
