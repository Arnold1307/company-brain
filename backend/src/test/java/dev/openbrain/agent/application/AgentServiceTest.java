package dev.openbrain.agent.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import dev.openbrain.agent.application.AgentService.WebhookOutcome;
import dev.openbrain.agent.application.port.AgentRepository;
import dev.openbrain.agent.application.port.AgentRepository.CreatedAgent;
import dev.openbrain.agent.application.port.AgentRepository.WebhookTarget;
import dev.openbrain.agent.domain.AgentRules;
import dev.openbrain.agent.domain.AgentStep;
import dev.openbrain.identity.UserId;
import dev.openbrain.platform.SecretScanner;
import dev.openbrain.platform.jobs.JobQueue;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class AgentServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-01T10:00:00Z");

    @Test
    void createAgentAndRotateDelegateToRepository() {
        AgentRepository repo = mock(AgentRepository.class);
        JobQueue jobs = mock(JobQueue.class);
        AgentService service = new AgentService(repo, jobs, Clock.fixed(NOW, ZoneOffset.UTC), new SecretScanner());
        UserId owner = new UserId(7L);

        when(repo.insertWithWebhook(eq(owner), any())).thenReturn(new CreatedAgent(42L, "tok-1", "sec-1"));
        var created = service.createAgent(owner, "Webhook", null, "WEBHOOK", null,
                List.of(new AgentStep("ASK", "Status?", "FRAGE", List.of())), 15);
        assertThat(created.id()).isEqualTo(42L);
        assertThat(created.webhookToken()).isEqualTo("tok-1");
        assertThat(created.webhookSecret()).isEqualTo("sec-1");
    }

    @Test
    void triggerWebhookRejectsLargePayloadsBadSignaturesAndRateLimits() {
        AgentRepository repo = mock(AgentRepository.class);
        JobQueue jobs = mock(JobQueue.class);
        AgentService service = new AgentService(repo, jobs, Clock.fixed(NOW, ZoneOffset.UTC), new SecretScanner());

        String tooBig = "x".repeat(AgentService.MAX_WEBHOOK_BODY_BYTES + 1);
        assertThat(service.triggerWebhook("tok", tooBig, "sha256=abc"))
                .isEqualTo(new WebhookOutcome.Rejected(400, "AGENT_WEBHOOK_PAYLOAD_TOO_LARGE",
                        "Webhook-Payload ist zu groß."));

        when(repo.findEnabledWebhookTarget("tok"))
                .thenReturn(Optional.of(new WebhookTarget(9L, new UserId(1L), "secret-123")));
        assertThat(service.triggerWebhook("tok", "{}", "sha256=wrong"))
                .isEqualTo(new WebhookOutcome.Rejected(401, "AGENT_WEBHOOK_UNAUTHORIZED",
                        "Webhook-Signatur oder Token ist ungültig."));

        String sig = AgentRules.signWebhookPayload("secret-123", "Bearer abcdefghijklmnop123456");
        when(repo.countRecentExecutions(9L, "WEBHOOK", NOW.minusSeconds(60))).thenReturn(10);
        assertThat(service.triggerWebhook("tok", "Bearer abcdefghijklmnop123456", sig))
                .isEqualTo(new WebhookOutcome.Rejected(429, "AGENT_WEBHOOK_RATE_LIMITED",
                        "Zu viele Webhook-Aufrufe in kurzer Zeit."));
        verify(jobs, never()).enqueue(any(), any(), any(), any(), anyInt());

        when(repo.countRecentExecutions(9L, "WEBHOOK", NOW.minusSeconds(60))).thenReturn(0);
        when(repo.insertExecution(9L, "WEBHOOK", "[REDACTED]")).thenReturn(55L);
        assertThat(service.triggerWebhook("tok", "Bearer abcdefghijklmnop123456", sig))
                .isEqualTo(new WebhookOutcome.Accepted(55L));
        verify(jobs).enqueue(eq(RunAgentExecution.JOB_TYPE), eq("exec-55"), any(), eq(NOW), eq(0));
    }
}
