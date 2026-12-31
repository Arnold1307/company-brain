package dev.openbrain.setup.adapter.in;

import dev.openbrain.platform.web.CorrelationFilter;
import dev.openbrain.setup.application.SetupException;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Maps {@link SetupException} to RFC 9457 problem details with machine-readable {@code code}. */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
class SetupProblemAdvice {

    private static final int RETRY_AFTER_SECONDS = 900;

    @ExceptionHandler(SetupException.class)
    ResponseEntity<ProblemDetail> setup(SetupException e) {
        HttpStatus status = switch (e.code()) {
            case SETUP_CODE_INVALID -> HttpStatus.FORBIDDEN;
            case TOO_MANY_ATTEMPTS -> HttpStatus.TOO_MANY_REQUESTS;
            case SETUP_DONE -> HttpStatus.CONFLICT;
            case GITLAB_PAT_INVALID,
                    GITLAB_PAT_EXPIRED,
                    GITLAB_SCOPE_MISSING,
                    GITLAB_UNREACHABLE,
                    SOURCES_INVALID,
                    AI_PROBE_FAILED -> HttpStatus.UNPROCESSABLE_ENTITY;
        };
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, e.detail());
        problem.setProperty("code", e.code().name());
        problem.setProperty(CorrelationFilter.MDC_KEY, MDC.get(CorrelationFilter.MDC_KEY));
        e.properties().forEach(problem::setProperty);
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(status);
        if (status == HttpStatus.TOO_MANY_REQUESTS) {
            builder.header(HttpHeaders.RETRY_AFTER, Integer.toString(RETRY_AFTER_SECONDS));
        }
        return builder.body(problem);
    }
}
