package dev.openbrain.agent.adapter.in;

import dev.openbrain.agent.application.AgentService;
import dev.openbrain.platform.web.CorrelationFilter;
import org.jspecify.annotations.Nullable;
import org.slf4j.MDC;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * Signed incoming webhook endpoint for agents configured with {@code trigger = WEBHOOK}. Authenticates solely via
 * constant-time HMAC-SHA256 verification of {@code X-Agent-Signature-256}.
 */
@RestController
class AgentWebhookController {

    private final AgentService agents;

    AgentWebhookController(AgentService agents) {
        this.agents = agents;
    }

    record AcceptedJson(long id) {}

    @PostMapping(value = "/hooks/agents/{token}", consumes = MediaType.ALL_VALUE)
    ResponseEntity<?> trigger(
            @PathVariable String token,
            @RequestHeader(name = "X-Agent-Signature-256", required = false) @Nullable String signature,
            @RequestBody(required = false) @Nullable String body) {
        return switch (agents.triggerWebhook(token, body == null ? "" : body, signature)) {
            case AgentService.WebhookOutcome.Accepted accepted ->
                ResponseEntity.accepted().body(new AcceptedJson(accepted.executionId()));
            case AgentService.WebhookOutcome.Rejected rejected -> {
                ProblemDetail problem = ProblemDetail.forStatus(rejected.status());
                problem.setDetail(rejected.message());
                problem.setProperty("code", rejected.code());
                problem.setProperty(CorrelationFilter.MDC_KEY, MDC.get(CorrelationFilter.MDC_KEY));
                yield ResponseEntity.status(rejected.status())
                        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                        .body(problem);
            }
        };
    }
}
