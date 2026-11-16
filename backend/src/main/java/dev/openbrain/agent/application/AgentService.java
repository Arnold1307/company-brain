package dev.openbrain.agent.application;

import dev.openbrain.agent.application.port.AgentRepository;
import dev.openbrain.agent.application.port.AgentRepository.AgentView;
import dev.openbrain.agent.application.port.AgentRepository.ExecutionView;
import dev.openbrain.agent.domain.AgentRules;
import dev.openbrain.agent.domain.AgentStep;
import dev.openbrain.identity.UserId;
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

/** Agents of one Konto: create, read, delete, start a run, and start the cron ones that are due. Owner-only. */
@Service
public class AgentService {
    static final int MAX_INPUT = 4000;

    private final AgentRepository agents;
    private final JobQueue jobs;
    private final Clock clock;

    public AgentService(AgentRepository agents, JobQueue jobs, Clock clock) {
        this.agents = agents;
        this.jobs = jobs;
        this.clock = clock;
    }

    public long create(UserId owner, String name, @Nullable String description, @Nullable String trigger,
            @Nullable String cron, @Nullable List<AgentStep> steps, @Nullable Integer maxRuntimeMin) {
        String checkedTrigger = AgentRules.trigger(trigger);
        String checkedCron = AgentRules.cron(checkedTrigger, cron);
        if (checkedCron != null) checkCron(checkedCron);
        return agents.insert(owner, new AgentRepository.Definition(AgentRules.requireName(name),
                AgentRules.optionalDescription(description), checkedTrigger, checkedCron, AgentRules.steps(steps),
                AgentRules.runtimeMinutes(maxRuntimeMin)));
    }

    public List<AgentView> listOwn(UserId owner) { return agents.listOwn(owner); }

    public Optional<AgentView> get(long id, UserId owner) { return agents.find(id, owner); }

    public boolean delete(long id, UserId owner) { return agents.delete(id, owner); }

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
