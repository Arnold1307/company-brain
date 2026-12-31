package dev.openbrain.ingestion.adapter.in;

import dev.openbrain.identity.AccessScope;
import dev.openbrain.ingestion.application.GetSourceStatus;
import dev.openbrain.ingestion.application.StatusView;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** {@code GET /api/status}: the operating state of the sources the signed-in person may read. */
@RestController
class StatusController {

    private final GetSourceStatus status;

    StatusController(GetSourceStatus status) {
        this.status = status;
    }

    @GetMapping("/api/status")
    StatusView status(AccessScope scope) {
        return status.read(scope);
    }
}
