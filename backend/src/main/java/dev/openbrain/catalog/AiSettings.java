package dev.openbrain.catalog;

/** AI endpoint settings. The API key is resolved from the environment and never printed. */
public record AiSettings(
        String baseUrl,
        String apiKey,
        String chatModel,
        String embeddingModel,
        int embeddingDimensions,
        int dailyDriftCheckLimit) {

    @Override
    public String toString() {
        return "AiSettings[baseUrl=" + baseUrl + ", chatModel=" + chatModel + ", embeddingModel=" + embeddingModel
                + ", embeddingDimensions=" + embeddingDimensions + ", apiKey=***]";
    }
}
