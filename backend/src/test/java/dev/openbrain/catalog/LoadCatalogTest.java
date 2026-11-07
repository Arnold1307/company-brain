package dev.openbrain.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.openbrain.catalog.application.LoadCatalog;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;

class LoadCatalogTest {

    private static final Map<String, String> ENV = Map.of(
            "OPEN_BRAIN_GITLAB_SERVICE_TOKEN", "glpat-secret-token",
            "OPEN_BRAIN_WEBHOOK_SECRET", "hook-secret",
            "OPEN_BRAIN_AI_KEY", "sk-secret-key");

    private static Catalog load(String name) {
        return load(name, ENV);
    }

    private static Catalog load(String name, Map<String, String> env) {
        Path file = name.equals("open-brain.example.yaml")
                ? Path.of("config", name)
                : Path.of("src/test/resources/catalog", name);
        return new LoadCatalog().load(file, env);
    }

    @Test
    void loadsExampleConfig() {
        assertThat(load("open-brain.example.yaml").vault().project()).isEqualTo("wissen/company-vault");
    }

    @Test
    void mapsProjectAndSettingsFromExample() {
        Catalog catalog = load("open-brain.example.yaml");

        ProjectSource shop = catalog.projects().getFirst();
        assertThat(shop.ref().project()).isEqualTo("shop/backend");
        assertThat(shop.ref().kind()).isEqualTo(SourceKind.PROJECT);
        assertThat(shop.liveBranch()).isEqualTo("prod");
        assertThat(shop.driftIgnorePaths()).containsExactly("docs/generated/**");
        assertThat(shop.owners()).containsExactly("team-shop");
        assertThat(catalog.vaultSettings().defaultOwners()).containsExactly("vault-lead");
        assertThat(catalog.ai().apiKey()).isEqualTo("sk-secret-key");
        assertThat(catalog.ai().embeddingDimensions()).isEqualTo(1024);
        assertThat(catalog.gitlab().baseUrl()).isEqualTo("https://gitlab.example.com");
        assertThat(catalog.byGitlabPath("shop/backend")).contains(shop.ref());
        assertThat(catalog.byGitlabPath("unknown/x")).isEmpty();
    }

    @Test
    void appliesDefaultsForOptionalProjectFields() {
        ProjectSource minimal = load("minimal.yaml").projects().getFirst();

        assertThat(minimal.developBranch()).isEqualTo("main");
        assertThat(minimal.changelog()).isEqualTo("CHANGELOG.md");
        assertThat(minimal.readme()).isEqualTo("README.md");
        assertThat(minimal.docs()).isEmpty();
        assertThat(minimal.driftIgnorePaths()).isEmpty();
    }

    @Test
    void rejectsConfigWithoutVault() {
        assertThatThrownBy(() -> load("no-vault.yaml")).hasMessageContaining("vault.project");
    }

    @Test
    void rejectsDuplicateProject() {
        assertThatThrownBy(() -> load("dup.yaml")).hasMessageContaining("shop/backend");
    }

    @Test
    void rejectsSameDevelopAndLiveBranch() {
        assertThatThrownBy(() -> load("same-branch.yaml")).hasMessageContaining("liveBranch");
    }

    @Test
    void missingSecretNamesVariableOnly() {
        assertThatThrownBy(() -> load("open-brain.example.yaml", Map.of()))
                .hasMessageContaining("OPEN_BRAIN_AI_KEY");
    }

    @Test
    void partiallySetSecretsReportOnlyTheMissingVariable() {
        Map<String, String> partial = Map.of(
                "OPEN_BRAIN_GITLAB_SERVICE_TOKEN", "glpat-secret-token",
                "OPEN_BRAIN_WEBHOOK_SECRET", "hook-secret");

        assertThatThrownBy(() -> load("open-brain.example.yaml", partial))
                .hasMessageContaining("OPEN_BRAIN_AI_KEY")
                .hasMessageNotContaining("OPEN_BRAIN_WEBHOOK_SECRET")
                .hasMessageNotContaining("glpat-secret-token")
                .hasMessageNotContaining("hook-secret");
    }

    @Test
    void rejectsGitlabBaseUrlWithCredentials() {
        assertThatThrownBy(() -> load("url-with-credentials.yaml"))
                .hasMessageContaining("gitlab.baseUrl")
                .hasMessageContaining("credentials")
                .satisfies(e -> assertThat(e.getMessage()).doesNotContain("s3cret"));
    }

    @Test
    void rejectsMalformedYaml() {
        assertThatThrownBy(() -> load("malformed.yaml")).hasMessageContaining("Cannot parse");
    }

    @Test
    void rejectsEmptyFile() {
        assertThatThrownBy(() -> load("empty.yaml")).hasMessageContaining("empty");
    }

    @Test
    void rejectsWrongTypesWithOneMessagePerProblem() {
        assertThatThrownBy(() -> load("wrong-type.yaml"))
                .hasMessageContaining("vault.project must be a string")
                .hasMessageNotContaining("vault.project is required")
                .hasMessageContaining("projects[0].docs must be a list of strings")
                .hasMessageContaining("projects[1] must be a mapping");
    }

    @Test
    void rejectsNonPositiveEmbeddingDimensions() {
        assertThatThrownBy(() -> load("bad-dimensions.yaml"))
                .hasMessageContaining("ai.embeddingDimensions must be a positive integer");
    }

    @Test
    void settingsDoNotPrintSecrets() {
        Catalog catalog = load("open-brain.example.yaml");

        assertThat(catalog.ai().toString()).doesNotContain("sk-secret-key");
        assertThat(catalog.gitlab().toString()).doesNotContain("glpat-secret-token").doesNotContain("hook-secret");
    }

    @Test
    void rejectsMissingFile() {
        assertThatThrownBy(() -> new LoadCatalog().load(Path.of("config", "nope.yaml"), ENV))
                .hasMessageContaining("nope.yaml");
    }

    @Test
    void withIdsAssignsStoredIdsAndLooksThemUp() {
        Catalog catalog = load("open-brain.example.yaml")
                .withIds(Map.of("wissen/company-vault", new SourceId(1), "shop/backend", new SourceId(2)));

        assertThat(catalog.vault().id()).isEqualTo(new SourceId(1));
        assertThat(catalog.byId(new SourceId(2))).map(SourceRef::project).contains("shop/backend");
        assertThat(catalog.byId(new SourceId(99))).isEmpty();
    }

    @Test
    void localLoginIsEnabledByDefault() {
        assertThat(load("minimal.yaml").auth().localEnabled()).isTrue();
        assertThat(load("open-brain.example.yaml").auth().localEnabled()).isTrue();
    }

    @Test
    void localLoginCanBeSwitchedOff() {
        assertThat(load("local-login-disabled.yaml").auth().localEnabled()).isFalse();
    }

    @Test
    void rejectsNonBooleanLocalLoginFlag() {
        assertThatThrownBy(() -> load("bad-auth.yaml")).hasMessageContaining("auth.local.enabled must be true or false");
    }
}
