package dev.openbrain.assistant.domain;

import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;

public record Citation(String id, SourceId source, String path, String anchor, RefKind ref, String commit,
        boolean notLive) {}
