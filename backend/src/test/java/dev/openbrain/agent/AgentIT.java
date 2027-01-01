package dev.openbrain.agent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import dev.openbrain.PostgresTestBase;
import dev.openbrain.agent.application.AgentService;
import dev.openbrain.agent.application.RunAgentExecution;
import dev.openbrain.agent.application.port.AgentRepository;
import dev.openbrain.agent.domain.AgentRules;
import dev.openbrain.agent.domain.AgentStep;
import dev.openbrain.assistant.application.AnswerResult;
import dev.openbrain.assistant.application.AskQuestion;
import dev.openbrain.assistant.application.ChatId;
import dev.openbrain.assistant.application.PageRef;
import dev.openbrain.assistant.application.port.ChatRepository;
import dev.openbrain.assistant.domain.Mode;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.identity.AccessScope;
import dev.openbrain.identity.AccessScopeResolver;
import dev.openbrain.identity.CurrentUser;
import dev.openbrain.identity.GitLabConnectionRequired;
import dev.openbrain.identity.UserId;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.json.JsonMapper;

/** An agent answers only from the sources its owner may read; other people see and start nothing of it. */
class AgentIT extends PostgresTestBase {
    @Autowired AgentService agents;
    @Autowired RunAgentExecution runs;
    @Autowired AgentRepository repository;
    @Autowired ChatRepository chats;
    @Autowired JsonMapper json;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean AskQuestion ask;
    @MockitoBean AccessScopeResolver scopes;
    private UserId owner;
    private UserId other;
    private AccessScope scope;

    @BeforeEach void setUp() {
        jdbc.update("delete from agent_execution");
        jdbc.update("delete from agent_definition");
        jdbc.update("delete from job");
        jdbc.update("delete from app_user");
        owner = user("owner@example.test");
        other = user("other@example.test");
        scope = mock(AccessScope.class);
        when(scope.canRead(any())).thenReturn(false);
        when(scopes.resolve(owner)).thenReturn(scope);
    }

    @Test void unreadableSourcesAreNotAskedAndReadableOnesAre() {
        when(scope.canRead(new SourceId(5L))).thenReturn(true);
        when(ask.answer(any(CurrentUser.class), eq(scope), any(ChatId.class), eq("Frage"), eq("FRAGE"),
                eq(Set.of(new SourceId(5L))), any(PageRef.class), eq(List.of())))
                .thenReturn(new AnswerResult("Antwort", List.of()));
        long id = agents.create(owner, "Test", null, "MANUAL", null,
                List.of(new AgentStep("ASK", "Frage", "FRAGE", List.of(5L, 77L))), null);
        long execution = agents.trigger(id, owner, null, "MANUAL").orElseThrow();

        runs.run(execution);

        verify(ask).answer(any(CurrentUser.class), eq(scope), any(ChatId.class), eq("Frage"), eq("FRAGE"),
                eq(Set.of(new SourceId(5L))), any(PageRef.class), eq(List.of()));
        var run = agents.executions(id, owner).orElseThrow().get(0);
        assertThat(run.status()).isEqualTo("SUCCEEDED");
        assertThat(run.output()).isEqualTo("Antwort");
    }

    @Test void failingStepEndsRunAsFailedWithoutDetails() {
        when(ask.answer(any(CurrentUser.class), any(AccessScope.class), any(ChatId.class), any(String.class),
                any(String.class), any(), any(PageRef.class), any())).thenThrow(new IllegalStateException("geheimer Prompt"));
        long id = agents.create(owner, "Test", null, "MANUAL", null,
                List.of(new AgentStep("ASK", "Frage", "FRAGE", List.of())), null);
        long execution = agents.trigger(id, owner, "Eingabe", "MANUAL").orElseThrow();

        runs.run(execution);

        var run = agents.executions(id, owner).orElseThrow().get(0);
        assertThat(run.status()).isEqualTo("FAILED");
        assertThat(run.error()).isEqualTo("Lauf fehlgeschlagen (IllegalStateException)");
    }

    @Test void missingGitLabConnectionEndsRunAsFailedInsteadOfRunningForever() {
        when(scopes.resolve(owner)).thenThrow(new GitLabConnectionRequired());
        long id = simpleAgent();
        long execution = agents.trigger(id, owner, null, "MANUAL").orElseThrow();

        runs.run(execution);

        var run = agents.executions(id, owner).orElseThrow().get(0);
        assertThat(run.status()).isEqualTo("FAILED");
        assertThat(run.error()).isEqualTo("Lauf fehlgeschlagen (GitLabConnectionRequired)");
    }

    @Test void runCutOffByARestartEndsAsFailedAndAsksNothingAgain() {
        long id = simpleAgent();
        long execution = agents.trigger(id, owner, null, "MANUAL").orElseThrow();
        jdbc.update("update agent_execution set status = 'RUNNING' where id = ?", execution);

        runs.run(execution);

        var run = agents.executions(id, owner).orElseThrow().get(0);
        assertThat(run.status()).isEqualTo("FAILED");
        assertThat(run.error()).contains("Neustart");
        assertThat(run.completedAt()).isNotNull();
        verifyNoInteractions(ask);
    }

    @Test void runtimeLimitStopsBeforeTheNextStep() {
        Instant start = Instant.parse("2026-12-01T10:00:00Z");
        Clock clock = mock(Clock.class);
        when(clock.instant()).thenReturn(start, start, start.plusSeconds(61));
        when(ask.answer(any(CurrentUser.class), any(AccessScope.class), any(ChatId.class), any(String.class),
                any(String.class), any(), any(PageRef.class), any())).thenReturn(new AnswerResult("Erste", List.of()));
        long id = agents.create(owner, "Lang", null, "MANUAL", null,
                List.of(new AgentStep("ASK", "Eins", "FRAGE", List.of()), new AgentStep("ASK", "Zwei", "FRAGE", List.of())), 1);
        long execution = agents.trigger(id, owner, null, "MANUAL").orElseThrow();

        new RunAgentExecution(repository, scopes, chats, ask, json, clock).run(execution);

        var run = agents.executions(id, owner).orElseThrow().get(0);
        assertThat(run.status()).isEqualTo("FAILED");
        assertThat(run.output()).isEqualTo("Erste");
        assertThat(run.error()).isEqualTo("Laufzeitgrenze von 1 Minuten erreicht");
    }

    private long simpleAgent() {
        return agents.create(owner, "Test", null, "MANUAL", null,
                List.of(new AgentStep("ASK", "Frage", "FRAGE", List.of())), null);
    }

    @Test void otherPeopleSeeAndStartNothing() {
        long id = agents.create(owner, "Privat", null, "MANUAL", null,
                List.of(new AgentStep("ASK", "Frage", "FRAGE", List.of())), null);

        assertThat(agents.get(id, other)).isEmpty();
        assertThat(agents.trigger(id, other, null, "MANUAL")).isEmpty();
        assertThat(agents.executions(id, other)).isEmpty();
        assertThat(agents.listOwn(other)).isEmpty();
    }

    @Test void cronAgentStartsOncePerMatchingMinute() {
        agents.create(owner, "Morgens", null, "CRON", "0 8 * * *",
                List.of(new AgentStep("ASK", "Frage", "FRAGE", List.of())), null);
        var eight = ZonedDateTime.of(2026, 11, 16, 8, 0, 0, 0, ZoneId.systemDefault()).toInstant();
        var nine = ZonedDateTime.of(2026, 11, 16, 9, 0, 0, 0, ZoneId.systemDefault()).toInstant();

        assertThat(agents.startDueCronAgents(eight)).isEqualTo(1);
        assertThat(agents.startDueCronAgents(eight.plusSeconds(20))).isZero();
        assertThat(agents.startDueCronAgents(nine)).isZero();
    }

    @Test void invalidCronAndTriggerAreRefused() {
        assertThatThrownBy(() -> agents.create(owner, "X", null, "CRON", "kein cron",
                List.of(new AgentStep("ASK", "Frage", "FRAGE", List.of())), null))
                .isInstanceOf(AgentRules.InvalidAgent.class);
        assertThatThrownBy(() -> agents.create(owner, "X", null, "UNKNOWN", null,
                List.of(new AgentStep("ASK", "Frage", "FRAGE", List.of())), null))
                .isInstanceOf(AgentRules.InvalidAgent.class);
        long ok = agents.create(owner, "Werktags", null, "CRON", "0 8 * * 1-5",
                List.of(new AgentStep("ASK", "Frage", "FRAGE", List.of())), null);
        assertThat(ok).isPositive();
    }

    @Test void webhookAgentVerifiesSignatureMasksSecretsRotatesAndRateLimits() {
        var created = agents.createAgent(owner, "Webhook-Test", "Auslöser", "WEBHOOK", null,
                List.of(new AgentStep("ASK", "Prüfe Event", "FRAGE", List.of())), 10);
        String token = java.util.Objects.requireNonNull(created.webhookToken());
        String secret = java.util.Objects.requireNonNull(created.webhookSecret());

        var view = agents.get(created.id(), owner).orElseThrow();
        assertThat(view.trigger()).isEqualTo("WEBHOOK");
        assertThat(view.webhookToken()).isEqualTo(token);
        assertThat(view.hasWebhookSecret()).isTrue();

        assertThat(agents.triggerWebhook(token, "{\"event\":\"push\"}", "sha256=deadbeef"))
                .isEqualTo(new dev.openbrain.agent.application.AgentService.WebhookOutcome.Rejected(
                        401, "AGENT_WEBHOOK_UNAUTHORIZED", "Webhook-Signatur oder Token ist ungültig."));

        String body = "{\"token\":\"glpat-abcdefghijklmnopqrstuvwx\"}";
        String sig = AgentRules.signWebhookPayload(secret, body);
        var accepted = agents.triggerWebhook(token, body, sig);
        assertThat(accepted).isInstanceOf(dev.openbrain.agent.application.AgentService.WebhookOutcome.Accepted.class);

        var runs = agents.executions(created.id(), owner).orElseThrow();
        assertThat(runs).hasSize(1);
        assertThat(runs.getFirst().trigger()).isEqualTo("WEBHOOK");
        assertThat(runs.getFirst().input()).contains("[REDACTED]").doesNotContain("glpat-");

        var rotated = agents.rotateWebhookSecret(created.id(), owner).orElseThrow();
        assertThat(rotated.webhookToken()).isEqualTo(token);
        assertThat(rotated.webhookSecret()).isNotEqualTo(secret);
        assertThat(agents.triggerWebhook(token, body, sig))
                .isInstanceOf(dev.openbrain.agent.application.AgentService.WebhookOutcome.Rejected.class);

        for (int i = 0; i < 9; i++) {
            String newSig = AgentRules.signWebhookPayload(rotated.webhookSecret(), "{\"n\":" + i + "}");
            assertThat(agents.triggerWebhook(token, "{\"n\":" + i + "}", newSig))
                    .isInstanceOf(dev.openbrain.agent.application.AgentService.WebhookOutcome.Accepted.class);
        }
        String limitSig = AgentRules.signWebhookPayload(rotated.webhookSecret(), "{\"n\":11}");
        assertThat(agents.triggerWebhook(token, "{\"n\":11}", limitSig))
                .isEqualTo(new dev.openbrain.agent.application.AgentService.WebhookOutcome.Rejected(
                        429, "AGENT_WEBHOOK_RATE_LIMITED", "Zu viele Webhook-Aufrufe in kurzer Zeit."));
    }

    private UserId user(String email) {
        Long id = jdbc.queryForObject("""
                insert into app_user(email, name, role, status, created_at, updated_at)
                values (?, ?, 'USER', 'ACTIVE', now(), now()) returning id
                """, Long.class, email, email.substring(0, email.indexOf('@')));
        return new UserId(java.util.Objects.requireNonNull(id));
    }
}
