package dev.openbrain.assistant.application.port;

import dev.openbrain.assistant.application.ChatId;
import dev.openbrain.assistant.application.ChatMessageView;
import dev.openbrain.assistant.application.ChatView;
import dev.openbrain.assistant.domain.Citation;
import dev.openbrain.assistant.domain.Mode;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.identity.UserId;
import java.util.List;
import java.util.Optional;

public interface ChatRepository {
    ChatId create(UserId owner);
    void append(ChatId chat, UserId owner, String role, String text, Mode mode, List<Citation> citations);
    Optional<ChatView> find(ChatId chat, UserId owner);
    List<SourceId> citedSources(ChatId chat, UserId owner);
}
