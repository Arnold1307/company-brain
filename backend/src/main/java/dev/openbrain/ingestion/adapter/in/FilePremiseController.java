package dev.openbrain.ingestion.adapter.in;

import dev.openbrain.catalog.RefKind;
import dev.openbrain.identity.AccessScope;
import dev.openbrain.identity.CurrentUser;
import dev.openbrain.ingestion.application.FilePremiseService;
import dev.openbrain.ingestion.application.FilePremiseView;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/premises")
class FilePremiseController {
    record CreateRequest(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) @Nullable Long source,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) @Nullable RefKind ref,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) @Nullable String path) {}

    record CreatedFilePremise(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) long id) {}

    private final FilePremiseService service;

    FilePremiseController(FilePremiseService service) {
        this.service = service;
    }

    @GetMapping
    List<FilePremiseView> list(AccessScope scope, CurrentUser currentUser) {
        return service.list(scope, currentUser.id());
    }

    @PostMapping
    ResponseEntity<CreatedFilePremise> create(
            AccessScope scope, CurrentUser currentUser, @RequestBody @Nullable CreateRequest request) {
        if (request == null || request.source() == null || request.ref() == null || request.path() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Quelle, Ref und Dateipfad sind erforderlich.");
        }
        try {
            long id = service.create(scope, currentUser.id(), request.source(), request.ref(), request.path());
            return ResponseEntity.status(HttpStatus.CREATED).body(new CreatedFilePremise(id));
        } catch (DuplicateKeyException duplicate) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Diese Dateiprämisse existiert bereits.");
        }
    }

    @DeleteMapping("/{id}")
    ResponseEntity<Void> delete(@PathVariable long id, AccessScope scope, CurrentUser currentUser) {
        return service.delete(id, scope, currentUser.id())
                ? ResponseEntity.noContent().build()
                : ResponseEntity.notFound().build();
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<String> invalid(IllegalArgumentException invalid) {
        return ResponseEntity.badRequest().body(invalid.getMessage());
    }

    @ExceptionHandler(FilePremiseService.PremiseNotFound.class)
    ResponseEntity<Void> notFound() {
        return ResponseEntity.notFound().build();
    }
}
