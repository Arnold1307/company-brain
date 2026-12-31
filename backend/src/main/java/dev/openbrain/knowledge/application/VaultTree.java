package dev.openbrain.knowledge.application;

import java.util.List;

/** All notes of the active vault snapshot, ordered by path; the folders follow from the paths. */
public record VaultTree(List<NoteEntry> notes) {

    public VaultTree {
        notes = List.copyOf(notes);
    }
}
