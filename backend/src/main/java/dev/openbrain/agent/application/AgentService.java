package dev.openbrain.agent.application;

import dev.openbrain.agent.application.port.AgentRepository;
import dev.openbrain.agent.application.port.AgentRepository.AgentView;
import dev.openbrain.agent.application.port.AgentRepository.CreatedAgent;
import dev.openbrain.agent.application.port.AgentRepository.ExecutionView;
import dev.openbrain.agent.application.port.AgentRepository.RotatedWebhook;
import dev.openbrain.agent.domain.AgentRules;
import dev.openbrain.agent.domain.AgentStep;
import dev.openbrain.identity.UserId;
import dev.openbrain.platform.SecretScanner;
import dev.openbrain.platform.jobs.JobQueue;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Service;

/** Agents of one Konto: create, read, delete, rotate webhook secrets, start runs (manual, cron, signed webhook). */
@Service
public class AgentService {
    static final int MAX_INPUT = 4000;
    static final int MAX_WEBHOOK_BODY_BYTES = 65_536;
    static final int WEBHOOK_MAX_PER_MINUTE = 10;

    public sealed interface WebhookOutcome permits WebhookOutcome.Accepted, WebhookOutcome.Rejected {
        record Accepted(long executionId) implements WebhookOutcome {}
        record Rejected(int status, String code, String message) implements WebhookOutcome {}
    }

    private final AgentRepository agents;
    private final JobQueue jobs;
    private final Clock clock;
    private final SecretScanner secrets;

    public AgentService(AgentRepository agents, JobQueue jobs, Clock clock, SecretScanner secrets) {
        this.agents = agents;
        this.jobs = jobs;
        this.clock = clock;
        this.secrets = secrets;
    }

    public long create(UserId owner, String name, @Nullable String description, @Nullable String trigger,
            @Nullable String cron, @Nullable List<AgentStep> steps, @Nullable Integer maxRuntimeMin) {
        return createAgent(owner, name, description, trigger, cron, steps, maxRuntimeMin).id();
    }

    /** Creates an agent definition and returns its id plus one-time webhook credentials when trigger is WEBHOOK. */
    public CreatedAgent createAgent(UserId owner, String name, @Nullable String description, @Nullable String trigger,
            @Nullable String cron, @Nullable List<AgentStep> steps, @Nullable Integer maxRuntimeMin) {
        String checkedTrigger = AgentRules.trigger(trigger);
        String checkedCron = AgentRules.cron(checkedTrigger, cron);
        if (checkedCron != null) checkCron(checkedCron);
        return agents.insertWithWebhook(owner, new AgentRepository.Definition(AgentRules.requireName(name),
                AgentRules.optionalDescription(description), checkedTrigger, checkedCron, AgentRules.steps(steps),
                AgentRules.runtimeMinutes(maxRuntimeMin)));
    }

    public List<AgentView> listOwn(UserId owner) { return agents.listOwn(owner); }

    public Optional<AgentView> get(long id, UserId owner) { return agents.find(id, owner); }

    public boolean delete(long id, UserId owner) { return agents.delete(id, owner); }

    public Optional<RotatedWebhook> rotateWebhookSecret(long id, UserId owner) {
        return agents.rotateWebhookSecret(id, owner);
    }

    public Optional<List<ExecutionView>> executions(long agentId, UserId owner) {
        return agents.executions(agentId, owner);
    }

    /** Starts a run for an agent the caller owns; empty when there is no such agent. */
    public Optional<Long> trigger(long agentId, UserId owner, @Nullable String input, String trigger) {
        if (agents.find(agentId, owner).isEmpty()) return Optional.empty();
        String checkedInput = input == null || input.isBlank() ? null : input.strip();
        if (checkedInput != null && checkedInput.length() > MAX_INPUT) throw new AgentRules.InvalidAgent("Eingabe ist zu lang.");
        return Optional.of(enqueueRun(agentId, trigger, checkedInput));
    }

    /** Verifies HMAC signature and rate limit for a webhook trigger and enqueues an agent execution. */
    public WebhookOutcome triggerWebhook(String webhookToken, @Nullable String rawBody, @Nullable String signatureHeader) {
        String body = rawBody == null ? "" : rawBody;
        if (body.length() > MAX_WEBHOOK_BODY_BYTES) {
            return new WebhookOutcome.Rejected(400, "AGENT_WEBHOOK_PAYLOAD_TOO_LARGE",
                    "Webhook-Payload ist zu groß.");
        }
        var target = agents.findEnabledWebhookTarget(webhookToken);
        if (target.isEmpty() || !AgentRules.verifyWebhookSignature(target.get().plainSecret(), body, signatureHeader)) {
            return new WebhookOutcome.Rejected(401, "AGENT_WEBHOOK_UNAUTHORIZED",
                    "Webhook-Signatur oder Token ist ungültig.");
        }
        Instant windowStart = clock.instant().minus(60, ChronoUnit.SECONDS);
        if (agents.countRecentExecutions(target.get().agentId(), "WEBHOOK", windowStart) >= WEBHOOK_MAX_PER_MINUTE) {
            return new WebhookOutcome.Rejected(429, "AGENT_WEBHOOK_RATE_LIMITED",
                    "Zu viele Webhook-Aufrufe in kurzer Zeit.");
        }
        String sanitized = AgentRules.sanitizeWebhookInput(secrets.mask(body));
        long executionId = enqueueRun(target.get().agentId(), "WEBHOOK", sanitized);
        return new WebhookOutcome.Accepted(executionId);
    }

    /**
     * Starts every enabled cron agent whose expression matches the current minute, once per minute. Returns how many
     * runs were started.
     */
    public int startDueCronAgents(Instant now) {
        ZonedDateTime minute = now.atZone(ZoneId.systemDefault()).truncatedTo(ChronoUnit.MINUTES);
        int started = 0;
        for (AgentView agent : agents.enabledCronAgents()) {
            if (agent.cron() == null || !dueAt(agent.cron(), minute)) continue;
            Optional<Instant> last = agents.lastStarted(agent.id());
            if (last.isPresent() && !last.get().isBefore(minute.toInstant())) continue;
            enqueueRun(agent.id(), "CRON", null);
            started++;
        }
        return started;
    }

    private long enqueueRun(long agentId, String trigger, @Nullable String input) {
        long executionId = agents.insertExecution(agentId, trigger, input);
        jobs.enqueue(RunAgentExecution.JOB_TYPE, "exec-" + executionId, new RunAgentExecution.Job(executionId),
                clock.instant(), 0);
        return executionId;
    }

    private static void checkCron(String expression) {
        try {
            parseCron(expression);
        } catch (IllegalArgumentException invalid) {
            throw new AgentRules.InvalidAgent("Cron-Ausdruck ist ungültig.");
        }
    }

    private static boolean dueAt(String expression, ZonedDateTime minute) {
        ZonedDateTime previous = parseCron(expression).next(minute.minusMinutes(1));
        return previous != null && previous.toInstant().equals(minute.toInstant());
    }

    private static CronExpression parseCron(String expression) {
        String stripped = expression.strip();
        String[] parts = stripped.split("\\s+", -1);
        return CronExpression.parse(parts.length == 5 ? "0 " + stripped : stripped);
    }
}
