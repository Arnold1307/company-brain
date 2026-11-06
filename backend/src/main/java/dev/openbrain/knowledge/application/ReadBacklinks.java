package dev.openbrain.knowledge.application;

import dev.openbrain.identity.AccessScope;
import dev.openbrain.knowledge.application.port.KnowledgeStore;
import java.util.List;

/** The vault notes that link to a note. */
public class ReadBacklinks {

    private final KnowledgeStore store;

    public ReadBacklinks(KnowledgeStore store) {
        this.store = store;
    }

    /** Throws {@link DocumentNotFound} when the note is missing or the vault not readable (the same answer). */
    public List<NoteEntry> read(AccessScope scope, String path) {
        return store.backlinks(scope, path).orElseThrow(DocumentNotFound::new);
    }
}
