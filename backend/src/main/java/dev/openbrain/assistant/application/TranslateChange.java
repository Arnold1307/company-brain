package dev.openbrain.assistant.application;

import dev.openbrain.assistant.adapter.out.TranslationCacheJdbcRepository;
import dev.openbrain.changes.ChangeId;
import dev.openbrain.changes.application.ChangeView;
import dev.openbrain.changes.application.ListChanges;
import dev.openbrain.identity.AccessScope;
import dev.openbrain.platform.ai.AiUnavailableException;
import dev.openbrain.platform.ai.ChatModelGateway;
import dev.openbrain.platform.ai.PromptRef;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import org.springframework.stereotype.Service;

@Service
public final class TranslateChange {
    public record ModelTranslation(String text) {}

    private final ListChanges changes;
    private final TranslationCacheJdbcRepository cache;
    private final ChatModelGateway ai;
    private final TranslationPromptSource prompts;

    public TranslateChange(ListChanges changes, TranslationCacheJdbcRepository cache, ChatModelGateway ai,
            TranslationPromptSource prompts) {
        this.changes = changes;
        this.cache = cache;
        this.ai = ai;
        this.prompts = prompts;
    }

    public TranslationView get(AccessScope scope, ChangeId id) {
        return get(scope, id, prompts.current());
    }

    public TranslationView get(AccessScope scope, ChangeId id, PromptRef prompt) {
        ChangeView change = changes.findReadableById(scope, id)
                .orElseThrow(TranslationUnavailable.ChangeNotReadable::new);
        String contentHash = sha256(change.text());
        var cached = cache.find(contentHash, prompt.key());
        if (cached.isPresent()) return new TranslationView(cached.get(), true);

        String translated;
        try {
            ModelTranslation response = ai.structured(prompt, Map.of("original", change.text()), ModelTranslation.class);
            translated = response == null ? "" : response.text();
        } catch (RuntimeException unavailable) {
            throw new TranslationUnavailable.AiUnavailable();
        }
        if (translated.isBlank()) throw new TranslationUnavailable.AiUnavailable();
        return new TranslationView(cache.putIfAbsent(contentHash, prompt.key(), translated), true);
    }

    private static String sha256(String content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(content.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }
}
