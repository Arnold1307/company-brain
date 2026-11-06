package dev.openbrain.platform.ai;

import dev.openbrain.catalog.AiSettings;
import java.time.Duration;
import java.util.List;
import org.springframework.ai.document.MetadataMode;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.openai.OpenAiEmbeddingModel;
import org.springframework.ai.openai.OpenAiEmbeddingOptions;

/** Explicitly configured OpenAI-compatible embedding model; Spring Boot model auto-configuration stays disabled. */
public final class SpringAiEmbeddingGateway implements EmbeddingGateway {
    private final OpenAiEmbeddingModel model;

    public SpringAiEmbeddingGateway(AiSettings settings) {
        var options = OpenAiEmbeddingOptions.builder()
                .baseUrl(settings.baseUrl())
                .apiKey(settings.apiKey())
                .model(settings.embeddingModel())
                .dimensions(settings.embeddingDimensions())
                .timeout(Duration.ofSeconds(10))
                .maxRetries(0)
                .build();
        this.model = OpenAiEmbeddingModel.builder().metadataMode(MetadataMode.NONE).options(options).build();
    }

    @Override
    public List<float[]> embed(List<String> texts) {
        if (texts.isEmpty()) return List.of();
        try {
            return model.call(new EmbeddingRequest(texts, model.getOptions())).getResults().stream()
                    .map(r -> r.getOutput())
                    .toList();
        } catch (RuntimeException ignored) {
            throw new AiUnavailableException();
        }
    }
}
