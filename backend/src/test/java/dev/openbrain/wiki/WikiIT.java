package dev.openbrain.wiki;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.openbrain.PostgresTestBase;
import dev.openbrain.catalog.CatalogHolder;
import dev.openbrain.catalog.CommitSha;
import dev.openbrain.catalog.EnvSource;
import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.catalog.application.LoadCatalog;
import dev.openbrain.catalog.application.SyncSourcesTable;
import dev.openbrain.identity.AccessScope;
import dev.openbrain.knowledge.DocumentInput;
import dev.openbrain.knowledge.DocumentType;
import dev.openbrain.knowledge.KnowledgeWriter;
import dev.openbrain.knowledge.SectionInput;
import dev.openbrain.knowledge.SnapshotId;
import dev.openbrain.wiki.application.WikiService;
import dev.openbrain.wiki.domain.WikiRefRules.InvalidWikiRef;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

/**
 * Contract tests for code-wiki contract ({@code /api/ref}, {@code /api/projects/{id}/ref},
 * {@code /api/projects/{id}/context}) gated by {@link AccessScope}, and service-token-authenticated
 * local page upserts ({@code /api/local/pages}).
 */
@AutoConfigureMockMvc
@TestPropertySource(properties = "open-brain.service-token=test-brain-service-token")
@Testcontainers(disabledWithoutDocker = true)
class WikiIT extends PostgresTestBase {

    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres"));

    static {
        if (DockerClientFactory.instance().isDockerAvailable()) {
            POSTGRES.start();
        }
    }
    private static final String SERVICE_TOKEN = "test-brain-service-token";
    private static final String CHECKSUM_V1 =
            "sha256:d5f133e98746296e4b7c60e29ffc6e4927a0c22b84cea9fa92144ee926e8e939";

    @Autowired WikiService wiki;
    @Autowired KnowledgeWriter writer;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired SyncSourcesTable syncSourcesTable;
    @Autowired CatalogHolder catalogHolder;
    @Autowired EnvSource envSource;
    @Value("${open-brain.config:}") String configPath;

    private SourceId project;
    private AccessScope allowedScope;
    private AccessScope emptyScope;

    @AfterEach void restoreCatalog() {
        jdbc.update("delete from chunk");
        jdbc.update("delete from document");
        jdbc.update("delete from source_snapshot");
        jdbc.update("delete from sync_status");
        if (!configPath.isBlank()) {
            syncSourcesTable.sync(new LoadCatalog().load(Path.of(configPath), envSource.variables()));
            catalogHolder.reload();
        }
    }

    @BeforeEach void setUp() {
        jdbc.update("delete from chunk");
        jdbc.update("delete from document");
        jdbc.update("delete from source_snapshot");
        // Other ITs leave rows that reference source without ON DELETE CASCADE.
        jdbc.update("delete from chat_citation");
        jdbc.update("delete from chat_message_source");
        jdbc.update("delete from sync_status");
        jdbc.update("delete from source where kind = 'PROJECT'");
        Long id = jdbc.queryForObject("""
                insert into source (kind, gitlab_path, display_name, active, config)
                values ('PROJECT', 'sdlc/service', 'Service', true, '{}'::jsonb)
                returning id
                """, Long.class);
        project = new SourceId(Objects.requireNonNull(id));
        allowedScope = mock(AccessScope.class);
        when(allowedScope.readable()).thenReturn(Set.of(project));
        when(allowedScope.canRead(project)).thenReturn(true);
        emptyScope = mock(AccessScope.class);
        when(emptyScope.readable()).thenReturn(Set.of());
    }

    private static final String SHA_V1 = "1111111111111111111111111111111111111111";
    private static final String SHA_V2 = "2222222222222222222222222222222222222222";

    @Test void resolvesExactShaAnchorAndComputesChangedSinceWithinScope() {
        SnapshotId v1 = writer.beginSnapshot(project, RefKind.LIVE, new CommitSha(SHA_V1));
        writer.addDocument(v1, new DocumentInput(
                "wiki/quickstart.md",
                DocumentType.DOC,
                "Quickstart",
                Map.of(),
                List.of(),
                List.of(),
                List.of(
                        new SectionInput(List.of("Quickstart", "Retry handling"), "retry-handling",
                                "Retries use exponential backoff.", "h1", false),
                        new SectionInput(List.of("Quickstart", "Other"), "other",
                                "Some other content.", "h2", false)),
                new CommitSha(SHA_V1),
                Instant.now(),
                "Alice"));
        writer.activate(v1);

        var resV1 = wiki.resolveByProjectId(
                allowedScope, project.value(), "wiki/quickstart.md#retry-handling@" + SHA_V1, null);
        assertThat(resV1.content()).contains("exponential backoff");
        assertThat(resV1.sha()).isEqualTo(SHA_V1);
        assertThat(resV1.anchor()).isEqualTo("retry-handling");
        assertThat(resV1.changedSince()).isFalse();

        // Unreadable scope gets 404
        assertThatThrownBy(() -> wiki.resolveByProjectId(
                emptyScope, project.value(), "wiki/quickstart.md#retry-handling@" + SHA_V1, null))
                .isInstanceOfSatisfying(InvalidWikiRef.class, e -> assertThat(e.statusCode()).isEqualTo(404));

        // Activate v2 with updated retry-handling section
        SnapshotId v2 = writer.beginSnapshot(project, RefKind.DEVELOP, new CommitSha(SHA_V2));
        writer.addDocument(v2, new DocumentInput(
                "wiki/quickstart.md",
                DocumentType.DOC,
                "Quickstart",
                Map.of(),
                List.of(),
                List.of(),
                List.of(
                        new SectionInput(List.of("Quickstart", "Retry handling"), "retry-handling",
                                "Retries use linear backoff with jitter.", "h3", false),
                        new SectionInput(List.of("Quickstart", "Other"), "other",
                                "Some other content.", "h2", false)),
                new CommitSha(SHA_V2),
                Instant.now(),
                "Alice"));
        writer.activate(v2);

        var sinceRes = wiki.resolveGlobal(
                allowedScope, "sdlc/service/wiki/quickstart.md#retry-handling@" + SHA_V2, null, SHA_V1);
        assertThat(sinceRes.content()).contains("linear backoff with jitter");
        assertThat(sinceRes.changedSince()).isTrue();

        var unchangedRes = wiki.resolveGlobal(
                allowedScope, "sdlc/service/wiki/quickstart.md#other@" + SHA_V2, null, SHA_V1);
        assertThat(unchangedRes.changedSince()).isFalse();
    }

    @Test void buildsDeterministicContextArchiveAndRejectsUnknownShaOrScope() throws Exception {
        SnapshotId snap = writer.beginSnapshot(project, RefKind.LIVE, new CommitSha(SHA_V1));
        writer.addDocument(snap, new DocumentInput(
                "wiki/quickstart.md",
                DocumentType.DOC,
                "Quickstart",
                Map.of(),
                List.of(),
                List.of(),
                List.of(new SectionInput(List.of("Quickstart"), "quickstart", "Hello Wiki", "h1", false)),
                new CommitSha(SHA_V1),
                Instant.now(),
                "Alice"));
        writer.activate(snap);

        byte[] first = wiki.buildContextArchive(allowedScope, project.value(), SHA_V1);
        byte[] second = wiki.buildContextArchive(allowedScope, project.value(), SHA_V1);
        assertThat(sha256(first)).isEqualTo(sha256(second));

        assertThatThrownBy(() -> wiki.buildContextArchive(allowedScope, project.value(), "unknown"))
                .isInstanceOfSatisfying(InvalidWikiRef.class, e -> assertThat(e.statusCode()).isEqualTo(404));
        assertThatThrownBy(() -> wiki.buildContextArchive(emptyScope, project.value(), SHA_V1))
                .isInstanceOfSatisfying(InvalidWikiRef.class, e -> assertThat(e.statusCode()).isEqualTo(404));
    }

    @Test void upsertsAndResolvesLocalWikiPageWithSpecRefAndServiceToken() throws Exception {
        String payloadV1 = """
                {
                  "projectPath": "demo/passwd",
                  "page": "passwd-reset.md",
                  "sha": "%s",
                  "title": "Passwort zurücksetzen",
                  "body": "# Passwort zurücksetzen\\n\\nDokumentation nach Merge in main.",
                  "spec_ref": {
                    "ref": "SPEC-GP-PASSWD",
                    "version": "1",
                    "checksum": "%s"
                  },
                  "changedSince": "0000000000000000000000000000000000000000"
                }
                """.formatted(SHA_V1, CHECKSUM_V1);

        // Missing or wrong token -> 401
        mvc.perform(post("/api/local/pages")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payloadV1))
                .andExpect(status().isUnauthorized());

        mvc.perform(post("/api/local/pages")
                        .header("X-Company-Brain-Token", "wrong-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payloadV1))
                .andExpect(status().isUnauthorized());

        // First write at SHA_V1 -> 201 Created, changedSince = true
        mvc.perform(post("/api/local/pages")
                        .header("X-Company-Brain-Token", SERVICE_TOKEN)
                        .header("X-SDLC-Event-Id", "c2d7e9f1-4a6b-4c8d-9e0f-1a2b3c4d5e6f")
                        .header("X-SDLC-Trace-Id", "e1f0a9b8c7d6e5f4a3b2c1d0e9f8a7b6")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payloadV1))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.projectPath").value("demo/passwd"))
                .andExpect(jsonPath("$.path").value("wiki/passwd-reset.md"))
                .andExpect(jsonPath("$.sha").value(SHA_V1))
                .andExpect(jsonPath("$.changedSince").value(true))
                .andExpect(jsonPath("$.spec_ref.ref").value("SPEC-GP-PASSWD"))
                .andExpect(jsonPath("$.spec_ref.version").value("1"))
                .andExpect(jsonPath("$.spec_ref.checksum").value(CHECKSUM_V1))
                .andExpect(jsonPath("$.event.event_type").value("wiki.updated"))
                .andExpect(jsonPath("$.event.source.system").value("company-brain"))
                .andExpect(jsonPath("$.receipt.status").value("accepted"))
                .andExpect(jsonPath("$.receipt.receiver").value("company-brain"));

        // Second write at SHA_V2 with identical content and spec_ref compared to SHA_V1 -> changedSince = false
        String payloadV2Unchanged = """
                {
                  "projectPath": "demo/passwd",
                  "page": "passwd-reset.md",
                  "sha": "%s",
                  "title": "Passwort zurücksetzen",
                  "body": "# Passwort zurücksetzen\\n\\nDokumentation nach Merge in main.",
                  "spec_ref": {
                    "ref": "SPEC-GP-PASSWD",
                    "version": 1,
                    "checksum": "%s"
                  },
                  "changedSince": "%s"
                }
                """.formatted(SHA_V2, CHECKSUM_V1, SHA_V1);

        mvc.perform(post("/api/local/pages")
                        .header("X-Company-Brain-Token", SERVICE_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payloadV2Unchanged))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.changedSince").value(false));

        // Read back via GET /api/local/pages with service token
        mvc.perform(get("/api/local/pages")
                        .header("X-Company-Brain-Token", SERVICE_TOKEN)
                        .param("ref", "demo/passwd/wiki/passwd-reset.md@" + SHA_V2)
                        .param("since", SHA_V1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.projectPath").value("demo/passwd"))
                .andExpect(jsonPath("$.page").value("wiki/passwd-reset.md"))
                .andExpect(jsonPath("$.sha").value(SHA_V2))
                .andExpect(jsonPath("$.changedSince").value(false))
                .andExpect(jsonPath("$.spec_ref.ref").value("SPEC-GP-PASSWD"))
                .andExpect(jsonPath("$.spec_ref.checksum").value(CHECKSUM_V1))
                .andExpect(jsonPath("$.markdown").value(org.hamcrest.Matchers.containsString("spec_ref:")));
    }

    private static String sha256(byte[] data) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
    }
}
