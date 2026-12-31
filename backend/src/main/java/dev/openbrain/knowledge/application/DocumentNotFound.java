package dev.openbrain.knowledge.application;

/**
 * The document does not exist or the person may not read its source. Both cases are one and the same answer, so the
 * existence of a foreign source's content is never revealed.
 */
public final class DocumentNotFound extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public DocumentNotFound() {
        super("document not found");
    }
}
