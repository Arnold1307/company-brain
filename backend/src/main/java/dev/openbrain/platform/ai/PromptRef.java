package dev.openbrain.platform.ai;

/** Stable key of a trusted prompt template. */
public record PromptRef(String key, String template) {
    public PromptRef {
        if (key == null || key.isBlank() || template == null || template.isBlank()) {
            throw new IllegalArgumentException("prompt key and template are required");
        }
    }
}
