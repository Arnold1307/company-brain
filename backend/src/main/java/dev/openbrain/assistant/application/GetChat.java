package dev.openbrain.assistant.application;

import dev.openbrain.assistant.application.port.ChatRepository;
import dev.openbrain.identity.AccessScope;
import dev.openbrain.identity.UserId;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;

@Service
public class GetChat {
    public static final String UNAVAILABLE = "Diese Antwort ist nicht mehr verfügbar.";
    private final ChatRepository chats;
    public GetChat(ChatRepository chats) { this.chats = chats; }

    public Optional<ChatView> get(ChatId id, UserId owner, AccessScope scope) {
        return chats.find(id, owner).map(chat -> new ChatView(chat.id(), chat.createdAt(), chat.messages().stream()
                .map(message -> {
                    boolean revoked = message.role().equals("assistant") && !message.citations().isEmpty()
                            && !scope.canReadAll(message.citations().stream().map(Citation -> Citation.source()).toList());
                    return revoked ? new ChatMessageView(message.id(), message.role(), UNAVAILABLE, message.mode(),
                            List.of(), true, message.createdAt()) : message;
                }).toList()));
    }
}
