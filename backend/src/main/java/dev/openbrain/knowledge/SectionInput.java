package dev.openbrain.knowledge;

import java.util.List;

/**
 * A heading-delimited part of a document; {@code contentHash} decides whether an existing embedding is reused.
 * {@code secretMasked} records that the text was changed by secret masking before it was stored, so the warning is
 * decided on the unmasked text.
 */
public record SectionInput(
        List<String> headingPath, String anchor, String text, String contentHash, boolean secretMasked) {

    public SectionInput(List<String> headingPath, String anchor, String text, String contentHash) {
        this(headingPath, anchor, text, contentHash, false);
    }

    public SectionInput {
        headingPath = List.copyOf(headingPath);
    }
}
