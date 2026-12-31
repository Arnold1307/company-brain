package dev.openbrain.agent.adapter.in;

import dev.openbrain.agent.application.AgentService;
import java.time.Clock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Once a minute: starts the cron agents whose expression matches this minute. Runs go through the job queue. */
@Component
class AgentCronScheduler {
    private final AgentService agents;
    private final Clock clock;

    AgentCronScheduler(AgentService agents, Clock clock) {
        this.agents = agents;
        this.clock = clock;
    }

    @Scheduled(cron = "0 * * * * *")
    void tick() {
        agents.startDueCronAgents(clock.instant());
    }
}
