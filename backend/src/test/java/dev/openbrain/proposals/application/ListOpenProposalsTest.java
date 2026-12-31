package dev.openbrain.proposals.application;

import static dev.openbrain.identity.AccessScopeTestSupport.scopeOfAs;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import dev.openbrain.catalog.Catalog;
import dev.openbrain.catalog.CatalogHolder;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.catalog.SourceKind;
import dev.openbrain.catalog.SourceRef;
import dev.openbrain.identity.AccessScope;
import dev.openbrain.identity.CurrentUser;
import dev.openbrain.identity.PatVault;
import dev.openbrain.identity.Role;
import dev.openbrain.identity.UserId;
import dev.openbrain.proposals.application.port.OpenProposalsReader;
import dev.openbrain.proposals.application.port.OpenProposalsReader.MergeRequest;
import dev.openbrain.proposals.application.port.OpenProposalsReader.OpenProposals;
import dev.openbrain.testsupport.CatalogHolders;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ListOpenProposalsTest {
    private final Catalog catalog = mock(Catalog.class);
    private final CatalogHolder catalogHolder = CatalogHolders.fixed(catalog);
    private final PatVault pats = mock(PatVault.class);
    private final OpenProposalsReader reader = mock(OpenProposalsReader.class);
    private final UserId userId = new UserId(91);
    private final CurrentUser user = new CurrentUser(userId, "person@example.test", "Person", Role.USER);
    private final SourceId vaultId = new SourceId(10);
    private final SourceRef vault = new SourceRef(vaultId, SourceKind.VAULT, "knowledge/vault");
    private final AccessScope scope = scopeOfAs(userId, vaultId);

    @BeforeEach
    void setUp() {
        when(catalog.vault()).thenReturn(vault);
    }

    @Test
    void passesOnlyUsersReadPatToConfiguredVaultReader() {
        when(pats.patOf(userId)).thenReturn("user-read-api-pat");
        var mr = new MergeRequest(17, "Vault note", "https://git.test/mr/17", "open-brain/person/note",
                "OPEN", "Person", "2026-11-01T12:00:00Z", List.of());
        when(reader.list("user-read-api-pat")).thenReturn(new OpenProposals(List.of(mr), List.of()));
        var service = new ListOpenProposals(catalogHolder, pats, reader);

        var result = service.list(scope, user);

        assertThat(result.mergeRequests()).hasSize(1);
        assertThat(result.mergeRequests().getFirst().title()).isEqualTo("Vault note");
        verify(reader).list("user-read-api-pat");
    }

    @Test
    void userWithoutVaultReadAccessGetsEmptyListingWithoutQueryingReader() {
        AccessScope foreignScope = scopeOfAs(userId, new SourceId(999));
        var service = new ListOpenProposals(catalogHolder, pats, reader);

        var result = service.list(foreignScope, user);

        assertThat(result.mergeRequests()).isEmpty();
        assertThat(result.branches()).isEmpty();
        verifyNoInteractions(reader);
    }

    @Test
    void notReadableReaderReturnsEmptyListing() {
        when(pats.patOf(userId)).thenReturn("user-read-api-pat");
        when(reader.list("user-read-api-pat")).thenThrow(new OpenProposalsReader.NotReadable());
        var service = new ListOpenProposals(catalogHolder, pats, reader);

        var result = service.list(scope, user);

        assertThat(result.mergeRequests()).isEmpty();
        assertThat(result.branches()).isEmpty();
    }

    @Test
    void unavailableUserPatIsReportedWithoutQueryingGitLab() {
        when(pats.patOf(userId)).thenThrow(new IllegalStateException("connection unavailable"));
        var service = new ListOpenProposals(catalogHolder, pats, reader);

        assertThatThrownBy(() -> service.list(scope, user)).isInstanceOf(ListOpenProposals.Unavailable.class);
        verifyNoInteractions(reader);
    }
}
