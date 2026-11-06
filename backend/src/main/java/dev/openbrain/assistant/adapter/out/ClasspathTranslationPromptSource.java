package dev.openbrain.assistant.adapter.out;

import dev.openbrain.assistant.application.TranslationPromptSource;
import dev.openbrain.platform.ai.PromptRef;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

@Component
public final class ClasspathTranslationPromptSource implements TranslationPromptSource {
    private static final String VERSION = "translate-change.v1";
    private final PromptRef prompt;

    public ClasspathTranslationPromptSource() {
        try (InputStream input = new ClassPathResource("prompts/translate-change.v1.md").getInputStream()) {
            prompt = new PromptRef(VERSION, new String(input.readAllBytes(), StandardCharsets.UTF_8).strip());
        } catch (IOException e) {
            throw new IllegalStateException("Missing trusted translation prompt", e);
        }
    }

    @Override public PromptRef current() { return prompt; }
}
