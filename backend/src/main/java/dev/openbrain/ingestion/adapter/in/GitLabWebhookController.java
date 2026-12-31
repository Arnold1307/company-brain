package dev.openbrain.ingestion.adapter.in;

import dev.openbrain.ingestion.application.HandleWebhook;
import dev.openbrain.platform.web.CorrelationFilter;
import org.jspecify.annotations.Nullable;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * The GitLab webhook. It has no session; the secret in {@code X-Gitlab-Token} is the only credential and is checked
 * before the body is looked at. It answers at once: 202 when the event was accepted (also when it asks for nothing),
 * 401 for a wrong or missing secret, 400 for a body that is no JSON object. Refusals carry no detail.
 */
@RestController
class GitLabWebhookController {

    private final HandleWebhook webhook;

    GitLabWebhookController(HandleWebhook webhook) {
        this.webhook = webhook;
    }

    @PostMapping(value = "/hooks/gitlab", consumes = MediaType.ALL_VALUE)
    ResponseEntity<ProblemDetail> receive(
            @RequestHeader(name = "X-Gitlab-Token", required = false) @Nullable String token,
            @RequestBody(required = false) @Nullable String body) {
        return switch (webhook.handle(token, body == null ? "" : body)) {
            case ACCEPTED -> ResponseEntity.accepted().build();
            case UNAUTHORIZED -> refusal(HttpStatus.UNAUTHORIZED, "WEBHOOK_UNAUTHORIZED");
            case BAD_PAYLOAD -> refusal(HttpStatus.BAD_REQUEST, "WEBHOOK_PAYLOAD_INVALID");
        };
    }

    private static ResponseEntity<ProblemDetail> refusal(HttpStatus status, String code) {
        ProblemDetail problem = ProblemDetail.forStatus(status);
        problem.setProperty("code", code);
        problem.setProperty(CorrelationFilter.MDC_KEY, MDC.get(CorrelationFilter.MDC_KEY));
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problem);
    }
}
