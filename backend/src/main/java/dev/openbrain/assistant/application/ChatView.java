package dev.openbrain.assistant.application;

import java.time.Instant;
import java.util.List;

public record ChatView(ChatId id, Instant createdAt, List<ChatMessageView> messages) {
    public ChatView { messages = List.copyOf(messages); }
}
