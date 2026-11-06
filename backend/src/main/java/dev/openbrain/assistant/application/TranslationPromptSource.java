package dev.openbrain.assistant.application;

import dev.openbrain.platform.ai.PromptRef;

public interface TranslationPromptSource {
    PromptRef current();
}
