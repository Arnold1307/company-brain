package dev.openbrain.platform.ai;

import dev.openbrain.catalog.AiSettings;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.ai.document.MetadataMode;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.openai.OpenAiEmbeddingModel;
import org.springframework.ai.openai.OpenAiEmbeddingOptions;

/** Explicitly configured OpenAI-compatible embedding model; Spring Boot model auto-configuration stays disabled. */
public final class SpringAiEmbeddingGateway implements EmbeddingGateway {
    private final OpenAiEmbeddingModel model;

    public SpringAiEmbeddingGateway(AiSettings settings) {
        this(settings, null);
    }

    public SpringAiEmbeddingGateway(AiSettings settings, @Nullable OpenBrainGatewayHeaders headers) {
        String modelName = headers == null
                ? settings.embeddingModel()
                : headers.embeddingModel(settings.embeddingModel());
        var options = OpenAiEmbeddingOptions.builder()
                .baseUrl(settings.baseUrl())
                .apiKey(settings.apiKey())
                .model(modelName)
                .dimensions(settings.embeddingDimensions())
                .timeout(settings.embeddingTimeout())
                .maxRetries(0)
                .build();
        var builder = OpenAiEmbeddingModel.builder().metadataMode(MetadataMode.NONE).options(options);
        if (headers != null) {
            builder.httpClientBuilderCustomizer(headers.httpCustomizer());
        }
        this.model = builder.build();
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
