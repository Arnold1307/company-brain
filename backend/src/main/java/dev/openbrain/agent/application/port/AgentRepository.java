package dev.openbrain.agent.application.port;

import dev.openbrain.agent.domain.AgentStep;
import dev.openbrain.identity.UserId;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

public interface AgentRepository {

    record Definition(String name, @Nullable String description, String trigger, @Nullable String cron,
            List<AgentStep> steps, int maxRuntimeMin) {}

    record AgentView(long id, UserId owner, String name, @Nullable String description, boolean enabled, String trigger,
            @Nullable String cron, List<AgentStep> steps, int maxRuntimeMin, Instant updatedAt,
            @Nullable String webhookToken, boolean hasWebhookSecret) {}

    record ExecutionView(long id, String status, String trigger, @Nullable String input, @Nullable String output,
            @Nullable String error, Instant startedAt, @Nullable Instant completedAt) {}

    /** A run as the worker needs it: the agent's owner and steps, and the execution's current status. */
    record PendingRun(long executionId, long agentId, UserId owner, String status, @Nullable String input,
            List<AgentStep> steps, int maxRuntimeMin) {}

    record CreatedAgent(long id, @Nullable String webhookToken, @Nullable String webhookSecret) {}

    record RotatedWebhook(String webhookToken, String webhookSecret) {}

    record WebhookTarget(long agentId, UserId owner, String plainSecret) {}

    default long insert(UserId owner, Definition definition) {
        return insertWithWebhook(owner, definition).id();
    }

    CreatedAgent insertWithWebhook(UserId owner, Definition definition);

    Optional<RotatedWebhook> rotateWebhookSecret(long id, UserId owner);

    Optional<WebhookTarget> findEnabledWebhookTarget(String webhookToken);

    int countRecentExecutions(long agentId, String trigger, Instant since);

    Optional<AgentView> find(long id, UserId owner);

    List<AgentView> listOwn(UserId owner);

    boolean delete(long id, UserId owner);

    long insertExecution(long agentId, String trigger, @Nullable String input);

    /** Empty when the agent is not the caller's. */
    Optional<List<ExecutionView>> executions(long agentId, UserId owner);

    Optional<PendingRun> findRun(long executionId);

    void markRunning(long executionId);

    void finish(long executionId, String status, @Nullable String output, String stepResultsJson, @Nullable String error);

    List<AgentView> enabledCronAgents();

    Optional<Instant> lastStarted(long agentId);
}
