package dev.openbrain.drift.adapter.in;

import static dev.openbrain.identity.AccessScopeTestSupport.scopeOf;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

import dev.openbrain.catalog.SourceId;
import dev.openbrain.drift.application.ChangeFindingStatus;
import dev.openbrain.drift.application.ListFindings;
import dev.openbrain.drift.domain.DriftFinding;
import dev.openbrain.drift.domain.FindingId;
import dev.openbrain.drift.domain.FindingStatus;
import dev.openbrain.identity.AccessScope;
import dev.openbrain.identity.CurrentUser;
import dev.openbrain.identity.GitLabUsernameLookup;
import dev.openbrain.identity.Role;
import dev.openbrain.identity.UserId;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

class FindingControllerTest {

    private static final CurrentUser USER = new CurrentUser(new UserId(1), "mara@example.test", "Mara", Role.USER);
    private static final AccessScope SCOPE = scopeOf(new SourceId(1));

    private final ListFindings listFindings = mock(ListFindings.class);
    private final ChangeFindingStatus changeStatus = mock(ChangeFindingStatus.class);
    private final GitLabUsernameLookup usernames = mock(GitLabUsernameLookup.class);
    private final FindingController controller = new FindingController(listFindings, changeStatus, usernames);

    @Test
    void unknownStatusInListReturnsBadRequest() {
        assertThatThrownBy(() -> controller.list(SCOPE, "UNKNOWN_STATUS", null, null, null, null, USER))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(e -> {
                    ResponseStatusException rse = (ResponseStatusException) e;
                    org.assertj.core.api.Assertions.assertThat(rse.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                });
    }

    @Test
    void nullStatusInChangeReturnsBadRequest() {
        assertThatThrownBy(() -> controller.change(1L, SCOPE, USER, new FindingController.StatusRequest(null, null)))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(e -> {
                    ResponseStatusException rse = (ResponseStatusException) e;
                    org.assertj.core.api.Assertions.assertThat(rse.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                });

        assertThatThrownBy(() -> controller.change(1L, SCOPE, USER, null))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(e -> {
                    ResponseStatusException rse = (ResponseStatusException) e;
                    org.assertj.core.api.Assertions.assertThat(rse.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                });
    }

    @Test
    void missingReasonReturnsBadRequest() {
        doThrow(new ChangeFindingStatus.ReasonRequired())
                .when(changeStatus).change(new FindingId(1L), SCOPE, USER, FindingStatus.AKZEPTIERT, null);

        assertThatThrownBy(() -> controller.change(1L, SCOPE, USER, new FindingController.StatusRequest(FindingStatus.AKZEPTIERT, null)))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(e -> {
                    ResponseStatusException rse = (ResponseStatusException) e;
                    org.assertj.core.api.Assertions.assertThat(rse.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                });
    }

    @Test
    void invalidTransitionReturnsBadRequest() {
        doThrow(new DriftFinding.InvalidTransition(FindingStatus.AKZEPTIERT, FindingStatus.IN_BEARBEITUNG))
                .when(changeStatus).change(new FindingId(1L), SCOPE, USER, FindingStatus.IN_BEARBEITUNG, null);

        assertThatThrownBy(() -> controller.change(1L, SCOPE, USER, new FindingController.StatusRequest(FindingStatus.IN_BEARBEITUNG, null)))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(e -> {
                    ResponseStatusException rse = (ResponseStatusException) e;
                    org.assertj.core.api.Assertions.assertThat(rse.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                });
    }

    @Test
    void findingNotFoundReturnsNotFound() {
        doThrow(new ChangeFindingStatus.FindingNotFound())
                .when(changeStatus).change(new FindingId(1L), SCOPE, USER, FindingStatus.IN_BEARBEITUNG, null);

        assertThatThrownBy(() -> controller.change(1L, SCOPE, USER, new FindingController.StatusRequest(FindingStatus.IN_BEARBEITUNG, null)))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(e -> {
                    ResponseStatusException rse = (ResponseStatusException) e;
                    org.assertj.core.api.Assertions.assertThat(rse.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
                });
    }
}
