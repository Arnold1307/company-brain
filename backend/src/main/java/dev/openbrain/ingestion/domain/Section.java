package dev.openbrain.ingestion.domain;

import java.util.List;

/** A heading-delimited part of a note; {@code contentHash} is SHA-256 hex of the normalised text. */
public record Section(List<String> headingPath, String anchor, String text, String contentHash) {}
