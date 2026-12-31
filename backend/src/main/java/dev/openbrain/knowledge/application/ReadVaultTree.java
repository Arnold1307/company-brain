package dev.openbrain.knowledge.application;

import dev.openbrain.identity.AccessScope;
import dev.openbrain.knowledge.application.port.KnowledgeStore;

/** Lists the notes of the vault for navigation; empty when the reader may not read the vault. */
public class ReadVaultTree {

    private final KnowledgeStore store;

    public ReadVaultTree(KnowledgeStore store) {
        this.store = store;
    }

    public VaultTree read(AccessScope scope) {
        return new VaultTree(store.vaultNotes(scope));
    }
}
