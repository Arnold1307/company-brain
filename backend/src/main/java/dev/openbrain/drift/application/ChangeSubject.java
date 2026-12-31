package dev.openbrain.drift.application;

import dev.openbrain.catalog.SourceId;
import dev.openbrain.catalog.RefKind;

/** A source change to compare with the vault; mapped is set by FindCandidates. */
public record ChangeSubject(long id, SourceId source, String kind, RefKind ref, String commit,
        String path, String text, String category, boolean mapped) {
    public ChangeSubject withMapped(boolean value) {
        return new ChangeSubject(id, source, kind, ref, commit, path, text, category, value);
    }
}
