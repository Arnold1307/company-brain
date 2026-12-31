package dev.openbrain.catalog;

import java.util.Optional;
import java.util.OptionalInt;

/**
 * Port used by {@code catalog} to read runtime settings without creating a module dependency cycle with
 * {@code settings} or {@code platform}.
 */
public interface CatalogSettings {

    Optional<String> gitlabUrl();

    Optional<String> gitlabPat();

    Optional<String> gitlabWebhookSecret();

    Optional<String> aiBaseUrl();

    Optional<String> aiApiKey();

    Optional<String> aiChatModel();

    Optional<String> aiEmbeddingModel();

    OptionalInt aiEmbeddingDimensions();

    boolean missingForSetup();

    default boolean localAuthEnabled() {
        return true;
    }

    default void applyAuthOverride(boolean localAuthEnabled) {}

    default boolean isDatabaseEmpty() {
        return false;
    }

    default void importInitialFrom(Catalog yaml) {}
}
