package dev.openbrain.ingestion.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import dev.openbrain.catalog.AiSettings;
import dev.openbrain.catalog.AuthSettings;
import dev.openbrain.catalog.Catalog;
import dev.openbrain.catalog.GitLabSettings;
import dev.openbrain.catalog.ProjectSource;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.catalog.SourceKind;
import dev.openbrain.catalog.SourceRef;
import dev.openbrain.catalog.VaultSettings;
import dev.openbrain.platform.jobs.JobQueue;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class HandleWebhookTest {

    private static final String PUSH = """
            {"object_kind":"push","ref":"refs/heads/main","checkout_sha":"%s",
             "project":{"path_with_namespace":"shop/backend"}}""".formatted("a".repeat(40));

    private final JobQueue queue = mock(JobQueue.class);

    private HandleWebhook webhook(@Nullable String configuredSecret) {
        SourceRef vault = new SourceRef(new SourceId(1), SourceKind.VAULT, "wissen/vault");
        ProjectSource shop = new ProjectSource(
                new SourceRef(new SourceId(2), SourceKind.PROJECT, "shop/backend"),
                "Shop", "main", "prod", "CHANGELOG.md", "README.md", List.of(), List.of(), List.of());
        Catalog catalog = new Catalog(
                vault,
                new VaultSettings("main", List.of("**/*.md"), List.of(), "inbox/"),
                List.of(shop),
                mock(AiSettings.class),
                new GitLabSettings("https://gitlab.example.com", "token", configuredSecret == null ? "" : configuredSecret),
                mock(AuthSettings.class));
        return new HandleWebhook(dev.openbrain.testsupport.CatalogHolders.fixed(catalog), queue,
                JsonMapper.builder().build(), Clock.fixed(Instant.parse("2026-11-05T08:00:00Z"), ZoneOffset.UTC));
    }

    @Test
    void blankConfiguredSecretFailsClosedEvenForABlankToken() {
        for (String configured : new String[] {"", "   ", null}) {
            for (String sent : new String[] {"", "   ", null}) {
                assertThat(webhook(configured).handle(sent, PUSH)).isEqualTo(HandleWebhook.Result.UNAUTHORIZED);
            }
        }
        verifyNoInteractions(queue);
    }

    @Test
    void wrongOrMissingTokenIsRefusedBeforeTheBodyIsRead() {
        assertThat(webhook("s3cret").handle("other", "{broken")).isEqualTo(HandleWebhook.Result.UNAUTHORIZED);
        assertThat(webhook("s3cret").handle(null, "{broken")).isEqualTo(HandleWebhook.Result.UNAUTHORIZED);
        verifyNoInteractions(queue);
    }

    @Test
    void validPushQueuesOneJobKeyedBySourceRefAndCommit() {
        assertThat(webhook("s3cret").handle("s3cret", PUSH)).isEqualTo(HandleWebhook.Result.ACCEPTED);
        verify(queue).enqueue(eq("sync"), eq("2:DEVELOP:" + "a".repeat(40)), any(), any(), anyInt());
    }

    @Test
    void allZeroCommitIsNotUsedAsKey() {
        String deleted = PUSH.replace("a".repeat(40), "0".repeat(40));
        webhook("s3cret").handle("s3cret", deleted);
        verify(queue, never()).enqueue(eq("sync"), eq("2:DEVELOP:" + "0".repeat(40)), any(), any(), anyInt());
        verify(queue).enqueue(eq("sync"), anyString(), any(), any(), anyInt());
    }

    @Test
    void brokenOrMalformedBodyWithRightTokenIsBadPayload() {
        assertThat(webhook("s3cret").handle("s3cret", "{broken")).isEqualTo(HandleWebhook.Result.BAD_PAYLOAD);
        assertThat(webhook("s3cret").handle("s3cret", "[1,2]")).isEqualTo(HandleWebhook.Result.BAD_PAYLOAD);
        verifyNoInteractions(queue);
    }
}
