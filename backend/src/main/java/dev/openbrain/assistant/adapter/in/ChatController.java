package dev.openbrain.assistant.adapter.in;

import dev.openbrain.assistant.application.AskQuestion;
import dev.openbrain.assistant.application.ChatId;
import dev.openbrain.assistant.application.GetChat;
import dev.openbrain.assistant.application.PageRef;
import dev.openbrain.assistant.application.port.ChatRepository;
import dev.openbrain.assistant.domain.Mode;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.assistant.application.port.WebSearch;
import dev.openbrain.context.application.ChatContext;
import dev.openbrain.identity.AccessScopeResolver;
import dev.openbrain.identity.CurrentUser;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ThreadFactory;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api/chats")
class ChatController {
    private final ChatRepository chats;
    private final GetChat getChat;
    private final AskQuestion ask;
    private final AccessScopeResolver scopes;
    private final ChatContext chatContext;
    private final WebSearch webSearch;
    private final ThreadFactory virtualThreads = Thread.ofVirtual().name("chat-sse-", 0).factory();

    ChatController(ChatRepository chats, GetChat getChat, AskQuestion ask, AccessScopeResolver scopes,
            ChatContext chatContext, WebSearch webSearch) {
        this.chats = chats;
        this.getChat = getChat;
        this.ask = ask;
        this.scopes = scopes;
        this.chatContext = chatContext;
        this.webSearch = webSearch;
    }

    record Created(long id) {}

    /** Circle and uploads the person attached to this message; ids the person may not read add nothing. */
    private List<String> attachedContext(MessageRequest request, CurrentUser user) {
        List<String> blocks = new java.util.ArrayList<>();
        if (request.circleId() != null) {
            chatContext.circleText(request.circleId(), user.id()).ifPresent(blocks::add);
        }
        for (Long uploadId : request.uploadIds().stream().limit(MessageRequest.MAX_UPLOADS).toList()) {
            chatContext.uploadText(uploadId, user.id()).ifPresent(blocks::add);
        }
        if (Boolean.TRUE.equals(request.webSearch())) {
            List<WebSearch.WebResult> results = webSearch.search(request.text());
            if (!results.isEmpty()) {
                StringBuilder web = new StringBuilder("Websuche (nicht zitierbar, nur als Hinweis):\n");
                for (WebSearch.WebResult result : results) {
                    web.append("- ").append(result.title()).append(" <").append(result.url()).append(">\n")
                            .append(result.snippet()).append('\n');
                }
                blocks.add(web.toString());
            }
        }
        return blocks;
    }

    record PageJson(String kind, @Nullable String id, @Nullable Long source, @Nullable String path) {
        PageRef toPage() {
            PageRef.PageKind pageKind;
            try { pageKind = PageRef.PageKind.valueOf(kind == null ? "START" : kind); }
            catch (IllegalArgumentException invalid) { pageKind = PageRef.PageKind.START; }
            return new PageRef(pageKind, id, source == null ? null : new SourceId(source), path);
        }
    }
    record MessageRequest(String text, Mode mode, List<Long> sources, @Nullable PageJson page,
            @Nullable Long circleId, List<Long> uploadIds, @Nullable Boolean webSearch) {
        static final int MAX_UPLOADS = 5;
        MessageRequest {
            sources = sources == null ? List.of() : List.copyOf(sources);
            uploadIds = uploadIds == null ? List.of() : List.copyOf(uploadIds);
        }
    }

    @PostMapping
    Created create(CurrentUser user) { return new Created(chats.create(user.id()).value()); }

    @GetMapping("/{id}")
    ResponseEntity<?> get(@PathVariable long id, CurrentUser user) {
        ChatId chat = new ChatId(id);
        var scope = scopes.resolve(user.id());
        var view = getChat.get(chat, user.id(), scope);
        return view.<ResponseEntity<?>>map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PostMapping(path = "/{id}/messages", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    ResponseEntity<?> message(@PathVariable long id, @RequestBody MessageRequest request, CurrentUser user) {
        ChatId chat = new ChatId(id);
        var scope = scopes.resolve(user.id());
        if (getChat.get(chat, user.id(), scope).isEmpty()) return ResponseEntity.notFound().build();
        if (request.mode() == null || request.text() == null || request.text().isBlank()) {
            return ResponseEntity.badRequest().body("text and mode are required");
        }
        Set<SourceId> sources = request.sources().stream().map(SourceId::new).filter(scope::canRead)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
        PageRef page = request.page() == null ? PageRef.none() : request.page().toPage();
        SseEmitter emitter = new SseEmitter(60_000L);
        virtualThreads.newThread(() -> {
            try {
                send(emitter, "step", "Quellen werden geprüft");
                var result = ask.answer(user, scope, chat, request.text(), request.mode(), sources, page,
                        attachedContext(request, user));
                for (int start = 0; start < result.text().length(); start += 96) {
                    send(emitter, "delta", result.text().substring(start, Math.min(start + 96, result.text().length())));
                }
                for (var citation : result.citations()) send(emitter, "citation", citation);
                send(emitter, "done", "{}");
                emitter.complete();
            } catch (RuntimeException failure) {
                try { send(emitter, "error", "KI nicht erreichbar. Bitte später erneut versuchen."); }
                catch (UncheckedIOException sendFailure) { emitter.completeWithError(sendFailure); }
                emitter.complete();
            }
        }).start();
        return ResponseEntity.accepted().contentType(MediaType.TEXT_EVENT_STREAM).body(emitter);
    }

    private static void send(SseEmitter emitter, String event, Object data) {
        try { emitter.send(SseEmitter.event().name(event).data(data)); }
        catch (IOException e) { throw new UncheckedIOException(e); }
    }
}
