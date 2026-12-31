package dev.openbrain.assistant.application;

import dev.openbrain.assistant.domain.Citation;
import dev.openbrain.assistant.domain.Mode;
import dev.openbrain.catalog.SourceId;
import java.time.Instant;
import java.util.List;

/** One stored message. {@code sources} lists every source the message depends on, cited or not. */
public record ChatMessageView(long id, String role, String text, Mode mode, List<Citation> citations,
        List<SourceId> sources, boolean unavailable, Instant createdAt) {
    public ChatMessageView {
        citations = List.copyOf(citations);
        sources = List.copyOf(sources);
    }
}
