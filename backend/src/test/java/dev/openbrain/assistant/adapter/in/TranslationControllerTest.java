package dev.openbrain.assistant.adapter.in;

import static dev.openbrain.identity.AccessScopeTestSupport.scopeOf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

import dev.openbrain.assistant.application.TranslateChange;
import dev.openbrain.assistant.application.TranslationUnavailable;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.changes.ChangeId;
import dev.openbrain.identity.AccessScope;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class TranslationControllerTest {
    @Test
    void aiOutageMapsTo503() {
        TranslateChange translate = mock(TranslateChange.class);
        AccessScope scope = scopeOf(new SourceId(1));
        doThrow(new TranslationUnavailable.AiUnavailable())
                .when(translate).get(scope, new ChangeId(9));
        ResponseEntity<?> response = new TranslationController(translate).translate(9, scope);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    }

    @Test
    void unreadableChangeMapsTo404() {
        TranslateChange translate = mock(TranslateChange.class);
        AccessScope scope = scopeOf(new SourceId(1));
        doThrow(new TranslationUnavailable.ChangeNotReadable())
                .when(translate).get(scope, new ChangeId(9));
        ResponseEntity<?> response = new TranslationController(translate).translate(9, scope);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }
}
