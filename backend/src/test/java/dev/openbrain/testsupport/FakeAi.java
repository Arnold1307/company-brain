package dev.openbrain.testsupport;

import dev.openbrain.platform.ai.ChatModelGateway;
import dev.openbrain.platform.ai.EmbeddingGateway;
import dev.openbrain.platform.ai.PromptLibrary;
import dev.openbrain.platform.ai.PromptRef;
import dev.openbrain.platform.ai.ChatTurn;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import reactor.core.publisher.Flux;
import org.jspecify.annotations.Nullable;

/** Deterministic AI test double shared by integration tests. */
public final class FakeAi implements ChatModelGateway, EmbeddingGateway {
    private final List<String> embeddedTexts = new ArrayList<>();
    private boolean failing;
    private int dimensions = 1024;
    private @Nullable Object structuredResponse;
    private @Nullable PromptRef lastPrompt;
    private PromptLibrary.@Nullable Rendered lastRendered;
    private final AtomicInteger structuredCalls = new AtomicInteger();

    public void fail() { failing = true; }
    public void recover() { failing = false; }
    public void dimensions(int value) { dimensions = value; }
    public List<String> embeddedTexts() { return List.copyOf(embeddedTexts); }
    public void respond(Object value) { structuredResponse = value; }
    public @Nullable PromptRef lastPrompt() { return lastPrompt; }
    public int structuredCalls() { return structuredCalls.get(); }

    /** The trusted instructions the model received as its system message (the real gateway adds a JSON line). */
    public String lastSystemMessage() { return lastRendered == null ? "" : lastRendered.instructions(); }

    /** The untrusted data the model received as its user message; empty when the template has no data section. */
    public String lastUserMessage() { return lastRendered == null ? "" : lastRendered.userData(); }

    /** Everything the model received, system and user message together. */
    public String lastPromptText() { return lastSystemMessage() + "\n" + lastUserMessage(); }

    /** Back to the initial state; the context is cached across test methods, so each test starts with this. */
    public void reset() {
        embeddedTexts.clear();
        failing = false;
        dimensions = 1024;
        structuredResponse = null;
        lastPrompt = null;
        lastRendered = null;
        structuredCalls.set(0);
    }

    @Override public List<float[]> embed(List<String> texts) {
        if (failing) throw new IllegalStateException("AI unavailable");
        embeddedTexts.addAll(texts);
        return texts.stream().map(t -> {
            float[] vector = new float[dimensions];
            if (vector.length > 0) vector[0] = 1f;
            return vector;
        }).toList();
    }

    @Override public <T> T structured(PromptRef prompt, Map<String, Object> vars, Class<T> type) {
        if (failing) throw new IllegalStateException("AI unavailable");
        // Renders exactly like the real gateway, so a template problem fails here as it would in production.
        lastRendered = new PromptLibrary().renderMessages(prompt, vars);
        lastPrompt = prompt;
        structuredCalls.incrementAndGet();
        if (structuredResponse == null || !type.isInstance(structuredResponse)) {
            throw new UnsupportedOperationException("No compatible structured response configured");
        }
        return type.cast(structuredResponse);
    }

    @Override public Flux<String> stream(PromptRef prompt, List<ChatTurn> turns) {
        if (failing) return Flux.error(new IllegalStateException("AI unavailable"));
        return Flux.empty();
    }
}
