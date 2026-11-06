package dev.openbrain.identity;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static dev.openbrain.identity.AccessScopeTestSupport.scopeOf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.MappingBuilder;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.http.Fault;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import dev.openbrain.catalog.Catalog;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.identity.IdentityTestSupport.Browser;
import dev.openbrain.identity.IdentityTestSupport.Res;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Deriving the {@link AccessScope} from what the person's PAT may read in GitLab. WireMock stands in for GitLab; the
 * database, the stored (encrypted) PAT and the Spring Security chain are real. Needs Docker (Testcontainers).
 */
@Import(AccessScopeResolverTest.ProbeRoutes.class)
class AccessScopeResolverTest extends IdentityTestBase {

    private static final Instant START = Instant.parse("2026-11-05T08:00:00Z");
    private static final String MARA = "mara@firma.de";
    private static final String BEA = "bea@firma.de";
    private static final String MARA_PAT = "glpat-mara-1";
    private static final String BEA_PAT = "glpat-bea-1";
    private static final String VAULT = "wissen/company-vault";
    private static final String SHOP = "shop/backend";
    private static final String SECRET = "secret/x";

    static final WireMockServer GITLAB = new WireMockServer(wireMockConfig().dynamicPort());

    static {
        GITLAB.start();
    }

    /** The example configuration with GitLab at the stand-in and a second project nobody here may read. */
    @DynamicPropertySource
    static void gitlabAtStandIn(DynamicPropertyRegistry registry) {
        registry.add("open-brain.config", AccessScopeResolverTest::configFile);
    }

    private static String configFile() {
        try {
            String example = Files.readString(Path.of("config/open-brain.example.yaml"), StandardCharsets.UTF_8);
            String secretProject = """
                      - project: secret/x
                        displayName: Geheimprojekt
                        developBranch: main
                        liveBranch: prod
                        changelog: CHANGELOG.md
                        readme: README.md
                        docs: ["docs/**/*.md"]

                    ai:""";
            String config = example.replace("https://gitlab.example.com", GITLAB.baseUrl())
                    .replace("\nai:", "\n" + secretProject);
            Path file = Files.createTempFile("open-brain-scope-test", ".yaml");
            file.toFile().deleteOnExit();
            Files.writeString(file, config);
            return file.toString();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** A test-only content route that takes the scope as a parameter, as every content controller will. */
    @TestConfiguration(proxyBeanMethods = false)
    static class ProbeRoutes {
        @Bean
        ScopeProbe scopeProbe() {
            return new ScopeProbe();
        }
    }

    @RestController
    static class ScopeProbe {
        @GetMapping("/api/scope-probe")
        Map<String, Object> probe(AccessScope scope) {
            return Map.of(
                    "user", scope.userId().value(),
                    "readable", scope.readable().stream().map(SourceId::value).sorted().toList());
        }
    }

    @Autowired
    AccessScopeResolver resolver;

    @Autowired
    Catalog catalog;

    private UserId user;
    private UserId newUser;
    private Browser mara;
    private SourceId vaultId;
    private SourceId shopId;
    private SourceId secretId;

    @BeforeEach
    void setUp() {
        clock.set(START);
        GITLAB.resetAll();
        vaultId = idOf(VAULT);
        shopId = idOf(SHOP);
        secretId = idOf(SECRET);
        stubPatSelf();
        user = createUser(MARA, Role.USER, PW);
        newUser = createUser("neu@firma.de", Role.USER, PW);
        mara = browser();
        assertThat(mara.signIn(MARA, PW).status()).isEqualTo(200);
        connect(mara, MARA, 42, MARA_PAT);
        stubTree(SHOP, 200);
    }

    // ---- the tests of the brief ----

    @Test
    void includesOnlyProjectsWhoseRepositoryIsReadable() {
        stubTree("shop/backend", 200);
        stubTree("secret/x", 404);
        assertThat(resolve(user).readable()).containsExactly(shopId);
    }

    @Test
    void guestWhoSeesProjectButNotFilesIsExcluded() {
        stubTree("shop/backend", 403);
        assertThat(resolve(user).canRead(shopId)).isFalse();
    }

    @Test
    void cachedFor5Minutes() {
        resolve(user);
        clock.plusMinutes(4);
        resolve(user);
        verifyTreeCalls(1);
        clock.plusMinutes(2);
        resolve(user);
        verifyTreeCalls(2);
    }

    @Test
    void gitlabDownKeepsScopeUpTo15Minutes() {
        resolve(user);
        gitlabDown();
        clock.plusMinutes(14);
        assertThat(resolve(user).canRead(shopId)).isTrue();
    }

    @Test
    void gitlabDownDeniesAfter15Minutes() {
        resolve(user);
        gitlabDown();
        clock.plusMinutes(16);
        assertThat(resolve(user).readable()).isEmpty();
    }

    @Test
    void revokedPatRequiresReconnectButKeepsSignIn() {
        resolve(user);
        stubUser(401);
        clock.plusMinutes(6);
        assertThatThrownBy(() -> resolve(user)).isInstanceOf(GitLabConnectionRequired.class);
        assertThat(get("/api/session").status()).isEqualTo(200);
    }

    @Test
    void userWithoutConnectionHasNoScope() {
        assertThatThrownBy(() -> resolve(newUser)).isInstanceOf(GitLabConnectionRequired.class);
    }

    // ---- more cases ----

    @Test
    void scopeBelongsToTheResolvedPerson() {
        AccessScope scope = resolve(user);
        assertThat(scope.userId()).isEqualTo(user);
        assertThat(scope.canRead(shopId)).isTrue();
        assertThat(scope.canRead(secretId)).isFalse();
    }

    @Test
    void oneUsersScopeIsNeverHandedToAnother() {
        UserId bea = createUser(BEA, Role.USER, PW);
        Browser beaBrowser = browser();
        assertThat(beaBrowser.signIn(BEA, PW).status()).isEqualTo(200);
        connect(beaBrowser, BEA, 43, BEA_PAT);
        stubTree(SHOP, 200, MARA_PAT);
        stubTree(SHOP, 404, BEA_PAT);
        stubTree(SECRET, 200, BEA_PAT);

        assertThat(resolve(user).readable()).containsExactly(shopId);
        AccessScope beas = resolve(bea);
        assertThat(beas.userId()).isEqualTo(bea);
        assertThat(beas.readable()).containsExactly(secretId);
        clock.plusMinutes(1);
        assertThat(resolve(user).readable()).containsExactly(shopId);
        assertThat(resolve(bea).readable()).containsExactly(secretId);
        // the grace period is per person as well
        gitlabDown();
        clock.plusMinutes(10);
        assertThat(resolve(user).readable()).containsExactly(shopId);
        assertThat(resolve(bea).readable()).containsExactly(secretId);
    }

    @Test
    void vaultIsCheckedLikeEveryProject() {
        stubTree(VAULT, 200);
        assertThat(resolve(user).readable()).containsExactlyInAnyOrder(vaultId, shopId);
    }

    @Test
    void emptyRepositoryIsNotReadable() {
        stubTree(SHOP, 404);
        assertThat(resolve(user).readable()).isEmpty();
    }

    @Test
    void everyConfiguredSourceIsCheckedWithThePatAsHeaderOnly() {
        resolve(user);
        for (String path : List.of(VAULT, SHOP, SECRET)) {
            List<LoggedRequest> calls = GITLAB.findAll(getRequestedFor(urlEqualTo(treeUrl(path))));
            assertThat(calls).as(path).hasSize(1);
            assertThat(calls.getFirst().getHeader("PRIVATE-TOKEN")).isEqualTo(MARA_PAT);
        }
        assertThat(GITLAB.getAllServeEvents())
                .allSatisfy(e -> assertThat(e.getRequest().getUrl()).doesNotContain(MARA_PAT));
    }

    @Test
    void userIsCheckedBeforeTheRepositories() {
        stubUser(401);
        assertThatThrownBy(() -> resolve(user)).isInstanceOf(GitLabConnectionRequired.class);
        assertThat(GITLAB.findAll(getRequestedFor(urlPathMatching(".*/repository/tree")))).isEmpty();
    }

    @Test
    void cacheEndsAtExactlyFiveMinutes() {
        resolve(user);
        clock.plusMinutes(5);
        resolve(user);
        verifyTreeCalls(2);
    }

    @Test
    void graceEndsAtExactlyFifteenMinutes() {
        resolve(user);
        gitlabDown();
        clock.plusMinutes(15);
        assertThat(resolve(user).readable()).isEmpty();
    }

    @Test
    void graceCountsFromTheLastSuccessfulCheck() {
        resolve(user);
        gitlabDown();
        clock.plusMinutes(10);
        assertThat(resolve(user).canRead(shopId)).isTrue();
        clock.plusMinutes(6);
        assertThat(resolve(user).readable()).isEmpty();
    }

    @Test
    void gitlabDownWithoutEarlierScopeDeniesEverything() {
        gitlabDown();
        assertThat(resolve(user).readable()).isEmpty();
    }

    @Test
    void gitlabBackAfterOutageGivesFreshScope() {
        resolve(user);
        gitlabDown();
        clock.plusMinutes(20);
        assertThat(resolve(user).readable()).isEmpty();
        GITLAB.resetAll();
        stubUserFor(MARA_PAT, 42, MARA);
        stubTree(SHOP, 200);
        assertThat(resolve(user).readable()).containsExactly(shopId);
    }

    @Test
    void oneUnreachableRepositoryCountsAsGitlabDown() {
        resolve(user);
        stubTree(SECRET, 503);
        stubTree(SHOP, 404);
        clock.plusMinutes(6);
        // the incomplete check does not replace the last full one
        assertThat(resolve(user).readable()).containsExactly(shopId);
        clock.plusMinutes(10);
        assertThat(resolve(user).readable()).isEmpty();
    }

    @Test
    void revokedPatDuringRepositoryCheckRequiresReconnect() {
        stubTree(SECRET, 401);
        assertThatThrownBy(() -> resolve(user)).isInstanceOf(GitLabConnectionRequired.class);
    }

    @Test
    void revokedPatDropsTheCachedScope() {
        resolve(user);
        stubUser(401);
        clock.plusMinutes(6);
        assertThatThrownBy(() -> resolve(user)).isInstanceOf(GitLabConnectionRequired.class);
        // GitLab down right after: the old scope must not come back through the grace period
        gitlabDown();
        clock.plusMinutes(1);
        assertThat(resolve(user).readable()).isEmpty();
    }

    @Test
    void disconnectEndsTheCachedScopeAtOnce() {
        resolve(user);
        assertThat(mara.delete("/api/gitlab-connection").status()).isEqualTo(204);
        assertThatThrownBy(() -> resolve(user)).isInstanceOf(GitLabConnectionRequired.class);
    }

    @Test
    void newPatIsCheckedAgainInsideTheFiveMinutes() {
        assertThat(resolve(user).readable()).containsExactly(shopId);
        stubTree(SHOP, 404, "glpat-mara-2");
        connect(mara, MARA, 42, "glpat-mara-2");
        clock.plusMinutes(1);
        assertThat(resolve(user).readable()).isEmpty();
    }

    @Test
    void controllerReceivesTheScopeOfTheSignedInPerson() {
        Res res = get("/api/scope-probe");
        assertThat(res.status()).isEqualTo(200);
        assertThat(res.json("user")).isEqualTo((int) user.value());
        assertThat(res.json("readable")).isEqualTo(List.of((int) shopId.value()));
    }

    @Test
    void controllerAnswersConnectionRequiredWhenPatIsRevoked() {
        stubUser(401);
        Res res = get("/api/scope-probe");
        assertThat(res.status()).isEqualTo(403);
        assertThat(res.json("code")).isEqualTo("GITLAB_CONNECTION_REQUIRED");
        assertThat(res.body()).doesNotContain(MARA_PAT);
        assertThat(get("/api/session").status()).isEqualTo(200);
    }

    @Test
    void controllerWithoutSessionAnswers401() {
        assertThat(browser().get("/api/scope-probe").status()).isEqualTo(401);
    }

    @Test
    void canReadAllNeedsEverySource() {
        AccessScope scope = scopeOf(vaultId, shopId);
        assertThat(scope.canReadAll(List.of(vaultId, shopId))).isTrue();
        assertThat(scope.canReadAll(List.of(vaultId, secretId))).isFalse();
        assertThat(scope.canReadAll(List.of())).isFalse();
        assertThat(scope.readable()).containsExactlyInAnyOrder(vaultId, shopId);
    }

    @Test
    void readableCannotBeChangedFromOutside() {
        AccessScope scope = resolve(user);
        assertThatThrownBy(() -> scope.readable().add(secretId)).isInstanceOf(UnsupportedOperationException.class);
        assertThat(scope.canRead(secretId)).isFalse();
    }

    // ---- helpers ----

    private AccessScope resolve(UserId id) {
        return resolver.resolve(id);
    }

    private Res get(String path) {
        return mara.get(path);
    }

    private SourceId idOf(String path) {
        return catalog.byGitlabPath(path).orElseThrow().id();
    }

    /** Connects the account with the given PAT; GitLab reports the account behind that PAT only for that PAT. */
    private void connect(Browser browser, String email, long gitlabId, String pat) {
        stubUserFor(pat, gitlabId, email);
        assertThat(browser.put("/api/gitlab-connection", "{\"pat\":\"" + pat + "\"}").status()).isEqualTo(200);
    }

    private static void stubUserFor(String pat, long gitlabId, String email) {
        GITLAB.stubFor(WireMock.get("/api/v4/user")
                .withHeader("PRIVATE-TOKEN", equalTo(pat))
                .willReturn(okJson("{\"id\":" + gitlabId + ",\"username\":\"" + email.substring(0, email.indexOf('@'))
                        + "\",\"name\":\"Test\",\"email\":\"" + email + "\",\"state\":\"active\"}")));
    }

    private static void stubUser(int status) {
        GITLAB.stubFor(WireMock.get("/api/v4/user").willReturn(aResponse()
                .withStatus(status)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"message\":\"" + status + " Unauthorized\"}")));
    }

    private static void stubPatSelf() {
        GITLAB.stubFor(WireMock.get("/api/v4/personal_access_tokens/self").willReturn(okJson(
                "{\"id\":7,\"name\":\"Open Brain\",\"revoked\":false,\"active\":true,"
                        + "\"scopes\":[\"read_api\",\"write_repository\"],\"expires_at\":\"2027-01-01\"}")));
    }

    private static void stubTree(String path, int status) {
        GITLAB.stubFor(tree(path, status));
    }

    private static void stubTree(String path, int status, String pat) {
        GITLAB.stubFor(tree(path, status).withHeader("PRIVATE-TOKEN", equalTo(pat)));
    }

    private static MappingBuilder tree(String path, int status) {
        return WireMock.get(urlEqualTo(treeUrl(path)))
                .willReturn(status == 200
                        ? okJson("[{\"id\":\"a1\",\"name\":\"README.md\",\"type\":\"blob\",\"path\":\"README.md\"}]")
                        : aResponse()
                                .withStatus(status)
                                .withHeader("Content-Type", "application/json")
                                .withBody("{\"message\":\"" + status + "\"}"));
    }

    private static String treeUrl(String path) {
        return "/api/v4/projects/" + path.replace("/", "%2F") + "/repository/tree?per_page=1";
    }

    private static void verifyTreeCalls(int count) {
        GITLAB.verify(count, getRequestedFor(urlEqualTo(treeUrl(SHOP))));
    }

    private static void gitlabDown() {
        GITLAB.stubFor(WireMock.get(anyUrl()).willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));
    }
}
