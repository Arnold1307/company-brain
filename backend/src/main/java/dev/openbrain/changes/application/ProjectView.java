package dev.openbrain.changes.application;

import dev.openbrain.catalog.SourceId;

public record ProjectView(SourceId id, String name, String path) {}
