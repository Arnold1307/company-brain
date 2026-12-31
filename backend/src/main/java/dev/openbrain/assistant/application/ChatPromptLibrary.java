package dev.openbrain.assistant.application;

import dev.openbrain.assistant.domain.Mode;
import dev.openbrain.platform.ai.PromptRef;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.Map;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

@Component
public class ChatPromptLibrary {
    private final Map<Mode, String> templates = new EnumMap<>(Mode.class);

    public ChatPromptLibrary() {
        for (Mode mode : Mode.values()) {
            String file = "prompts/chat-" + mode.name().toLowerCase(java.util.Locale.ROOT) + ".v1.md";
            try (InputStream input = new ClassPathResource(file).getInputStream()) {
                templates.put(mode, new String(input.readAllBytes(), StandardCharsets.UTF_8).strip());
            } catch (IOException e) {
                throw new IllegalStateException("Missing trusted chat prompt: " + file, e);
            }
        }
    }

    public PromptRef ref(Mode mode) {
        String key = "chat-" + mode.name().toLowerCase(java.util.Locale.ROOT);
        return new PromptRef(key, java.util.Objects.requireNonNull(templates.get(mode), "prompt not loaded: " + key));
    }
}
