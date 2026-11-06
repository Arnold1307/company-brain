package dev.openbrain.catalog;

/** Which state of a source: the vault has only {@code MAIN}, a project has {@code DEVELOP} and {@code LIVE}. */
public enum RefKind {
    MAIN,
    DEVELOP,
    LIVE
}
