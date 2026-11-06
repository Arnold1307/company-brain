package dev.openbrain.ingestion.domain;

import org.jspecify.annotations.Nullable;

/** A wikilink as written in a note; {@code target} is empty for links within the same note. */
public record RawLink(String target, @Nullable String heading, @Nullable String alias, boolean embed) {}
