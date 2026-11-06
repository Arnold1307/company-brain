package dev.openbrain.identity;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.http.Fault;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import dev.openbrain.identity.IdentityTestSupport.Browser;
import dev.openbrain.identity.IdentityTestSupport.Res;
import dev.openbrain.identity.application.PurgeInactivePats;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Arrays;
import java.util.Map;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Connecting a GitLab account with a personal access token (PAT). WireMock stands in for GitLab; the database, the
 * Spring Security chain and the token cipher are real. Needs Docker (Testcontainers).
 */
@ExtendWith(OutputCaptureExtension.class)
@Import(ConnectGitLabIT.StandInRoutes.class)
class ConnectGitLabIT extends IdentityTestBase {

    private static final String MARA = "mara@firma.de";
    private static final long GITLAB_ID = 42;
    private static final Instant START = Instant.parse("2026-11-05T08:00:00Z");

    static final WireMockServer GITLAB = new WireMockServer(wireMockConfig().dynamicPort());

    static {
        GITLAB.start();
    }

    /** The example configuration with GitLab pointing at the stand-in. */
    @DynamicPropertySource
    static void gitlabAtStandIn(DynamicPropertyRegistry registry) {
        registry.add("open-brain.config", ConnectGitLabIT::configFile);
    }

    private static String configFile() {
        try {
            String example = Files.readString(Path.of("config/open-brain.example.yaml"), StandardCharsets.UTF_8);
            Path file = Files.createTempFile("open-brain-gitlab-it", ".yaml");
            file.toFile().deleteOnExit();
            Files.writeString(file, example.replace("https://gitlab.example.com", GITLAB.baseUrl()));
            return file.toString();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Ruling R5: {@code /api/onboarding} (Task 13) and {@code /api/changes} (Task 17) do not exist yet. These test-only
     * routes stand in for them so the connection filter can be checked; the real endpoints are tested in their tasks.
     */
    @TestConfiguration(proxyBeanMethods = false)
    static class StandInRoutes {
        @Bean
        Routes standInRoutes() {
            return new Routes();
        }
    }

    @RestController
    static class Routes {
        @GetMapping("/api/onboarding")
        Map<String, Object> onboarding() {
            return Map.of("step", 1);
        }

        @GetMapping("/api/changes")
        Map<String, Object> changes() {
            return Map.of("items", java.util.List.of());
        }
    }

    @Autowired
    PurgeInactivePats purgeInactivePats;

    private CapturedOutput output;
    private UserId maraId;
    private Browser mara;
    private Browser admin;

    @BeforeEach
    void setUp(CapturedOutput output) {
        this.output = output;
        clock.set(START);
        GITLAB.resetAll();
        stubValid();
        maraId = createUser(MARA, Role.USER, PW);
        createUser("chefin@firma.de", Role.ADMIN, PW);
        mara = browser();
        assertThat(mara.signIn(MARA, PW).status()).isEqualTo(200);
        admin = browser();
        assertThat(admin.signIn("chefin@firma.de", PW).status()).isEqualTo(200);
    }

    // ---- the tests of the brief ----

    @Test
    void validPatIsStoredEncrypted() {
        stubUser("mara@firma.de");
        stubPatSelf("2027-01-01", "read_api", "write_repository");
        assertThat(put(pat("glpat-x")).status()).isEqualTo(200);
        assertThat(rawColumn("gitlab_connection", "pat_cipher")).doesNotContain("glpat-x");
    }

    @Test
    void responseNeverContainsPat() {
        stubValid();
        assertThat(put(pat("glpat-x")).body()).doesNotContain("glpat-x");
        assertThat(get("/api/gitlab-connection").body()).doesNotContain("glpat-x");
    }

    @Test
    void invalidPatIsExplained() {
        stubUser(401);
        assertThat(put(pat("x")).json("code")).isEqualTo("PAT_INVALID");
    }

    @Test
    void readApiOnlyIsAllowedButCannotPropose() {
        stubPatSelf("2027-01-01", "read_api");
        assertThat(put(pat("x")).json("canPropose")).isEqualTo(false);
    }

    @Test
    void missingReadApiIsRejected() {
        stubPatSelf("2027-01-01", "read_user");
        assertThat(put(pat("x")).json("code")).isEqualTo("SCOPE_MISSING");
    }

    @Test
    void unknownExpiryIsTolerated() {
        stubPatSelf(403);
        assertThat(put(pat("x")).status()).isEqualTo(200);
    }

    @Test
    void otherPersonsPatIsRejected() {
        stubUser("fremd@firma.de");
        assertThat(put(pat("x")).json("code")).isEqualTo("EMAIL_MISMATCH");
        assertThat(rowCount("gitlab_connection")).isZero();
    }

    @Test
    void emailComparisonIgnoresCase() {
        stubUser("MARA@firma.de");
        assertThat(put(pat("x")).status()).isEqualTo(200);
    }

    @Test
    void adminAssignedUsernameAllowsDifferentMail() {
        assignGitlabUsername("mweber");
        stubUser("anders@firma.de", "mweber");
        assertThat(put(pat("x")).status()).isEqualTo(200);
    }

    @Test
    void sameGitlabAccountCannotConnectTwice() {
        UserId userA = maraId;
        UserId userB = createUser("bea@firma.de", Role.USER, PW);
        assertThat(connectAs(userA).status()).isEqualTo(200);
        assertThat(connectAs(userB).json("code")).isEqualTo("GITLAB_ACCOUNT_TAKEN");
    }

    @Test
    void gitlabDownIsNotCalledInvalid() {
        gitlabDown();
        assertThat(put(pat("x")).json("code")).isEqualTo("GITLAB_UNAVAILABLE");
    }

    @Test
    void patSurvivesSignOut() {
        connect();
        signOut();
        signIn();
        assertThat(get("/api/gitlab-connection").json("state")).isEqualTo("CONNECTED");
    }

    @Test
    void disconnectDeletesPat() {
        connect();
        delete("/api/gitlab-connection");
        assertThat(rawColumn("gitlab_connection", "pat_cipher")).isNull();
    }

    @Test
    void deactivatedUserLosesPat() {
        connect();
        deactivate();
        assertThat(rawColumn("gitlab_connection", "pat_cipher")).isNull();
    }

    @Test
    void purgedAfter90InactiveDays() {
        connect();
        clock.plusDays(91);
        purge();
        assertThat(rawColumn("gitlab_connection", "pat_cipher")).isNull();
    }

    @Test
    void contentWithoutConnectionIsBlocked() {
        signIn();
        assertThat(get("/api/changes").json("code")).isEqualTo("GITLAB_CONNECTION_REQUIRED");
    }

    @Test
    void profileAndOnboardingStayReachable() {
        signIn();
        assertThat(get("/api/session").status()).isEqualTo(200);
        assertThat(get("/api/onboarding").status()).isEqualTo(200);
    }

    // ---- stricter checks around the brief ----

    @Test
    void responseShowsAccountScopesAndExpiry() {
        Res r = put(pat("glpat-x"));
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.json("state")).isEqualTo("CONNECTED");
        assertThat(r.json("username")).isEqualTo("mara");
        assertThat(r.json("name")).isEqualTo("Mara Weber");
        assertThat(r.json("scopes")).asString().contains("read_api", "write_repository");
        assertThat(r.json("expiresAt")).isEqualTo("2027-01-01");
        assertThat(r.json("canPropose")).isEqualTo(true);
        assertThat(r.json("scopesBroad")).isEqualTo(false);
        assertThat(r.json("scopeHint")).isNull();
        assertThat(get("/api/gitlab-connection").body()).isEqualTo(r.body());
    }

    @Test
    void fullApiScopeIsAcceptedButFlaggedAsBroad() {
        stubPatSelf("2027-01-01", "api");
        Res r = put(pat("x"));
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.json("canPropose")).isEqualTo(true);
        assertThat(r.json("scopesBroad")).isEqualTo(true);
        assertThat(r.json("scopeHint")).isEqualTo("Der Zugang hat mehr Rechte als nötig");
        assertThat(get("/api/gitlab-connection").json("scopesBroad")).isEqualTo(true);
    }

    @Test
    void unknownScopesAreNotFlaggedAsBroad() {
        stubPatSelf(403);
        assertThat(put(pat("x")).json("scopesBroad")).isEqualTo(false);
    }

    @Test
    void storedPatDecryptsToTheOriginalAndNoColumnHoldsItInClear() {
        put(pat("glpat-x"));
        String allColumns = rows("gitlab_connection").stream()
                .flatMap(row -> row.values().stream())
                .map(v -> v instanceof byte[] b ? new String(b, StandardCharsets.ISO_8859_1) : String.valueOf(v))
                .collect(Collectors.joining("|"));
        assertThat(allColumns).doesNotContain("glpat-x");
        assertThat(patVault.patOf(maraId)).isEqualTo("glpat-x");
    }

    @Test
    void patGoesToGitLabOnlyAsHeaderNeverInTheUrl() {
        put(pat("glpat-x"));
        GITLAB.verify(getRequestedFor(urlEqualTo("/api/v4/user")).withHeader("PRIVATE-TOKEN", equalTo("glpat-x")));
        GITLAB.verify(getRequestedFor(urlEqualTo("/api/v4/personal_access_tokens/self"))
                .withHeader("PRIVATE-TOKEN", equalTo("glpat-x")));
        for (LoggedRequest request : GITLAB.findAll(anyRequestedFor(anyUrl()))) {
            assertThat(request.getAbsoluteUrl()).doesNotContain("glpat-x");
        }
    }

    @Test
    void patNeverAppearsInLogsOrErrors() {
        String secret = "ob-secret-4711-not-a-known-pattern";
        assertThat(put(pat(secret)).status()).isEqualTo(200);
        stubUser(401);
        assertThat(put(pat(secret)).body()).doesNotContain(secret);
        gitlabDown();
        assertThat(put(pat(secret)).body()).doesNotContain(secret);
        delete("/api/gitlab-connection");
        assertThat(output.getAll()).doesNotContain(secret);
    }

    @Test
    void expiredPatIsExplained() {
        GITLAB.stubFor(WireMock.get("/api/v4/user").willReturn(aResponse()
                .withStatus(401)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"error\":\"invalid_token\",\"error_description\":\"Token has expired.\"}")));
        assertThat(put(pat("x")).json("code")).isEqualTo("PAT_EXPIRED");
    }

    @Test
    void expiryDateInThePastIsExplained() {
        stubPatSelf("2026-11-05", "read_api");
        assertThat(put(pat("x")).json("code")).isEqualTo("PAT_EXPIRED");
    }

    @Test
    void unknownExpiryLeavesScopesOpenAndProposalsToTheFirstPush() {
        stubPatSelf(403);
        Res r = put(pat("x"));
        assertThat(r.json("expiresAt")).isNull();
        assertThat(r.json("scopes")).isNull();
        assertThat(r.json("canPropose")).isEqualTo(true);
    }

    @Test
    void missingEmailCountsAsMismatch() {
        GITLAB.stubFor(WireMock.get("/api/v4/user").willReturn(okJson(
                "{\"id\":42,\"username\":\"mara\",\"name\":\"Mara Weber\",\"state\":\"active\"}")));
        assertThat(put(pat("x")).json("code")).isEqualTo("EMAIL_MISMATCH");
    }

    @Test
    void gitlabServerErrorIsUnavailable() {
        GITLAB.stubFor(WireMock.get("/api/v4/user").willReturn(aResponse().withStatus(503)));
        Res r = put(pat("x"));
        assertThat(r.status()).isEqualTo(503);
        assertThat(r.json("code")).isEqualTo("GITLAB_UNAVAILABLE");
    }

    @Test
    void malformedPatIsRefusedWithoutAskingGitLab() {
        assertThat(put(pat("glpat-x\\r\\nX-Evil: 1")).json("code")).isEqualTo("PAT_INVALID");
        assertThat(put(pat("   ")).json("code")).isEqualTo("PAT_INVALID");
        assertThat(put(pat("a".repeat(1025))).json("code")).isEqualTo("PAT_INVALID");
        assertThat(GITLAB.findAll(anyRequestedFor(anyUrl()))).isEmpty();
    }

    @Test
    void failedReplacementKeepsTheWorkingConnection() {
        connect();
        stubUser(401);
        assertThat(put(pat("y")).json("code")).isEqualTo("PAT_INVALID");
        assertThat(get("/api/gitlab-connection").json("state")).isEqualTo("CONNECTED");
        assertThat(patVault.patOf(maraId)).isEqualTo("glpat-x");
    }

    @Test
    void contentOpensOnceConnectedAndClosesAfterDisconnect() {
        connect();
        assertThat(get("/api/changes").status()).isEqualTo(200);
        delete("/api/gitlab-connection");
        Res r = get("/api/changes");
        assertThat(r.status()).isEqualTo(403);
        assertThat(r.json("code")).isEqualTo("GITLAB_CONNECTION_REQUIRED");
        assertThat(get("/api/gitlab-connection").json("state")).isEqualTo("NOT_CONNECTED");
    }

    @Test
    void expiredConnectionBlocksContentButKeepsSignIn() {
        stubPatSelf("2026-11-10", "read_api", "write_repository");
        assertThat(put(pat("x")).status()).isEqualTo(200);
        clock.plusDays(5);
        signIn();
        assertThat(get("/api/changes").json("code")).isEqualTo("GITLAB_CONNECTION_REQUIRED");
        assertThat(get("/api/gitlab-connection").json("state")).isEqualTo("EXPIRED");
        assertThat(get("/api/session").status()).isEqualTo(200);
    }

    @Test
    void sessionReportsTheConnection() {
        assertThat(get("/api/session").json("gitlab.state")).isEqualTo("NOT_CONNECTED");
        connect();
        Res session = get("/api/session");
        assertThat(session.json("gitlab.state")).isEqualTo("CONNECTED");
        assertThat(session.json("gitlab.username")).isEqualTo("mara");
        assertThat(session.json("gitlab.expiresAt")).isEqualTo("2027-01-01");
        assertThat(session.json("gitlab.canPropose")).isEqualTo(true);
        assertThat(session.body()).doesNotContain("glpat-x");
    }

    @Test
    void sameAccountViaAssignedUsernameIsTakenToo() {
        connect();
        UserId bea = createUser("bea@firma.de", Role.USER, PW);
        assertThat(admin.patch("/api/admin/users/" + bea.value(), "{\"gitlabUsername\":\"mara\"}").status())
                .isEqualTo(200);
        Browser b = browser();
        b.signIn("bea@firma.de", PW);
        assertThat(b.put("/api/gitlab-connection", pat("glpat-x")).json("code")).isEqualTo("GITLAB_ACCOUNT_TAKEN");
    }

    @Test
    void disconnectedGitlabAccountIsFreeAgain() {
        UserId bea = createUser("bea@firma.de", Role.USER, PW);
        assertThat(connectAs(maraId).status()).isEqualTo(200);
        delete("/api/gitlab-connection");
        assertThat(connectAs(bea).status()).isEqualTo(200);
    }

    @Test
    void assignedUsernameMustNotAllowOtherGitlabAccounts() {
        assignGitlabUsername("mweber");
        stubUser("anders@firma.de", "jemand");
        assertThat(put(pat("x")).json("code")).isEqualTo("EMAIL_MISMATCH");
    }

    @Test
    void changedUsernameEndsConnectionAdmittedByTheOldOne() {
        connectViaUsername("mweber");
        assignGitlabUsername("mweber2");
        assertThat(rawColumn("gitlab_connection", "pat_cipher")).isNull();
        assertThat(get("/api/gitlab-connection").json("state")).isEqualTo("NOT_CONNECTED");
        assertThat(get("/api/changes").json("code")).isEqualTo("GITLAB_CONNECTION_REQUIRED");
        assertThat(lastAuditEvent()).isEqualTo("GITLAB_DISCONNECTED");
    }

    @Test
    void removedUsernameEndsConnectionAdmittedByIt() {
        connectViaUsername("mweber");
        assignGitlabUsername("");
        assertThat(rawColumn("gitlab_connection", "pat_cipher")).isNull();
        assertThat(lastAuditEvent()).isEqualTo("GITLAB_DISCONNECTED");
        assertThat(rawColumn("app_user", "gitlab_username", "id = " + maraId.value())).isNull();
    }

    @Test
    void sameUsernameAgainKeepsTheConnection() {
        connectViaUsername("mweber");
        assignGitlabUsername("MWeber");
        assertThat(rawColumn("gitlab_connection", "pat_cipher")).isNotNull();
    }

    @Test
    void usernameChangeKeepsConnectionAdmittedByEmail() {
        connect();
        assignGitlabUsername("mweber");
        assignGitlabUsername("");
        assertThat(rawColumn("gitlab_connection", "pat_cipher")).isNotNull();
        assertThat(get("/api/gitlab-connection").json("state")).isEqualTo("CONNECTED");
    }

    private void connectViaUsername(String username) {
        assignGitlabUsername(username);
        stubUser("anders@firma.de", username);
        assertThat(put(pat("x")).status()).isEqualTo(200);
    }

    private @Nullable String lastAuditEvent() {
        return jdbc.queryForObject(
                "select kind from auth_event where user_id = ? order by id desc limit 1", String.class, maraId.value());
    }

    @Test
    void invalidGitlabUsernameIsRefused() {
        Res r = admin.patch("/api/admin/users/" + maraId.value(), "{\"gitlabUsername\":\"no spaces\"}");
        assertThat(r.status()).isEqualTo(400);
        assertThat(r.json("code")).isEqualTo("GITLAB_USERNAME_INVALID");
        assertThat(mara.patch("/api/admin/users/" + maraId.value(), "{\"gitlabUsername\":\"mara\"}").status())
                .isEqualTo(403);
    }

    @Test
    void deactivationKeepsOtherPeoplesPats() {
        UserId bea = createUser("bea@firma.de", Role.USER, PW);
        GITLAB.stubFor(WireMock.get("/api/v4/user").willReturn(okJson(
                "{\"id\":43,\"username\":\"bea\",\"name\":\"Bea\",\"email\":\"bea@firma.de\",\"state\":\"active\"}")));
        Browser b = browser();
        b.signIn("bea@firma.de", PW);
        assertThat(b.put("/api/gitlab-connection", pat("glpat-bea")).status()).isEqualTo(200);
        stubValid();
        connect();
        deactivate();
        assertThat(rawColumn("gitlab_connection", "pat_cipher", "user_id = " + maraId.value())).isNull();
        assertThat(rawColumn("gitlab_connection", "pat_cipher", "user_id = " + bea.value())).isNotNull();
    }

    @Test
    void purgeKeepsPeopleWhoSignedInWithin90Days() {
        connect();
        clock.plusDays(89);
        purge();
        assertThat(rawColumn("gitlab_connection", "pat_cipher")).isNotNull();
        signIn();
        clock.plusDays(60);
        purge();
        assertThat(rawColumn("gitlab_connection", "pat_cipher")).isNotNull();
    }

    @Test
    void connectionChangesAreAuditedWithoutSecrets() {
        connect();
        delete("/api/gitlab-connection");
        assertThat(jdbc.queryForList("select kind from auth_event where user_id = ? order by id", String.class,
                        maraId.value()))
                .contains("GITLAB_CONNECTED", "GITLAB_DISCONNECTED");
        assertThat(rows("auth_event").toString()).doesNotContain("glpat-x");
    }

    @Test
    void connectionNeedsSignIn() {
        assertThat(browser().get("/api/gitlab-connection").status()).isEqualTo(401);
    }

    // ---- helpers ----

    @Autowired
    PatVault patVault;

    private static String pat(String value) {
        return "{\"pat\":\"" + value + "\"}";
    }

    private Res put(String body) {
        return mara.put("/api/gitlab-connection", body);
    }

    private Res get(String path) {
        return mara.get(path);
    }

    private Res delete(String path) {
        return mara.delete(path);
    }

    private void connect() {
        assertThat(put(pat("glpat-x")).status()).isEqualTo(200);
    }

    private void signOut() {
        assertThat(mara.delete("/api/session").status()).isEqualTo(204);
    }

    private void signIn() {
        assertThat(mara.signIn(MARA, PW).status()).isEqualTo(200);
    }

    private void deactivate() {
        assertThat(admin.patch("/api/admin/users/" + maraId.value(), "{\"status\":\"DEACTIVATED\"}").status())
                .isEqualTo(200);
    }

    private void purge() {
        purgeInactivePats.purge();
    }

    private void assignGitlabUsername(String username) {
        assertThat(admin.patch("/api/admin/users/" + maraId.value(), "{\"gitlabUsername\":\"" + username + "\"}")
                        .status())
                .isEqualTo(200);
    }

    /** Signs in as the account and connects a PAT of GitLab account 42, which reports that account's address. */
    private Res connectAs(UserId user) {
        String email = java.util.Objects.requireNonNull(
                jdbc.queryForObject("select email from app_user where id = ?", String.class, user.value()));
        stubUser(email);
        Browser b = browser();
        assertThat(b.signIn(email, PW).status()).isEqualTo(200);
        return b.put("/api/gitlab-connection", pat("glpat-x"));
    }

    private int rowCount(String table) {
        Integer n = jdbc.queryForObject("select count(*) from " + table, Integer.class);
        return n == null ? 0 : n;
    }

    private void stubValid() {
        stubUser(MARA);
        stubPatSelf("2027-01-01", "read_api", "write_repository");
    }

    private void stubUser(String email) {
        stubUser(email, "mara");
    }

    private void stubUser(String email, String username) {
        GITLAB.stubFor(WireMock.get("/api/v4/user").willReturn(okJson("{\"id\":" + GITLAB_ID + ",\"username\":\"" + username
                + "\",\"name\":\"Mara Weber\",\"email\":\"" + email + "\",\"state\":\"active\"}")));
    }

    private void stubUser(int status) {
        GITLAB.stubFor(WireMock.get("/api/v4/user").willReturn(aResponse()
                .withStatus(status)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"message\":\"" + status + " Unauthorized\"}")));
    }

    private void stubPatSelf(@Nullable String expiresAt, String... scopes) {
        String scopeList = Arrays.stream(scopes).map(s -> "\"" + s + "\"").collect(Collectors.joining(","));
        String expiry = expiresAt == null ? "null" : "\"" + expiresAt + "\"";
        GITLAB.stubFor(WireMock.get("/api/v4/personal_access_tokens/self").willReturn(okJson(
                "{\"id\":7,\"name\":\"Open Brain\",\"revoked\":false,\"active\":true,\"scopes\":[" + scopeList
                        + "],\"expires_at\":" + expiry + "}")));
    }

    private void stubPatSelf(int status) {
        GITLAB.stubFor(WireMock.get("/api/v4/personal_access_tokens/self").willReturn(aResponse()
                .withStatus(status)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"message\":\"403 Forbidden\"}")));
    }

    private void gitlabDown() {
        GITLAB.stubFor(WireMock.get(anyUrl()).willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));
    }
}
