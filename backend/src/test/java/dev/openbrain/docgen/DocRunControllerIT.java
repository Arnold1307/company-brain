package dev.openbrain.docgen;

import static dev.openbrain.identity.AccessScopeTestSupport.scopeOf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import dev.openbrain.PostgresTestBase;
import dev.openbrain.catalog.CatalogHolder;
import dev.openbrain.catalog.CommitSha;
import dev.openbrain.catalog.EnvSource;
import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.catalog.application.LoadCatalog;
import dev.openbrain.catalog.application.SaveSources;
import dev.openbrain.catalog.application.SyncSourcesTable;
import dev.openbrain.docgen.application.DocRunJobPayload;
import dev.openbrain.docgen.application.RunDocGeneration;
import dev.openbrain.docgen.application.port.CodeReader;
import dev.openbrain.identity.AccessScopeResolver;
import dev.openbrain.identity.Role;
import dev.openbrain.identity.UserId;
import dev.openbrain.identity.application.GitLabConnectionView;
import dev.openbrain.identity.application.ShowGitLabConnection;
import dev.openbrain.identity.application.port.PasswordHasher;
import dev.openbrain.knowledge.DocumentInput;
import dev.openbrain.knowledge.DocumentType;
import dev.openbrain.knowledge.KnowledgeWriter;
import dev.openbrain.knowledge.SectionInput;
import dev.openbrain.knowledge.SnapshotId;
import dev.openbrain.platform.ai.ChatModelGateway;
import dev.openbrain.platform.ai.PromptRef;
import dev.openbrain.proposals.application.PublishBatchProposal;
import jakarta.servlet.http.Cookie;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@AutoConfigureMockMvc
class DocRunControllerIT extends PostgresTestBase {

    private static final String PW = "Märchenwald#7!";
    private static final CommitSha CODE_SHA = new CommitSha("1".repeat(40));
    private static final CommitSha VAULT_SHA = new CommitSha("2".repeat(40));

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordHasher passwordHasher;
    @Autowired SaveSources saveSources;
    @Autowired SyncSourcesTable syncSourcesTable;
    @Autowired CatalogHolder catalogHolder;
    @Autowired EnvSource envSource;
    @Value("${open-brain.config:}") String configPath;
    @Autowired RunDocGeneration runDocGeneration;
    @Autowired KnowledgeWriter knowledgeWriter;

    @MockitoBean AccessScopeResolver scopes;
    @MockitoBean ShowGitLabConnection connection;
    @MockitoBean CodeReader codeReader;
    @MockitoBean ChatModelGateway chat;
    @MockitoBean PublishBatchProposal publishBatch;

    private record SignedIn(Cookie session, Cookie xsrf) {}

    private SourceId vaultId;
    private SourceId projectId;
    private UserId ownerId;
    private UserId otherId;
    private SignedIn owner;
    private SignedIn other;

    @BeforeEach
    void setUp() throws Exception {
        jdbc.update("delete from doc_run_file");
        jdbc.update("delete from doc_run");
        jdbc.update("delete from doc_summary");
        jdbc.update("delete from docgen_daily_usage");
        jdbc.update("delete from proposal");
        jdbc.update("delete from chunk");
        jdbc.update("delete from document");
        jdbc.update("delete from source_snapshot");
        jdbc.update("delete from spring_session");
        jdbc.update("delete from auth_event");
        jdbc.update("delete from user_token");
        jdbc.update("delete from app_user");

        saveSources.save(
                new SaveSources.VaultInput("wissen/company-vault", "main"),
                List.of(new SaveSources.ProjectInput(
                        "shop/backend", "Shop Backend", "main", "prod", List.of("docs/**/*.md"), "CHANGELOG.md", "README.md",
                        List.of("src/**"))));

        vaultId = new SourceId(Objects.requireNonNull(
                jdbc.queryForObject("select id from source where gitlab_path = 'wissen/company-vault'", Long.class)));
        projectId = new SourceId(Objects.requireNonNull(
                jdbc.queryForObject("select id from source where gitlab_path = 'shop/backend'", Long.class)));

        ownerId = createUser("owner@firma.de", "Owner");
        otherId = createUser("other@firma.de", "Other");
        when(scopes.resolve(ownerId)).thenReturn(scopeOf(vaultId, projectId));
        when(scopes.resolve(otherId)).thenReturn(scopeOf(vaultId));
        when(connection.show(any())).thenReturn(new GitLabConnectionView(
                GitLabConnectionView.State.CONNECTED, "mara", "Mara", List.of("read_api", "write_repository"), null, true, false, null));

        owner = signIn("owner@firma.de", "10.30.1.1");
        other = signIn("other@firma.de", "10.30.1.2");
    }

    @AfterEach
    void restoreCatalog() {
        jdbc.update("delete from doc_run_file");
        jdbc.update("delete from doc_run");
        jdbc.update("delete from doc_summary");
        jdbc.update("delete from docgen_daily_usage");
        jdbc.update("delete from proposal");
        jdbc.update("delete from chunk");
        jdbc.update("delete from document");
        jdbc.update("delete from source_snapshot");
        if (!configPath.isBlank()) {
            syncSourcesTable.sync(new LoadCatalog().load(Path.of(configPath), envSource.variables()));
            catalogHolder.reload();
        }
    }

    @Test
    void fullDocRunLifecycleRespectsAccessScopeConflictAndVaultPublish() throws Exception {
        when(codeReader.read(any())).thenReturn(new CodeReader.CodeSnapshot(
                CODE_SHA,
                List.of(new CodeReader.CodeFile("src/order/Order.java", "class Order {}", "h1"))));
        when(chat.structured(any(PromptRef.class), any(), eq(RunDocGeneration.GroupSummaryJson.class)))
                .thenReturn(new RunDocGeneration.GroupSummaryJson("order", "Bestellung", "Logik", List.of("Order"), List.of("R1")));
        when(chat.structured(any(PromptRef.class), any(), eq(RunDocGeneration.GeneratedDocSetJson.class)))
                .thenReturn(new RunDocGeneration.GeneratedDocSetJson(List.of(
                        new RunDocGeneration.GeneratedFileJson("spezifikation/index.md", "# Index\n\n- [[spezifikation/order]]"),
                        new RunDocGeneration.GeneratedFileJson("spezifikation/order.md", "# Order\n\nRegel 1."))));

        var startRes = mvc.perform(post("/api/doc-runs")
                        .cookie(owner.session(), owner.xsrf())
                        .header("X-XSRF-TOKEN", owner.xsrf().getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"source":%d,"template":"SPEC"}
                                """.formatted(projectId.value())))
                .andExpect(status().isAccepted())
                .andReturn();
        long runId = ((Number) JsonPath.read(startRes.getResponse().getContentAsString(), "$.id")).longValue();

        runDocGeneration.handle(new DocRunJobPayload(runId));

        // Owner sees DONE run + diff + ZIP
        mvc.perform(get("/api/doc-runs/" + runId).cookie(owner.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DONE"))
                .andExpect(jsonPath("$.files.length()").value(2));

        mvc.perform(get("/api/doc-runs/" + runId + "/diff").cookie(owner.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.head").value(runId))
                .andExpect(jsonPath("$.headCommit").value(CODE_SHA.value()))
                .andExpect(jsonPath("$.files.length()").value(2));

        mvc.perform(get("/api/doc-runs/" + runId + "/export.zip").cookie(owner.session()))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/octet-stream"));

        // Other user without access to projectId gets 404
        mvc.perform(get("/api/doc-runs/" + runId).cookie(other.session()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("DOCGEN_NOT_FOUND"));

        // Seed manual note in Vault -> publish returns 409 DOCGEN_CONFLICT with conflict path
        SnapshotId vaultSnap = knowledgeWriter.beginSnapshot(vaultId, RefKind.MAIN, VAULT_SHA);
        knowledgeWriter.addDocument(vaultSnap, new DocumentInput(
                "generiert/shop-backend/spezifikation/order.md",
                DocumentType.NOTE,
                "Order",
                Map.of("title", "Manuell"),
                List.of(),
                List.of(),
                List.of(new SectionInput(List.of(), "top", "Handgeschrieben", "c1", false)),
                VAULT_SHA,
                Instant.now(),
                "Mara"));
        knowledgeWriter.activate(vaultSnap);

        mvc.perform(post("/api/doc-runs/" + runId + "/publish")
                        .cookie(owner.session(), owner.xsrf())
                        .header("X-XSRF-TOKEN", owner.xsrf().getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"target\":\"VAULT\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DOCGEN_CONFLICT"))
                .andExpect(jsonPath("$.conflicts[0]").value("generiert/shop-backend/spezifikation/order.md"));

        // Replace manual note with generated:true -> publish succeeds
        SnapshotId vaultSnapGen = knowledgeWriter.beginSnapshot(vaultId, RefKind.MAIN, VAULT_SHA);
        knowledgeWriter.addDocument(vaultSnapGen, new DocumentInput(
                "generiert/shop-backend/spezifikation/order.md",
                DocumentType.NOTE,
                "Order",
                Map.of("generated", true),
                List.of(),
                List.of(),
                List.of(new SectionInput(List.of(), "top", "Alt", "c2", false)),
                VAULT_SHA,
                Instant.now(),
                "Mara"));
        knowledgeWriter.activate(vaultSnapGen);

        when(publishBatch.publish(any(), any(), any())).thenReturn(new PublishBatchProposal.BatchReceipt(
                42L,
                "open-brain/mara/doku-shop-backend-" + runId,
                "3".repeat(40),
                "https://gitlab.example/mr/42"));

        mvc.perform(post("/api/doc-runs/" + runId + "/publish")
                        .cookie(owner.session(), owner.xsrf())
                        .header("X-XSRF-TOKEN", owner.xsrf().getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"target\":\"VAULT\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.kind").value("VAULT"))
                .andExpect(jsonPath("$.branch").value("open-brain/mara/doku-shop-backend-" + runId));

        // Project without codePaths -> 422 DOCGEN_CODE_DISABLED
        saveSources.save(
                new SaveSources.VaultInput("wissen/company-vault", "main"),
                List.of(new SaveSources.ProjectInput(
                        "shop/backend", "Shop Backend", "main", "prod", List.of("docs/**/*.md"), "CHANGELOG.md", "README.md",
                        List.of())));
        mvc.perform(post("/api/doc-runs")
                        .cookie(owner.session(), owner.xsrf())
                        .header("X-XSRF-TOKEN", owner.xsrf().getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"source":%d,"template":"SPEC"}
                                """.formatted(projectId.value())))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("DOCGEN_CODE_DISABLED"));
    }

    private UserId createUser(String email, String name) {
        Long id = jdbc.queryForObject("""
                insert into app_user (email, name, role, status, password_hash, created_at, updated_at)
                values (?, ?, 'USER', 'ACTIVE', ?, now(), now())
                returning id
                """, Long.class, email, name, passwordHasher.hash(PW));
        return new UserId(Objects.requireNonNull(id));
    }

    private SignedIn signIn(String email, String remoteAddr) throws Exception {
        var seed = mvc.perform(get("/api/session").with(req -> {
            req.setRemoteAddr(remoteAddr);
            req.setSecure(true);
            return req;
        })).andReturn();
        Cookie xsrf = Objects.requireNonNull(seed.getResponse().getCookie("XSRF-TOKEN"));
        var res = mvc.perform(post("/api/session")
                        .with(req -> {
                            req.setRemoteAddr(remoteAddr);
                            req.setSecure(true);
                            return req;
                        })
                        .cookie(xsrf)
                        .header("X-XSRF-TOKEN", xsrf.getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"%s"}
                                """.formatted(email, PW)))
                .andExpect(status().isOk())
                .andReturn();
        Cookie nextXsrf = res.getResponse().getCookie("XSRF-TOKEN");
        if (nextXsrf != null) {
            xsrf = nextXsrf;
        }
        return new SignedIn(Objects.requireNonNull(res.getResponse().getCookie("SESSION")), xsrf);
    }
}
