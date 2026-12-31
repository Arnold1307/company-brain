package dev.openbrain.drift.domain;

import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;

public record SourceRefKey(SourceId source, String path, RefKind ref) {}
