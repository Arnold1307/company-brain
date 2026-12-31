package dev.openbrain.drift.adapter.in;

import dev.openbrain.drift.application.CheckDrift;
import dev.openbrain.drift.application.DriftCheckJob;
import dev.openbrain.platform.jobs.JobHandler;
import org.springframework.stereotype.Component;

@Component
public class DriftCheckJobHandler implements JobHandler<DriftCheckJob> {
    private final CheckDrift check;
    public DriftCheckJobHandler(CheckDrift check) { this.check = check; }
    @Override public String type() { return CheckDrift.JOB_TYPE; }
    @Override public Class<DriftCheckJob> payloadType() { return DriftCheckJob.class; }
    @Override public void handle(DriftCheckJob payload) { check.process(payload); }
}
