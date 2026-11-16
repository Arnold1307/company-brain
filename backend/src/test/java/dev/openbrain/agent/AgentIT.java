package dev.openbrain.agent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import dev.openbrain.PostgresTestBase;
import dev.openbrain.agent.application.AgentService;
import dev.openbrain.agent.application.RunAgentExecution;
import dev.openbrain.agent.domain.AgentRules;
import dev.openbrain.agent.domain.AgentStep;
import dev.openbrain.assistant.application.AnswerResult;
import dev.openbrain.assistant.application.AskQuestion;
import dev.openbrain.assistant.application.ChatId;
import dev.openbrain.assistant.application.PageRef;
import dev.openbrain.assistant.domain.Mode;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.identity.AccessScope;
import dev.openbrain.identity.AccessScopeResolver;
import dev.openbrain.identity.CurrentUser;
import dev.openbrain.identity.UserId;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/** An agent answers only from the sources its owner may read; other people see and start nothing of it. */
class AgentIT extends PostgresTestBase {
    @Autowired AgentService agents;
    @Autowired RunAgentExecution runs;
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

    @Test void invalidCronAndWebhookAreRefused() {
        assertThatThrownBy(() -> agents.create(owner, "X", null, "CRON", "kein cron",
                List.of(new AgentStep("ASK", "Frage", "FRAGE", List.of())), null))
                .isInstanceOf(AgentRules.InvalidAgent.class);
        assertThatThrownBy(() -> agents.create(owner, "X", null, "WEBHOOK", null,
                List.of(new AgentStep("ASK", "Frage", "FRAGE", List.of())), null))
                .isInstanceOf(AgentRules.InvalidAgent.class);
        long ok = agents.create(owner, "Werktags", null, "CRON", "0 8 * * 1-5",
                List.of(new AgentStep("ASK", "Frage", "FRAGE", List.of())), null);
        assertThat(ok).isPositive();
    }

    private UserId user(String email) {
        Long id = jdbc.queryForObject("""
                insert into app_user(email, name, role, status, created_at, updated_at)
                values (?, ?, 'USER', 'ACTIVE', now(), now()) returning id
                """, Long.class, email, email.substring(0, email.indexOf('@')));
        return new UserId(java.util.Objects.requireNonNull(id));
    }
}
