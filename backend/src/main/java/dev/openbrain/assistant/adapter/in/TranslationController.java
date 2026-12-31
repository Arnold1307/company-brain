package dev.openbrain.assistant.adapter.in;

import dev.openbrain.assistant.application.TranslateChange;
import dev.openbrain.assistant.application.TranslationUnavailable;
import dev.openbrain.assistant.application.TranslationView;
import dev.openbrain.changes.ChangeId;
import dev.openbrain.identity.AccessScope;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
class TranslationController {
    private final TranslateChange translations;

    TranslationController(TranslateChange translations) { this.translations = translations; }

    @GetMapping("/api/changes/{id}/translation")
    ResponseEntity<?> translate(@PathVariable long id, AccessScope scope) {
        try {
            TranslationView view = translations.get(scope, new ChangeId(id));
            return ResponseEntity.ok(view);
        } catch (TranslationUnavailable.ChangeNotReadable missing) {
            return ResponseEntity.notFound().build();
        } catch (TranslationUnavailable.AiUnavailable unavailable) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
                            "Übersetzung ist derzeit nicht verfügbar"));
        }
    }
}
