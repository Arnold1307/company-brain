package dev.openbrain.identity.adapter.in;

import dev.openbrain.identity.application.IdentityException;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Identity errors as RFC 9457 problem details with a {@code code} and the correlation id. Ordered before the general
 * advice of the platform. The detail text is fixed per code and carries no input.
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
class IdentityProblemAdvice {

    /** Same MDC key as the platform's CorrelationFilter. */
    private static final String CORRELATION_ID = "correlationId";

    private static final int RETRY_AFTER_SECONDS = 60;

    @ExceptionHandler(IdentityException.class)
    ResponseEntity<ProblemDetail> identity(IdentityException e) {
        HttpStatus status = status(e.code());
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail(e.code()));
        problem.setProperty("code", e.code().name());
        problem.setProperty(CORRELATION_ID, MDC.get(CORRELATION_ID));
        ResponseEntity.BodyBuilder response = ResponseEntity.status(status);
        if (status == HttpStatus.TOO_MANY_REQUESTS) {
            response.header(HttpHeaders.RETRY_AFTER, Integer.toString(RETRY_AFTER_SECONDS));
        }
        return response.body(problem);
    }

    static HttpStatus status(IdentityException.Code code) {
        return switch (code) {
            case SIGN_IN_FAILED, UNAUTHENTICATED -> HttpStatus.UNAUTHORIZED;
            case TOO_MANY_ATTEMPTS -> HttpStatus.TOO_MANY_REQUESTS;
            case LOCAL_LOGIN_DISABLED, USER_NOT_FOUND -> HttpStatus.NOT_FOUND;
            case NOT_ALLOWED -> HttpStatus.FORBIDDEN;
            case LINK_INVALID -> HttpStatus.GONE;
            case CURRENT_PASSWORD_WRONG, PASSWORD_TOO_SHORT, PASSWORD_TOO_LONG, PASSWORD_TOO_COMMON, EMAIL_INVALID, NAME_INVALID,
                    STATUS_INVALID -> HttpStatus.BAD_REQUEST;
            case EMAIL_TAKEN, ACCOUNT_DEACTIVATED, LAST_ADMIN -> HttpStatus.CONFLICT;
        };
    }

    private static String detail(IdentityException.Code code) {
        return switch (code) {
            case SIGN_IN_FAILED -> "Email address or password is wrong.";
            case TOO_MANY_ATTEMPTS -> "Too many attempts. Try again in a minute.";
            case LOCAL_LOGIN_DISABLED -> "Password sign-in is not available.";
            case UNAUTHENTICATED -> "Sign-in required.";
            case NOT_ALLOWED -> "Not allowed.";
            case LINK_INVALID -> "This link is no longer valid. Ask an administrator for a new one.";
            case PASSWORD_TOO_SHORT -> "The password needs at least 12 characters.";
            case PASSWORD_TOO_LONG -> "The password is too long.";
            case PASSWORD_TOO_COMMON -> "This password is used too often. Choose another one.";
            case CURRENT_PASSWORD_WRONG -> "The current password is wrong.";
            case EMAIL_INVALID -> "This is not a valid email address.";
            case NAME_INVALID -> "The name must not be empty.";
            case STATUS_INVALID -> "Only ACTIVE or DEACTIVATED can be set.";
            case EMAIL_TAKEN -> "An account with this email address exists already.";
            case USER_NOT_FOUND -> "No such account.";
            case ACCOUNT_DEACTIVATED -> "The account is deactivated.";
            case LAST_ADMIN -> "The last administrator cannot be deactivated.";
        };
    }
}
