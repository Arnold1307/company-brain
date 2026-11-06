package dev.openbrain.proposals.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import dev.openbrain.identity.CurrentUser;
import dev.openbrain.identity.PatVault;
import dev.openbrain.identity.Role;
import dev.openbrain.identity.UserId;
import dev.openbrain.proposals.application.port.OpenProposalsReader;
import java.util.List;
import org.junit.jupiter.api.Test;

class ListOpenProposalsTest {
    private final PatVault pats = mock(PatVault.class);
    private final OpenProposalsReader reader = mock(OpenProposalsReader.class);
    private final UserId userId = new UserId(91);
    private final CurrentUser user = new CurrentUser(userId, "person@example.test", "Person", Role.USER);

    @Test
    void passesOnlyUsersReadPatToConfiguredVaultReader() {
        when(pats.patOf(userId)).thenReturn("user-read-api-pat");
        when(reader.list("user-read-api-pat")).thenReturn(List.of(
                new OpenProposalsReader.Proposal(17, "Vault note", "https://git.test/mr/17", "open-brain/person/note", "2026-11-01T12:00:00Z")));
        var service = new ListOpenProposals(pats, reader);

        var result = service.list(user);

        assertThat(result).hasSize(1);
        assertThat(result.getFirst().title()).isEqualTo("Vault note");
        verify(reader).list("user-read-api-pat");
    }

    @Test
    void unavailableUserPatIsReportedWithoutQueryingGitLab() {
        when(pats.patOf(userId)).thenThrow(new IllegalStateException("connection unavailable"));
        var service = new ListOpenProposals(pats, reader);

        assertThatThrownBy(() -> service.list(user)).isInstanceOf(ListOpenProposals.Unavailable.class);
        verifyNoInteractions(reader);
    }
}
