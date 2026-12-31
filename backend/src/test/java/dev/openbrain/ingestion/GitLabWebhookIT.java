package dev.openbrain.ingestion;

import static org.assertj.core.api.Assertions.assertThat;

import dev.openbrain.catalog.RefKind;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

@AutoConfigureMockMvc
class GitLabWebhookIT extends SyncTestBase {

    static final String SECRET = "test-hook";

    @Autowired MockMvc mvc;

    SyncTestRemote repo;

    @BeforeEach
    void repositories() throws Exception {
        repo = new SyncTestRemote(tmp, "shop")
                .commit("README.md", "# Shop")
                .commit("CHANGELOG.md", "# Changelog")
                .publish("prod");
        REMOTES.put(SHOP_PATH, repo.bare);
    }

    private static String pushEvent(String project) {
        return pushEvent(project, "refs/heads/main", "1111111111111111111111111111111111111111");
    }

    private static String pushEvent(String project, String after) {
        return pushEvent(project, "refs/heads/main", after);
    }

    private static String pushEvent(String project, String ref, String after) {
        return """
                {"object_kind":"push","ref":"%s","checkout_sha":"%s","after":"%s",
                 "project":{"path_with_namespace":"%s"}}"""
                .formatted(ref, after, after, project);
    }

    private MockHttpServletResponse post(@Nullable String secret, String body) throws Exception {
        var request = MockMvcRequestBuilders.post("/hooks/gitlab")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
        if (secret != null) {
            request.header("X-Gitlab-Token", secret);
        }
        return mvc.perform(request).andReturn().getResponse();
    }

    private int postHook(@Nullable String secret, String body) throws Exception {
        return post(secret, body).getStatus();
    }

    // --- from the brief ---

    @Test
    void webhookWithWrongSecretIs401() throws Exception {
        assertThat(postHook("wrong", pushEvent("shop/backend"))).isEqualTo(401);
        assertThat(queued("sync")).isEmpty();
    }

    @Test
    void webhookEnqueuesAndAnswersImmediately() throws Exception {
        assertThat(postHook(SECRET, pushEvent("shop/backend"))).isEqualTo(202);
        assertThat(queued("sync")).hasSize(1);
        assertThat(activeRefs(shop)).as("the answer does not wait for the sync").isEmpty();
    }

    @Test
    void webhookPayloadIsNotTrusted() throws Exception {
        postHook(SECRET, pushEvent("shop/backend", "fakeSha"));
        drain();
        assertThat(activeCommit(shop, RefKind.DEVELOP)).contains(repo.head());
    }

    @Test
    void webhookForUnknownProjectIsIgnored() throws Exception {
        assertThat(postHook(SECRET, pushEvent("other/x"))).isEqualTo(202);
        assertThat(queued("sync")).isEmpty();
    }

    // --- authentication ---

    @Test
    void missingTokenIs401() throws Exception {
        assertThat(postHook(null, pushEvent("shop/backend"))).isEqualTo(401);
        assertThat(queued("sync")).isEmpty();
    }

    @Test
    void refusalIsAProblemDetailWithoutTheSecret() throws Exception {
        MockHttpServletResponse response = post("wrong", pushEvent("shop/backend"));
        assertThat(response.getContentType()).startsWith("application/problem+json");
        assertThat(response.getContentAsString()).doesNotContain(SECRET).doesNotContain("wrong");
    }

    @Test
    void secretWithTheRightPrefixIsRefused() throws Exception {
        assertThat(postHook(SECRET + "x", pushEvent("shop/backend"))).isEqualTo(401);
        assertThat(postHook(SECRET.substring(0, SECRET.length() - 1), pushEvent("shop/backend"))).isEqualTo(401);
    }

    @Test
    void brokenBodyWithRightSecretIs400AndWithWrongSecretStill401() throws Exception {
        assertThat(postHook(SECRET, "{not json")).isEqualTo(400);
        assertThat(postHook("wrong", "{not json")).isEqualTo(401);
    }

    // --- which pushes start a sync ---

    @Test
    void pushToLiveBranchQueuesTheLiveRef() throws Exception {
        postHook(SECRET, pushEvent("shop/backend", "refs/heads/prod", "2222222222222222222222222222222222222222"));
        assertThat(queued("sync")).singleElement().asString().endsWith(":LIVE:" + "2".repeat(40));
    }

    @Test
    void pushToVaultMainQueuesTheMainRef() throws Exception {
        postHook(SECRET, pushEvent("wissen/company-vault"));
        assertThat(queued("sync")).singleElement().asString().contains(":MAIN:");
    }

    @Test
    void pushToOtherBranchOrOtherEventIsIgnored() throws Exception {
        assertThat(postHook(SECRET, pushEvent("shop/backend", "refs/heads/feature/x", "1".repeat(40))))
                .isEqualTo(202);
        assertThat(postHook(SECRET, """
                        {"object_kind":"merge_request","project":{"path_with_namespace":"shop/backend"}}"""))
                .isEqualTo(202);
        assertThat(queued("sync")).isEmpty();
    }

    @Test
    void sameCommitTwiceIsOneJobButUnknownCommitsAlwaysQueue() throws Exception {
        postHook(SECRET, pushEvent("shop/backend"));
        postHook(SECRET, pushEvent("shop/backend"));
        assertThat(queued("sync")).hasSize(1);
        postHook(SECRET, pushEvent("shop/backend", "fakeSha"));
        postHook(SECRET, pushEvent("shop/backend", "fakeSha"));
        assertThat(queued("sync")).hasSize(3);
    }

    @Test
    void webhookNeedsNoSessionOrCsrfToken() throws Exception {
        // 202 without cookies and without X-XSRF-TOKEN
        assertThat(postHook(SECRET, pushEvent("shop/backend"))).isEqualTo(202);
    }

    @Test
    void statusNeedsASession() throws Exception {
        assertThat(mvc.perform(MockMvcRequestBuilders.get("/api/status")).andReturn().getResponse().getStatus())
                .isEqualTo(401);
    }
}
