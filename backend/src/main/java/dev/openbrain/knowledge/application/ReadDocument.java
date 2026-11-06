package dev.openbrain.knowledge.application;

import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.identity.AccessScope;
import dev.openbrain.knowledge.application.port.KnowledgeStore;
import org.jspecify.annotations.Nullable;

/** Reads one document of the active snapshot of a source and ref, within the reader's scope. */
public class ReadDocument {

    private final KnowledgeStore store;

    public ReadDocument(KnowledgeStore store) {
        this.store = store;
    }

    /**
     * {@code ref} null reads the default state of the source kind: MAIN for the vault, LIVE for a project. Throws
     * {@link DocumentNotFound} when the document is missing or its source not readable (the same answer).
     */
    public DocumentView read(AccessScope scope, SourceId source, String path, @Nullable RefKind ref) {
        return store.findDocument(scope, source, path, ref).orElseThrow(DocumentNotFound::new);
    }
}
