package dev.openbrain.assistant.adapter.in;

import dev.openbrain.assistant.application.DraftNote;
import dev.openbrain.identity.AccessScopeResolver;
import dev.openbrain.identity.CurrentUser;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/drafts")
class DraftController {
    private final DraftNote drafts;
    private final AccessScopeResolver scopes;

    DraftController(DraftNote drafts, AccessScopeResolver scopes) {
        this.drafts = drafts;
        this.scopes = scopes;
    }

    @PostMapping
    DraftNote.Draft create(CurrentUser user, @RequestBody DraftNote.Request request) {
        return drafts.draft(scopes.resolve(user.id()), user, request);
    }

    @ExceptionHandler(DraftNote.NotReadable.class)
    ResponseEntity<ProblemDetail> notReadable() {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, "Origin or target is not readable."));
    }

    @ExceptionHandler(DraftNote.PathForbidden.class)
    ResponseEntity<ProblemDetail> pathForbidden() {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "The draft path is not allowed. New notes go to the proposal folder."));
    }

    @ExceptionHandler(DraftNote.DraftRejected.class)
    ResponseEntity<ProblemDetail> rejected() {
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY)
                .body(ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_ENTITY,
                        "The draft changed text outside the requested sections. Create the draft again."));
    }

    @ExceptionHandler(DraftNote.DraftUnavailable.class)
    ResponseEntity<ProblemDetail> unavailable() {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, "Draft generation is unavailable."));
    }
}
