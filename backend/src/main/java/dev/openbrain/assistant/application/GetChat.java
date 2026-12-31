package dev.openbrain.assistant.application;

import dev.openbrain.assistant.application.port.ChatRepository;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.identity.AccessScope;
import dev.openbrain.identity.UserId;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Service;

@Service
public class GetChat {
    public static final String UNAVAILABLE = "Diese Antwort ist nicht mehr verfügbar.";
    private final ChatRepository chats;
    public GetChat(ChatRepository chats) { this.chats = chats; }

    public Optional<ChatView> get(ChatId id, UserId owner, AccessScope scope) {
        return chats.find(id, owner).map(chat -> new ChatView(chat.id(), chat.createdAt(), chat.messages().stream()
                .map(message -> {
                    // An answer depends on every source it was generated from, cited or not (search hits, page context).
                    // Rows stored before the source list existed still count through their citations.
                    Set<SourceId> used = new LinkedHashSet<>(message.sources());
                    message.citations().forEach(citation -> used.add(citation.source()));
                    boolean revoked = message.role().equals("assistant")
                            && used.stream().anyMatch(source -> !scope.canRead(source));
                    return revoked ? new ChatMessageView(message.id(), message.role(), UNAVAILABLE, message.mode(),
                            List.of(), List.of(), true, message.createdAt()) : message;
                }).toList()));
    }
}
