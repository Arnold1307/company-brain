package dev.openbrain.catalog;

import java.time.Duration;

/** AI endpoint settings. The API key is resolved from the environment and never printed. */
public record AiSettings(
        String baseUrl,
        String apiKey,
        String chatModel,
        String embeddingModel,
        int embeddingDimensions,
        int dailyDriftCheckLimit,
        Duration chatTimeout,
        Duration embeddingTimeout) {

    public static final Duration DEFAULT_CHAT_TIMEOUT = Duration.ofSeconds(120);
    public static final Duration DEFAULT_EMBEDDING_TIMEOUT = Duration.ofSeconds(60);

    public AiSettings(
            String baseUrl,
            String apiKey,
            String chatModel,
            String embeddingModel,
            int embeddingDimensions,
            int dailyDriftCheckLimit) {
        this(baseUrl, apiKey, chatModel, embeddingModel, embeddingDimensions, dailyDriftCheckLimit,
                DEFAULT_CHAT_TIMEOUT, DEFAULT_EMBEDDING_TIMEOUT);
    }

    @Override
    public String toString() {
        return "AiSettings[baseUrl=" + baseUrl + ", chatModel=" + chatModel + ", embeddingModel=" + embeddingModel
                + ", embeddingDimensions=" + embeddingDimensions + ", chatTimeout=" + chatTimeout
                + ", embeddingTimeout=" + embeddingTimeout + ", apiKey=***]";
    }
}
