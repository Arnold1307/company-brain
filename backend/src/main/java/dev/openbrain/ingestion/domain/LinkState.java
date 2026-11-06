package dev.openbrain.ingestion.domain;

/** Outcome of resolving a wikilink against the vault's files. */
public enum LinkState {
    RESOLVED,
    AMBIGUOUS,
    DEAD
}
