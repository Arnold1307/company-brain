package dev.openbrain.knowledge;

import java.util.List;

/** A heading-delimited part of a document; {@code contentHash} decides whether an existing embedding is reused. */
public record SectionInput(List<String> headingPath, String anchor, String text, String contentHash) {

    public SectionInput {
        headingPath = List.copyOf(headingPath);
    }
}
