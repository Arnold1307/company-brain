package dev.openbrain.assistant.application;

import dev.openbrain.assistant.domain.Citation;
import dev.openbrain.assistant.domain.Mode;
import java.time.Instant;
import java.util.List;

public record ChatMessageView(long id, String role, String text, Mode mode, List<Citation> citations,
        boolean unavailable, Instant createdAt) {
    public ChatMessageView { citations = List.copyOf(citations); }
}
