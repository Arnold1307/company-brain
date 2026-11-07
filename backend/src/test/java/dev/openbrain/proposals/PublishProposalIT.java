package dev.openbrain.proposals;

import static dev.openbrain.identity.AccessScopeTestSupport.scopeOfAs;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import dev.openbrain.PostgresTestBase;
import dev.openbrain.catalog.Catalog;
import dev.openbrain.catalog.CommitSha;
import dev.openbrain.identity.AccessScope;
import dev.openbrain.identity.CurrentUser;
import dev.openbrain.identity.Role;
import dev.openbrain.identity.UserId;
import dev.openbrain.identity.GitLabIdentity;
import dev.openbrain.identity.GitLabProposalAccess;
import dev.openbrain.identity.PatVault;
import dev.openbrain.knowledge.application.DocumentNotFound;
import dev.openbrain.knowledge.application.ReadDocument;
import dev.openbrain.proposals.application.ProposalFailure;
import dev.openbrain.proposals.application.PublishProposal;
import dev.openbrain.proposals.application.port.ProposalRepository;
import dev.openbrain.proposals.application.port.VaultProposalPublisher;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/** Uses PostgreSQL for receipt persistence and mocks only GitLab and the local publisher boundary. */
class PublishProposalIT extends PostgresTestBase {
    @Autowired PublishProposal publish;
    @Autowired ProposalRepository proposals;
    @Autowired Catalog catalog;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean GitLabProposalAccess connection;
    @MockitoBean PatVault pats;
    @MockitoBean VaultProposalPublisher publisher;
    @MockitoBean ReadDocument readDocument;

    private UserId userId;
    private CurrentUser user;
    private AccessScope scope;
    private static final CommitSha BASE = new CommitSha("a".repeat(40));
    private static final CommitSha RESULT = new CommitSha("b".repeat(40));

    @BeforeEach void setUp() {
        jdbc.update("delete from proposal");
        jdbc.update("delete from app_user");
        Long id = jdbc.queryForObject("""
                insert into app_user(email, name, role, status, created_at, updated_at)
                values ('proposal@example.test', 'Mara', 'USER', 'ACTIVE', now(), now()) returning id
                """, Long.class);
        userId = new UserId(java.util.Objects.requireNonNull(id));
        user = new CurrentUser(userId, "proposal@example.test", "Mara", Role.USER);
        scope = scopeOfAs(userId, catalog.vault().id());
        when(connection.canPropose(userId)).thenReturn(true);
        when(pats.identityOf(userId)).thenReturn(Optional.of(new GitLabIdentity(7, "mara", "Mara")));
        when(pats.patOf(userId)).thenReturn("dummy-pat-for-mocked-publisher");
        when(publisher.publish(any())).thenReturn(new VaultProposalPublisher.Published("open-brain/mara/test-abc123", RESULT));
        when(readDocument.read(any(), any(), any(), any())).thenThrow(new DocumentNotFound());
    }

    @Test void successfulPublishStoresOnlyReceiptAfterPublisherSuccess() {
        var receipt = publish.publish(scope, user, new PublishProposal.Request(
                "Test", "# Test\n", "", BASE, "finding/42"));
        assertThat(receipt.id()).isPositive();
        assertThat(receipt.path()).startsWith(catalog.vaultSettings().proposalFolder().replaceAll("/+$", "") + "/test-");
        assertThat(jdbc.queryForObject("select count(*) from proposal where author_id = ?", Integer.class, userId.value()))
                .isEqualTo(1);
        verify(publisher).publish(any());
    }

    @Test void unauthorizedSourceDoesNotReachPublisherOrPat() {
        AccessScope foreign = scopeOfAs(userId, new dev.openbrain.catalog.SourceId(987654));
        assertThatThrownBy(() -> publish.publish(foreign, user,
                new PublishProposal.Request("Test", "body", "", BASE, "finding/42")))
                .isInstanceOf(ProposalFailure.class);
        verifyNoInteractions(publisher, pats);
    }

    @Test void secretErrorReportsLineAndDoesNotWriteOrPersist() {
        assertThatThrownBy(() -> publish.publish(scope, user,
                new PublishProposal.Request("Test", "safe\nglpat-abcdefghij1234567890", "", BASE, "finding/42")))
                .isInstanceOfSatisfying(ProposalFailure.class, failure -> {
                    assertThat(failure.code()).isEqualTo(ProposalFailure.Code.SECRET_FOUND);
                    assertThat(failure.line()).isEqualTo(2);
                });
        verifyNoInteractions(publisher);
        assertThat(jdbc.queryForObject("select count(*) from proposal", Integer.class)).isZero();
    }
}
