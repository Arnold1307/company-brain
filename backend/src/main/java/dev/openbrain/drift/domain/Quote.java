package dev.openbrain.drift.domain;

import dev.openbrain.catalog.CommitSha;
import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;

public record Quote(SourceId source, String path, RefKind ref, CommitSha commit, String text) implements Evidence {
    public Quote(SourceId source, String path, RefKind ref, String commit, String text) {
        this(source, path, ref, new CommitSha(commit), text);
    }
}
