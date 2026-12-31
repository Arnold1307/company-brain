package dev.openbrain.assistant.application;

import dev.openbrain.catalog.SourceId;
import java.util.Collection;
import java.util.Set;

/** Server-loaded page text and the sources it was read from; an answer that used it depends on those sources. */
public record PageContext(String text, Set<SourceId> sources) {
    public static final PageContext NONE = new PageContext("", Set.of());

    public PageContext {
        text = text == null ? "" : text;
        sources = Set.copyOf(sources);
    }

    static PageContext of(String text, Collection<SourceId> sources) {
        return text == null || text.isBlank() ? NONE : new PageContext(text, Set.copyOf(sources));
    }
}
