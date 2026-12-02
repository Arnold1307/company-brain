package dev.openbrain.docgen.domain;

/** Lifecycle status of a documentation generation run. */
public enum DocRunStatus {
    QUEUED,
    RUNNING,
    DONE,
    FAILED
}
