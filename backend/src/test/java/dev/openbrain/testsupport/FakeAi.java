package dev.openbrain.testsupport;

import dev.openbrain.platform.ai.ChatModelGateway;
import dev.openbrain.platform.ai.EmbeddingGateway;
import dev.openbrain.platform.ai.PromptRef;
import dev.openbrain.platform.ai.ChatTurn;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import reactor.core.publisher.Flux;

/** Deterministic AI test double shared by integration tests. */
public final class FakeAi implements ChatModelGateway, EmbeddingGateway {
    private final List<String> embeddedTexts = new ArrayList<>();
    private boolean failing;
    private int dimensions = 1024;

    public void fail() { failing = true; }
    public void recover() { failing = false; }
    public void dimensions(int value) { dimensions = value; }
    public List<String> embeddedTexts() { return List.copyOf(embeddedTexts); }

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
        throw new UnsupportedOperationException("No structured response configured");
    }

    @Override public Flux<String> stream(PromptRef prompt, List<ChatTurn> turns) {
        if (failing) return Flux.error(new IllegalStateException("AI unavailable"));
        return Flux.empty();
    }
}
