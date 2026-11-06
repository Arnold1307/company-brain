package dev.openbrain.drift.domain;

import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;

public record Quote(SourceId source, String path, RefKind ref, String commit, String text) implements Evidence {}
