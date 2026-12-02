package dev.openbrain.docgen.adapter.in;

import dev.openbrain.docgen.domain.DocGenException;
import dev.openbrain.platform.web.CorrelationFilter;
import dev.openbrain.proposals.application.ProposalFailure;
import dev.openbrain.proposals.application.port.VaultUnavailableException;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Maps {@link DocGenException} and proposal publish errors on {@link DocRunController} to RFC 9457 problems. */
@RestControllerAdvice(assignableTypes = DocRunController.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
class DocGenProblemAdvice {

    @ExceptionHandler(DocGenException.class)
    ResponseEntity<ProblemDetail> handleDocGen(DocGenException e) {
        HttpStatus status = switch (e.code()) {
            case DOCGEN_NOT_FOUND -> HttpStatus.NOT_FOUND;
            case DOCGEN_CODE_DISABLED, DOCGEN_TOO_LARGE -> HttpStatus.UNPROCESSABLE_ENTITY;
            case DOCGEN_LIMIT_REACHED -> HttpStatus.TOO_MANY_REQUESTS;
            case DOCGEN_NOT_READY, DOCGEN_CONFLICT -> HttpStatus.CONFLICT;
        };
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, e.getMessage() == null ? e.code().name() : e.getMessage());
        problem.setProperty("code", e.code().name());
        problem.setProperty(CorrelationFilter.MDC_KEY, MDC.get(CorrelationFilter.MDC_KEY));
        if (!e.conflicts().isEmpty()) {
            problem.setProperty("conflicts", e.conflicts());
        }
        return ResponseEntity.status(status).body(problem);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<ProblemDetail> handleInvalid(IllegalArgumentException e) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST, e.getMessage() == null ? "Ungültige Anfrage." : e.getMessage());
        problem.setProperty("code", "INVALID_REQUEST");
        problem.setProperty(CorrelationFilter.MDC_KEY, MDC.get(CorrelationFilter.MDC_KEY));
        return ResponseEntity.badRequest().body(problem);
    }

    @ExceptionHandler(ProposalFailure.class)
    ResponseEntity<ProblemDetail> handleProposalFailure(ProposalFailure failure) {
        HttpStatus status = switch (failure.code()) {
            case VAULT_ACCESS_REQUIRED -> HttpStatus.NOT_FOUND;
            case NO_WRITE_RIGHTS -> HttpStatus.FORBIDDEN;
            case INVALID_REQUEST, PATH_FORBIDDEN, SECRET_FOUND -> HttpStatus.BAD_REQUEST;
            case BASE_CHANGED, BRANCH_EXISTS -> HttpStatus.CONFLICT;
        };
        String detail = switch (failure.code()) {
            case VAULT_ACCESS_REQUIRED -> "Kein Zugriff auf die Wissensbasis.";
            case NO_WRITE_RIGHTS -> "Schreibrechte im Vault-Projekt (Developer oder höher) erforderlich.";
            case INVALID_REQUEST -> "Die Anfrage zur Vault-Veröffentlichung ist ungültig.";
            case PATH_FORBIDDEN -> "Der Zielpfad im Vault ist nicht zulässig.";
            case SECRET_FOUND -> "Mögliches Geheimnis in Zeile " + failure.line() + " gefunden.";
            case BASE_CHANGED -> "Die Wissensbasis wurde geändert. Bitte erneut versuchen.";
            case BRANCH_EXISTS -> "Ein Vorschlag mit dieser Kennung existiert bereits.";
        };
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setProperty("code", failure.code().name());
        problem.setProperty(CorrelationFilter.MDC_KEY, MDC.get(CorrelationFilter.MDC_KEY));
        return ResponseEntity.status(status).body(problem);
    }

    @ExceptionHandler(VaultUnavailableException.class)
    ResponseEntity<ProblemDetail> handleVaultUnavailable() {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.SERVICE_UNAVAILABLE, "Das Obsidian-Vault ist derzeit nicht erreichbar.");
        problem.setProperty("code", "VAULT_UNAVAILABLE");
        problem.setProperty(CorrelationFilter.MDC_KEY, MDC.get(CorrelationFilter.MDC_KEY));
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(problem);
    }
}
