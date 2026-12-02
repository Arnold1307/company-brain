package dev.openbrain.docgen.application;

/** Payload for queued documentation generation jobs. */
public record DocRunJobPayload(long runId) {

    public static final String TYPE = "docgen";
}
