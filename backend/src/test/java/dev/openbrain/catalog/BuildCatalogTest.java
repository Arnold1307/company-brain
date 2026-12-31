package dev.openbrain.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import dev.openbrain.catalog.application.BuildCatalog;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

class BuildCatalogTest {

    private final BuildCatalog builder = new BuildCatalog();

    private static CatalogSettings fullSettings() {
        return settingsWithAiKey("k");
    }

    private static CatalogSettings settingsWithAiKey(@Nullable String aiKey) {
        return new CatalogSettings() {
            @Override
            public Optional<String> gitlabUrl() {
                return Optional.of("https://gitlab.example.com");
            }

            @Override
            public Optional<String> gitlabPat() {
                return Optional.of("glpat-1");
            }

            @Override
            public Optional<String> gitlabWebhookSecret() {
                return Optional.of("hook");
            }

            @Override
            public Optional<String> aiBaseUrl() {
                return Optional.of("https://llm.example.com/v1");
            }

            @Override
            public Optional<String> aiApiKey() {
                return Optional.ofNullable(aiKey);
            }

            @Override
            public Optional<String> aiChatModel() {
                return Optional.of("chat-m");
            }

            @Override
            public Optional<String> aiEmbeddingModel() {
                return Optional.of("embed-m");
            }

            @Override
            public OptionalInt aiEmbeddingDimensions() {
                return OptionalInt.of(1024);
            }

            @Override
            public boolean missingForSetup() {
                return aiKey == null || aiKey.isBlank();
            }
        };
    }

    private static StoredSource vault(String path) {
        return new StoredSource(new SourceId(1), SourceKind.VAULT, path, path, Map.of());
    }

    private static StoredSource project(String path, Map<String, Object> config) {
        return new StoredSource(new SourceId(2), SourceKind.PROJECT, path, path, config);
    }

    @Test
    void emptyWithoutVault() {
        assertThat(builder.build(fullSettings(), List.of(project("a/b", Map.of("liveBranch", "prod")))))
                .isEmpty();
    }

    @Test
    void emptyWhenAiKeyMissing() {
        assertThat(builder.build(settingsWithAiKey(null), List.of(vault("w/v")))).isEmpty();
    }

    @Test
    void projectDefaultsApplied() {
        Catalog c = builder.build(
                        fullSettings(),
                        List.of(vault("w/v"), project("a/b", Map.of("liveBranch", "prod"))))
                .orElseThrow();

        ProjectSource p = c.projects().getFirst();
        assertThat(p.developBranch()).isEqualTo("main");
        assertThat(p.liveBranch()).isEqualTo("prod");
        assertThat(p.docs()).containsExactly("docs/**/*.md");
        assertThat(p.changelog()).isEqualTo("CHANGELOG.md");
        assertThat(p.readme()).isEqualTo("README.md");
    }

    @Test
    void vaultDefaultsApplied() {
        Catalog c = builder.build(fullSettings(), List.of(vault("w/v"))).orElseThrow();
        assertThat(c.vaultSettings().mainBranch()).isEqualTo("main");
        assertThat(c.vaultSettings().include()).containsExactly("**/*.md");
        assertThat(c.vaultSettings().proposalFolder()).isEqualTo("inbox/");
    }
}
