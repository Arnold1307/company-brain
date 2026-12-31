package dev.openbrain.changes.adapter.in;

import dev.openbrain.catalog.SourceId;
import dev.openbrain.changes.application.GetGoLiveView;
import dev.openbrain.changes.application.GoLiveView;
import dev.openbrain.changes.application.ProjectView;
import dev.openbrain.identity.AccessScope;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/projects")
public class GoLiveController {
    private final GetGoLiveView goLive;

    public GoLiveController(GetGoLiveView goLive) {
        this.goLive = goLive;
    }

    @GetMapping
    public List<ProjectView> projects(AccessScope scope) {
        return goLive.projects(scope);
    }

    @GetMapping("/{id}/go-live")
    public GoLiveView get(@PathVariable long id, AccessScope scope) {
        return goLive.get(scope, new SourceId(id));
    }

    /** A project the person cannot read answers exactly like one that does not exist. */
    @ExceptionHandler(GetGoLiveView.ProjectNotFound.class)
    ResponseEntity<ProblemDetail> notFound() {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, "Project not found."));
    }
}
