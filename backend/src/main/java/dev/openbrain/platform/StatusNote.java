package dev.openbrain.platform;

import dev.openbrain.catalog.SourceId;
import org.jspecify.annotations.Nullable;

/**
 * One line a module adds to the status page. {@code source} ties the note to a source: it is shown only to people who
 * may read that source; without a source it is shown to everyone. Notes state facts about operation (counts, states);
 * they never quote content of a source.
 */
public record StatusNote(@Nullable SourceId source, String area, String message) {}
