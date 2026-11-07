package dev.openbrain.proposals.adapter.in;

import dev.openbrain.identity.AccessScope;
import dev.openbrain.identity.CurrentUser;
import dev.openbrain.proposals.application.ProposalFailure;
import dev.openbrain.proposals.application.ListOpenProposals;
import dev.openbrain.proposals.application.PublishProposal;
import dev.openbrain.proposals.application.port.VaultUnavailableException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/proposals")
class ProposalController {
    private final PublishProposal publish;
    private final ListOpenProposals list;
    ProposalController(PublishProposal publish, ListOpenProposals list) {
        this.publish = publish;
        this.list = list;
    }

    @GetMapping
    ResponseEntity<?> open(CurrentUser user) {
        return ResponseEntity.ok(list.list(user));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    PublishProposal.Receipt submit(AccessScope scope, CurrentUser user, @RequestBody PublishProposal.Request request) {
        return publish.publish(scope, user, request);
    }

    @ExceptionHandler(ProposalFailure.class)
    ProblemDetail proposalFailure(ProposalFailure failure) {
        HttpStatus status = switch (failure.code()) {
            case VAULT_ACCESS_REQUIRED -> HttpStatus.NOT_FOUND;
            case NO_WRITE_RIGHTS -> HttpStatus.FORBIDDEN;
            case INVALID_REQUEST, PATH_FORBIDDEN, SECRET_FOUND -> HttpStatus.BAD_REQUEST;
            case BASE_CHANGED, BRANCH_EXISTS -> HttpStatus.CONFLICT;
        };
        String detail = switch (failure.code()) {
            case VAULT_ACCESS_REQUIRED -> "No such vault.";
            case NO_WRITE_RIGHTS -> "GitLab write access is required: your GitLab role in the Vault project must be "
                    + "Rolle Developer or higher, and the connection needs write access.";
            case INVALID_REQUEST -> "The proposal request is invalid. Check the title, the path and the base commit.";
            case PATH_FORBIDDEN -> "The proposal path is not allowed.";
            case SECRET_FOUND -> "A possible secret was found on line " + failure.line() + ".";
            case BASE_CHANGED -> "The vault changed. Refresh and submit again.";
            case BRANCH_EXISTS -> "A proposal with this identifier already exists.";
        };
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setProperty("code", failure.code().name());
        if (failure.code() == ProposalFailure.Code.SECRET_FOUND) problem.setProperty("line", failure.line());
        return problem;
    }

    @ExceptionHandler(ListOpenProposals.NotReadable.class)
    ResponseEntity<ProblemDetail> notReadable() {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, "No such vault."));
    }

    @ExceptionHandler(VaultUnavailableException.class)
    ResponseEntity<ProblemDetail> vaultUnavailable() {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, "The Vault could not be reached. Try again later."));
    }

    @ExceptionHandler(ListOpenProposals.Unavailable.class)
    ResponseEntity<ProblemDetail> unavailable() {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, "Proposal service is unavailable."));
    }
}
