package dev.openbrain.setup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import dev.openbrain.PostgresTestBase;
import dev.openbrain.catalog.CatalogHolder;
import dev.openbrain.catalog.EnvSource;
import dev.openbrain.catalog.application.LoadCatalog;
import dev.openbrain.catalog.application.SyncSourcesTable;
import dev.openbrain.settings.Setting;
import dev.openbrain.settings.Settings;
import dev.openbrain.settings.application.SettingsService;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

@AutoConfigureMockMvc
@TestPropertySource(properties = "open-brain.config=")
@Import(SetupGitLabIT.NoGitLabPatEnv.class)
@Testcontainers(disabledWithoutDocker = true)
class SetupGitLabIT extends PostgresTestBase {

    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres"));

    static {
        if (DockerClientFactory.instance().isDockerAvailable()) {
            POSTGRES.start();
        }
    }

    @TestConfiguration
    static class NoGitLabPatEnv {
        @Bean
        @Primary
        EnvSource noGitLabPatEnvSource() {
            return () -> Map.of(
                    "AI_BASE_URL", "https://ai.example.test/v1",
                    "AI_API_KEY", "test-ai-key",
                    "AI_CHAT_MODEL", "gpt-test",
                    "AI_EMBEDDING_MODEL", "embed-test",
                    "OPEN_BRAIN_TOKEN_KEYS", "test-k1:AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE=");
        }
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private SetupCode setupCode;

    @Autowired
    private Settings settings;

    @Autowired
    private SettingsService settingsService;

    @Autowired
    private CatalogHolder catalogHolder;

    @Autowired
    private SyncSourcesTable syncSourcesTable;

    private HttpServer server;
    private String baseUrl;
    private String scopesJson = "[\"read_api\",\"read_repository\"]";

    @BeforeEach
    void startFakeGitLab() throws IOException {
        jdbc.update("delete from app_setting");
        // Other ITs leave rows that reference source without ON DELETE CASCADE.
        jdbc.update("delete from chat_citation");
        jdbc.update("delete from chat_message_source");
        jdbc.update("delete from chunk");
        jdbc.update("delete from document");
        jdbc.update("delete from source_snapshot");
        jdbc.update("delete from sync_status");
        jdbc.update("delete from source");
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v4/user", ex -> respond(
                ex, 200, "{\"id\":42,\"username\":\"bot-user\",\"name\":\"Bot\",\"email\":\"bot@firma.de\"}", Map.of()));
        server.createContext("/api/v4/personal_access_tokens/self", ex -> respond(
                ex,
                200,
                "{\"active\":true,\"revoked\":false,\"expires_at\":\"2099-12-31\",\"scopes\":" + scopesJson + "}",
                Map.of()));
        server.createContext("/api/v4/projects", ex -> {
            String query = ex.getRequestURI().getQuery();
            if (query != null && query.contains("page=1")) {
                respond(
                        ex,
                        200,
                        "[{\"id\":101,\"path_with_namespace\":\"firma/wissen\",\"name\":\"Wissen\",\"default_branch\":\"main\"},"
                                + "{\"id\":102,\"path_with_namespace\":\"firma/shop\",\"name\":\"Shop\",\"default_branch\":\"main\"}]",
                        Map.of("X-Next-Page", "2"));
            } else if (query != null && query.contains("page=2")) {
                respond(
                        ex,
                        200,
                        "[{\"id\":103,\"path_with_namespace\":\"firma/billing\",\"name\":\"Billing\",\"default_branch\":\"develop\"}]",
                        Map.of("X-Next-Page", "3"));
            } else {
                respond(
                        ex,
                        200,
                        "[{\"id\":104,\"path_with_namespace\":\"firma/ops\",\"name\":\"Ops\",\"default_branch\":\"main\"}]",
                        Map.of());
            }
        });
        server.createContext("/api/v4/projects/101/repository/branches", ex ->
                respond(ex, 200, "[{\"name\":\"main\"}]", Map.of()));
        server.createContext("/api/v4/projects/102/repository/branches", ex ->
                respond(ex, 200, "[{\"name\":\"main\"},{\"name\":\"prod\"}]", Map.of()));
        server.createContext("/api/v4/projects/103/repository/branches", ex ->
                respond(ex, 200, "[{\"name\":\"develop\"},{\"name\":\"release\"}]", Map.of()));
        server.createContext("/api/v4/projects/104/repository/branches", ex ->
                respond(ex, 200, "[{\"name\":\"main\"}]", Map.of()));
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void stopFakeGitLab() {
        if (server != null) {
            server.stop(0);
        }
        jdbc.update("delete from app_setting");
        jdbc.update("delete from chat_citation");
        jdbc.update("delete from chat_message_source");
        jdbc.update("delete from chunk");
        jdbc.update("delete from document");
        jdbc.update("delete from source_snapshot");
        jdbc.update("delete from sync_status");
        syncSourcesTable.sync(new LoadCatalog().load(
                Path.of("config/open-brain.example.yaml"),
                Map.of(
                        "OPEN_BRAIN_GITLAB_SERVICE_TOKEN", "test-token",
                        "OPEN_BRAIN_WEBHOOK_SECRET", "test-hook",
                        "OPEN_BRAIN_AI_KEY", "test-key",
                        "OPEN_BRAIN_TOKEN_KEYS", "test-k1:AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE=")));
        catalogHolder.reload();
    }

    @Test
    void patWithoutReadRepositoryScopeReturns422AndSavesNothing() throws Exception {
        scopesJson = "[\"read_api\"]";

        mvc.perform(post("/api/setup/gitlab")
                        .header("X-Setup-Code", setupCode.current())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"url":"%s","pat":"glpat-missing-scope"}
                                """.formatted(baseUrl)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("GITLAB_SCOPE_MISSING"));

        assertThat(settings.value(Setting.GITLAB_PAT)).isEmpty();
    }

    @Test
    void validPatSavesSettingsListsPaginatedProjectsWithLiveSuggestionAndSavesSources() throws Exception {
        mvc.perform(post("/api/setup/gitlab")
                        .header("X-Setup-Code", setupCode.current())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"url":"%s","pat":"glpat-valid-token"}
                                """.formatted(baseUrl)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("bot-user"))
                .andExpect(jsonPath("$.expiresAt").value("2099-12-31"));

        assertThat(settings.value(Setting.GITLAB_PAT)).contains("glpat-valid-token");

        // Page 1 -> hasMore = true, project 102 suggests "prod", project 101 suggests null
        mvc.perform(get("/api/setup/gitlab/projects")
                        .header("X-Setup-Code", setupCode.current())
                        .param("page", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hasMore").value(true))
                .andExpect(jsonPath("$.items[0].pathWithNamespace").value("firma/wissen"))
                .andExpect(jsonPath("$.items[0].suggestedLiveBranch").isEmpty())
                .andExpect(jsonPath("$.items[1].pathWithNamespace").value("firma/shop"))
                .andExpect(jsonPath("$.items[1].suggestedLiveBranch").value("prod"));

        // Page 2 -> hasMore = true, project 103 suggests "release"
        mvc.perform(get("/api/setup/gitlab/projects")
                        .header("X-Setup-Code", setupCode.current())
                        .param("page", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hasMore").value(true))
                .andExpect(jsonPath("$.items[0].pathWithNamespace").value("firma/billing"))
                .andExpect(jsonPath("$.items[0].suggestedLiveBranch").value("release"));

        // Page 3 -> hasMore = false
        mvc.perform(get("/api/setup/gitlab/projects")
                        .header("X-Setup-Code", setupCode.current())
                        .param("page", "3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hasMore").value(false))
                .andExpect(jsonPath("$.items[0].pathWithNamespace").value("firma/ops"));

        // PUT /api/setup/sources without vault -> 422
        mvc.perform(put("/api/setup/sources")
                        .header("X-Setup-Code", setupCode.current())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"projects":[{"path":"firma/shop","developBranch":"main","liveBranch":"prod"}]}
                                """))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("SOURCES_INVALID"));

        // PUT /api/setup/sources with vault and project -> 204 and CatalogHolder has the sources
        mvc.perform(put("/api/setup/sources")
                        .header("X-Setup-Code", setupCode.current())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "vault": {"path": "firma/wissen", "mainBranch": "main"},
                                  "projects": [
                                    {"path": "firma/shop", "displayName": "Shop", "developBranch": "main", "liveBranch": "prod"}
                                  ]
                                }
                                """))
                .andExpect(status().isNoContent());

        assertThat(catalogHolder.current()).isPresent();
        var catalog = catalogHolder.require();
        assertThat(catalog.vault().project()).isEqualTo("firma/wissen");
        assertThat(catalog.projects()).hasSize(1);
        assertThat(catalog.projects().getFirst().ref().project()).isEqualTo("firma/shop");
        assertThat(catalog.projects().getFirst().liveBranch()).isEqualTo("prod");
    }

    private static void respond(HttpExchange ex, int status, String body, Map<String, String> headers)
            throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json");
        headers.forEach((k, v) -> ex.getResponseHeaders().set(k, v));
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }
}
