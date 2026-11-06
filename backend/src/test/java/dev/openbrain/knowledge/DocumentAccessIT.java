package dev.openbrain.knowledge;

import static dev.openbrain.identity.AccessScopeTestSupport.scopeOf;
import static dev.openbrain.knowledge.KnowledgeTestData.doc;
import static dev.openbrain.knowledge.KnowledgeTestData.linkTo;
import static dev.openbrain.knowledge.KnowledgeTestData.note;
import static dev.openbrain.knowledge.KnowledgeTestData.sha;
import static dev.openbrain.knowledge.KnowledgeTestData.sourceId;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.jayway.jsonpath.JsonPath;
import dev.openbrain.PostgresTestBase;
import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.identity.AccessScopeResolver;
import dev.openbrain.identity.Role;
import dev.openbrain.identity.application.GitLabConnectionView;
import dev.openbrain.identity.application.InviteUser;
import dev.openbrain.identity.application.ShowGitLabConnection;
import dev.openbrain.identity.application.port.PasswordHasher;
import dev.openbrain.identity.domain.PasswordPolicy;
import jakarta.servlet.http.Cookie;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/**
 * The document and vault endpoints through the real Spring Security chain and a real session. Only the GitLab side is
 * stood in for: the scope resolver answers with the sources the test names, and the connection counts as present.
 */
@AutoConfigureMockMvc
class DocumentAccessIT extends PostgresTestBase {

    private static final String EMAIL = "mara@firma.de";
    private static final String PW = "Märchenwald#7!";
    private static final AtomicInteger NEXT_IP = new AtomicInteger(1);

    @MockitoBean
    AccessScopeResolver scopes;

    @MockitoBean
    ShowGitLabConnection connection;

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    InviteUser inviteUser;

    @Autowired
    PasswordHasher passwordHasher;

    @Autowired
    KnowledgeWriter writer;

    SourceId shop;
    SourceId secret;
    SourceId vault;

    private final Map<String, Cookie> cookies = new LinkedHashMap<>();
    private String ip = "";

    @BeforeEach
    void setUp() {
        jdbc.update("delete from source_snapshot");
        jdbc.update("delete from spring_session");
        jdbc.update("delete from auth_event");
        jdbc.update("delete from user_token");
        jdbc.update("delete from app_user");
        shop = sourceId(jdbc, "shop/backend");
        secret = shop;
        vault = sourceId(jdbc, "wissen/company-vault");

        SnapshotId live = writer.beginSnapshot(shop, RefKind.LIVE, sha(10));
        writer.addDocument(live, doc("README.md", DocumentType.README, "Shop live"));
        writer.recordCommitsBehind(live, "README.md", 34);
        writer.activate(live);
        SnapshotId develop = writer.beginSnapshot(shop, RefKind.DEVELOP, sha(11));
        writer.addDocument(develop, doc("README.md", DocumentType.README, "Shop develop"));
        writer.activate(develop);
        SnapshotId main = writer.beginSnapshot(vault, RefKind.MAIN, sha(12));
        writer.addDocument(main, note("fachlich/Versand.md", Map.of("projects", List.of("shop/backend")), List.of()));
        writer.addDocument(main, note("fachlich/Retoure.md", Map.of(), List.of(linkTo("fachlich/Versand.md"))));
        writer.activate(main);

        when(connection.show(any())).thenReturn(new GitLabConnectionView(
                GitLabConnectionView.State.CONNECTED, "mara", "Mara", List.of("read_api"), null, true, false, null));
        cookies.clear();
        ip = "10.20." + (NEXT_IP.get() / 250) + "." + (NEXT_IP.getAndIncrement() % 250 + 1);
        signIn();
    }

    // --- from the brief ---

    @Test
    void documentOfForeignSourceReturns404() {
        userWithout(secret);
        assertThat(get("/api/documents?source=" + secret.value() + "&path=README.md").status()).isEqualTo(404);
    }

    @Test
    void treeAndGraphHideForeignSources() {
        userWithoutVault();
        assertThat(get("/api/vault/graph").list("nodes")).isEmpty();
        assertThat(get("/api/vault/tree").list("notes")).isEmpty();
    }

    @Test
    void defaultRefIsLive() {
        userWith(shop);
        assertThat(get("/api/documents?source=" + shop.value() + "&path=README.md").json("ref")).isEqualTo("LIVE");
    }

    @Test
    void freshnessShowsCommitsBehind() {
        userWith(shop);
        assertThat(get("/api/documents?source=" + shop.value() + "&path=README.md").json("freshness.commitsBehind"))
                .isEqualTo(34);
    }

    // --- no leak through status or body ---

    @Test
    void foreignDocumentLooksExactlyLikeAMissingOne() {
        userWithout(secret);
        Res foreign = get("/api/documents?source=" + secret.value() + "&path=README.md");
        userWith(shop);
        Res missing = get("/api/documents?source=" + shop.value() + "&path=README.md.missing");
        Res noSuchSource = get("/api/documents?source=999999&path=README.md");

        for (Res r : List.of(foreign, missing, noSuchSource)) {
            assertThat(r.status()).isEqualTo(404);
            assertThat(r.json("code")).isEqualTo("DOCUMENT_NOT_FOUND");
            assertThat(r.json("detail")).isEqualTo(missing.json("detail"));
        }
        assertThat(foreign.body()).doesNotContain("README", "shop");
    }

    @Test
    void vaultNoteWithoutRefIsMain() {
        userWith(vault);
        Res res = get("/api/documents?source=" + vault.value() + "&path=fachlich/Retoure.md");
        assertThat(res.status()).isEqualTo(200);
        assertThat(res.json("ref")).isEqualTo("MAIN");
    }

    @Test
    void foreignVaultWithoutRefLooksLikeAMissingNote() {
        userWithoutVault();
        Res foreign = get("/api/documents?source=" + vault.value() + "&path=fachlich/Retoure.md");
        userWith(vault);
        Res missing = get("/api/documents?source=" + vault.value() + "&path=fachlich/Fehlt.md");

        assertThat(missing.status()).isEqualTo(404);
        assertThat(foreign.status()).isEqualTo(404);
        assertThat(withoutCorrelation(foreign.body())).isEqualTo(withoutCorrelation(missing.body()));
    }

    @Test
    void backlinksOfForeignVaultReturn404() {
        userWithoutVault();
        assertThat(get("/api/vault/backlinks?path=fachlich/Versand.md").status()).isEqualTo(404);
    }

    @Test
    void backlinksAndTreeForVaultReaders() {
        userWith(vault);
        Res backlinks = get("/api/vault/backlinks?path=fachlich/Versand.md");
        assertThat(backlinks.list("backlinks")).hasSize(1);
        assertThat(backlinks.json("backlinks[0].path")).isEqualTo("fachlich/Retoure.md");
        assertThat(get("/api/vault/tree").list("notes")).hasSize(2);
        assertThat(get("/api/vault/graph").list("nodes")).hasSize(2);
    }

    @Test
    void graphShowsProjectsOnlyWhenReadable() {
        userWith(vault, shop);
        assertThat(get("/api/vault/graph").list("nodes")).hasSize(3);
    }

    @Test
    void developRefOnRequest() {
        userWith(shop);
        Res res = get("/api/documents?source=" + shop.value() + "&path=README.md&ref=develop");
        assertThat(res.json("ref")).isEqualTo("DEVELOP");
        assertThat(res.json("sections[0].text")).isEqualTo("Shop develop");
    }

    @Test
    void unknownRefIs400() {
        userWith(shop);
        assertThat(get("/api/documents?source=" + shop.value() + "&path=README.md&ref=prod").status()).isEqualTo(400);
    }

    @Test
    void vaultNoteIsReadWithRefMain() {
        userWith(vault);
        Res res = get("/api/documents?source=" + vault.value() + "&path=fachlich/Retoure.md&ref=main");
        assertThat(res.json("ref")).isEqualTo("MAIN");
        assertThat(res.json("links[0].targetPath")).isEqualTo("fachlich/Versand.md");
    }

    @Test
    void withoutSessionIs401() {
        cookies.clear();
        assertThat(get("/api/vault/tree").status()).isEqualTo(401);
    }

    // --- helpers ---

    /** The body without its correlation id, which differs per request. */
    private static String withoutCorrelation(String body) {
        return body.replaceAll("\"correlationId\":\"[^\"]*\"", "\"correlationId\":\"-\"");
    }

    private void userWith(SourceId... readable) {
        when(scopes.resolve(any())).thenReturn(scopeOf(readable));
    }

    private void userWithout(SourceId hidden) {
        userWith(hidden.equals(vault) ? shop : vault);
    }

    private void userWithoutVault() {
        userWith(shop);
    }

    private void signIn() {
        var invitation = inviteUser.invite(null, EMAIL, "Mara", Role.USER);
        jdbc.update(
                "update app_user set password_hash = ?, status = 'ACTIVE' where id = ?",
                passwordHasher.hash(PasswordPolicy.normalize(PW)),
                invitation.user().id().value());
        send(MockMvcRequestBuilders.get("/api/session"));
        Cookie csrf = Objects.requireNonNull(cookies.get("XSRF-TOKEN"), "no CSRF cookie");
        Res res = send(MockMvcRequestBuilders.post("/api/session")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + EMAIL + "\",\"password\":\"" + PW + "\"}")
                .header("X-XSRF-TOKEN", csrf.getValue()));
        assertThat(res.status()).isEqualTo(200);
    }

    private Res get(String path) {
        return send(MockMvcRequestBuilders.get(path));
    }

    private Res send(MockHttpServletRequestBuilder request) {
        request.with(r -> {
            r.setRemoteAddr(ip);
            return r;
        });
        if (!cookies.isEmpty()) {
            request.cookie(cookies.values().toArray(Cookie[]::new));
        }
        try {
            MockHttpServletResponse response = mvc.perform(request).andReturn().getResponse();
            for (Cookie c : response.getCookies()) {
                if (c.getMaxAge() == 0 || c.getValue().isEmpty()) {
                    cookies.remove(c.getName());
                } else {
                    cookies.put(c.getName(), c);
                }
            }
            return new Res(response.getStatus(), response.getContentAsString());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    record Res(int status, String body) {
        @Nullable Object json(String field) {
            return JsonPath.read(body, "$." + field);
        }

        List<?> list(String field) {
            if (status != 200) {
                throw new AssertionError("status " + status + ": " + body);
            }
            Object value = JsonPath.read(body, "$." + field);
            if (!(value instanceof List<?> l)) {
                throw new AssertionError("no list " + field + " in " + body);
            }
            return l;
        }
    }
}
