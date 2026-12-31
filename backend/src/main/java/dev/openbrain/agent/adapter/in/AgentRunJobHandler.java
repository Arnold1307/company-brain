package dev.openbrain.agent.adapter.in;

import dev.openbrain.agent.application.RunAgentExecution;
import dev.openbrain.platform.jobs.JobHandler;
import org.springframework.stereotype.Component;

@Component
public class AgentRunJobHandler implements JobHandler<RunAgentExecution.Job> {
    private final RunAgentExecution runs;

    public AgentRunJobHandler(RunAgentExecution runs) { this.runs = runs; }

    @Override public String type() { return RunAgentExecution.JOB_TYPE; }

    @Override public Class<RunAgentExecution.Job> payloadType() { return RunAgentExecution.Job.class; }

    @Override public void handle(RunAgentExecution.Job payload) { runs.run(payload.executionId()); }
}
