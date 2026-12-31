package dev.openbrain.proposals;

import static dev.openbrain.identity.AccessScopeTestSupport.scopeOfAs;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import dev.openbrain.PostgresTestBase;
import dev.openbrain.catalog.CatalogHolder;
import dev.openbrain.catalog.CommitSha;
import dev.openbrain.identity.AccessScope;
import dev.openbrain.identity.CurrentUser;
import dev.openbrain.identity.Role;
import dev.openbrain.identity.UserId;
import dev.openbrain.identity.GitLabIdentity;
import dev.openbrain.identity.GitLabProposalAccess;
import dev.openbrain.identity.PatVault;
import dev.openbrain.knowledge.application.DocumentNotFound;
import dev.openbrain.knowledge.application.DocumentView;
import dev.openbrain.knowledge.application.ReadDocument;
import dev.openbrain.proposals.application.ProposalFailure;
import dev.openbrain.proposals.application.PublishProposal;
import dev.openbrain.proposals.application.port.ProposalRepository;
import dev.openbrain.proposals.application.port.VaultProposalPublisher;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/** Uses PostgreSQL for receipt persistence and mocks only GitLab and the local publisher boundary. */
class PublishProposalIT extends PostgresTestBase {
    @Autowired PublishProposal publish;
    @Autowired ProposalRepository proposals;
    @Autowired CatalogHolder catalogHolder;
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
        scope = scopeOfAs(userId, catalogHolder.require().vault().id());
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
        assertThat(receipt.path()).startsWith(catalogHolder.require().vaultSettings().proposalFolder().replaceAll("/+$", "") + "/test-");
        assertThat(jdbc.queryForObject("select count(*) from proposal where author_id = ?", Integer.class, userId.value()))
                .isEqualTo(1);
        verify(publisher).publish(any());
    }

    @Test void newNoteDefaultsToProposalFolder() {
        var receipt = publish.publish(scope, user, request("Test", "# Test\n", null));
        assertThat(receipt.path()).startsWith(folder() + "/test-");
        assertThat(submitted().path()).isEqualTo(receipt.path());
    }

    @Test void newNoteGetsFrontmatterWithEscapedTitle() {
        publish.publish(scope, user, request("Sie sagt \"Hallo\"", "# Test\n", folder() + "/x.md"));
        assertThat(submitted().newContent())
                .startsWith("---\ntitle: \"Sie sagt \\\"Hallo\\\"\"\ncreated: ")
                .endsWith("\n---\n\n# Test\n");
    }

    @Test void branchFollowsPattern() {
        publish.publish(scope, user, request("Rückgabe Frist", "# Test\n", null));
        assertThat(submitted().branch()).matches("open-brain/mara/[a-z0-9-]+-[a-z0-9]{3,}");
    }

    @Test void umlautPathIsAcceptedAndReachesThePublisher() {
        var receipt = publish.publish(scope, user, request("Rückgabe", "# Test\n", folder() + "/Rückgabe Prozess.md"));
        assertThat(receipt.path()).isEqualTo(folder() + "/Rückgabe Prozess.md");
        assertThat(submitted().path()).isEqualTo(folder() + "/Rückgabe Prozess.md");
    }

    @Test void existingNoteOutsideTheProposalFolderMayBeEdited() {
        existingNote("fachlich/Retouren.md");
        publish.publish(scope, user, request("Retouren", "# Retouren\nneu\n", "fachlich/Retouren.md"));
        var commit = submitted();
        assertThat(commit.path()).isEqualTo("fachlich/Retouren.md");
        assertThat(commit.newContent()).isEqualTo("# Retouren\nneu\n");
    }

    @Test void newNoteOutsideTheProposalFolderIsPathForbiddenBeforePat() {
        assertThatThrownBy(() -> publish.publish(scope, user, request("Neu", "# Neu\n", "fachlich/neu.md")))
                .isInstanceOfSatisfying(ProposalFailure.class,
                        failure -> assertThat(failure.code()).isEqualTo(ProposalFailure.Code.PATH_FORBIDDEN));
        verifyNoInteractions(publisher, pats);
    }

    @Test void forbiddenPathIsRefusedBeforePat() {
        assertThatThrownBy(() -> publish.publish(scope, user, request("Test", "x", ".obsidian/app.md")))
                .isInstanceOfSatisfying(ProposalFailure.class,
                        failure -> assertThat(failure.code()).isEqualTo(ProposalFailure.Code.PATH_FORBIDDEN));
        verifyNoInteractions(publisher, pats);
    }

    @Test void secretErrorReportsLineAndDoesNotWriteOrPersist() {
        assertThatThrownBy(() -> publish.publish(scope, user,
                new PublishProposal.Request("Test", "safe\nglpat-abcdefghij1234567890", "", BASE, "finding/42")))
                .isInstanceOfSatisfying(ProposalFailure.class, failure -> {
                    assertThat(failure.code()).isEqualTo(ProposalFailure.Code.SECRET_FOUND);
                    assertThat(failure.line()).isEqualTo(2);
                });
        verifyNoInteractions(publisher, pats);
        assertThat(jdbc.queryForObject("select count(*) from proposal", Integer.class)).isZero();
    }

    @Test void secretInTitleIsBlockedBeforePat() {
        assertThatThrownBy(() -> publish.publish(scope, user, request("glpat-abcdefghij1234567890", "# Test\n", null)))
                .isInstanceOfSatisfying(ProposalFailure.class, failure -> {
                    assertThat(failure.code()).isEqualTo(ProposalFailure.Code.SECRET_FOUND);
                    assertThat(failure.line()).isEqualTo(1);
                });
        verifyNoInteractions(publisher, pats);
    }

    @Test void titleWithLineBreakCannotInjectFrontmatterAndIsInvalid() {
        assertThatThrownBy(() -> publish.publish(scope, user,
                request("Test\ntags: [admin]", "# Test\n", null)))
                .isInstanceOfSatisfying(ProposalFailure.class,
                        failure -> assertThat(failure.code()).isEqualTo(ProposalFailure.Code.INVALID_REQUEST));
        verifyNoInteractions(publisher, pats);
    }

    @Test void missingBaseCommitIsInvalidBeforePat() {
        assertThatThrownBy(() -> publish.publish(scope, user,
                new PublishProposal.Request("Test", "# Test\n", "", null, "finding/42")))
                .isInstanceOfSatisfying(ProposalFailure.class,
                        failure -> assertThat(failure.code()).isEqualTo(ProposalFailure.Code.INVALID_REQUEST));
        verifyNoInteractions(publisher, pats);
    }

    @Test void nullRequestIsInvalidNotAnIllegalArgument() {
        assertThatThrownBy(() -> publish.publish(scope, user, null))
                .isInstanceOfSatisfying(ProposalFailure.class,
                        failure -> assertThat(failure.code()).isEqualTo(ProposalFailure.Code.INVALID_REQUEST));
        verifyNoInteractions(publisher, pats);
    }

    @Test void changedNoteReturnsBaseChangedAndPersistsNothing() {
        existingNote("inbox/x.md");
        when(publisher.publish(any())).thenReturn(new VaultProposalPublisher.BaseChanged(BASE, "c".repeat(40)));
        assertThatThrownBy(() -> publish.publish(scope, user, request("X", "# X\n", "inbox/x.md")))
                .isInstanceOfSatisfying(ProposalFailure.class,
                        failure -> assertThat(failure.code()).isEqualTo(ProposalFailure.Code.BASE_CHANGED));
        assertThat(jdbc.queryForObject("select count(*) from proposal", Integer.class)).isZero();
    }

    @Test void refusedPushIsNoWriteRightsForTheGuestRole() {
        when(publisher.publish(any())).thenReturn(new VaultProposalPublisher.PushDenied("open-brain/mara/x-1", "remote rejected"));
        assertThatThrownBy(() -> publish.publish(scope, user, request("Test", "# Test\n", null)))
                .isInstanceOfSatisfying(ProposalFailure.class,
                        failure -> assertThat(failure.code()).isEqualTo(ProposalFailure.Code.NO_WRITE_RIGHTS));
        assertThat(jdbc.queryForObject("select count(*) from proposal", Integer.class)).isZero();
    }

    @Test void patWithoutWriteScopeIsNoWriteRightsBeforeAnyPatUse() {
        when(connection.canPropose(userId)).thenReturn(false);
        assertThatThrownBy(() -> publish.publish(scope, user, request("Test", "# Test\n", null)))
                .isInstanceOfSatisfying(ProposalFailure.class,
                        failure -> assertThat(failure.code()).isEqualTo(ProposalFailure.Code.NO_WRITE_RIGHTS));
        verifyNoInteractions(publisher);
        verify(pats, never()).patOf(any());
    }

    @Test void publisherRefusalBecomesInvalidRequestWithoutItsMessage() {
        when(publisher.publish(any())).thenThrow(new IllegalArgumentException("proposal branch must be under open-brain/x"));
        assertThatThrownBy(() -> publish.publish(scope, user, request("Test", "# Test\n", null)))
                .isInstanceOfSatisfying(ProposalFailure.class,
                        failure -> assertThat(failure.code()).isEqualTo(ProposalFailure.Code.INVALID_REQUEST));
    }

    @Test void unauthorizedSourceDoesNotReachPublisherOrPat() {
        AccessScope foreign = scopeOfAs(userId, new dev.openbrain.catalog.SourceId(987654));
        assertThatThrownBy(() -> publish.publish(foreign, user,
                new PublishProposal.Request("Test", "body", "", BASE, "finding/42")))
                .isInstanceOfSatisfying(ProposalFailure.class,
                        failure -> assertThat(failure.code()).isEqualTo(ProposalFailure.Code.VAULT_ACCESS_REQUIRED));
        verifyNoInteractions(publisher, pats);
    }

    private String folder() {
        return catalogHolder.require().vaultSettings().proposalFolder().replaceAll("/+$", "");
    }

    private PublishProposal.Request request(String title, String content, @Nullable String path) {
        return new PublishProposal.Request(title, content, path, BASE, "finding/42");
    }

    private void existingNote(String path) {
        doReturn(mock(DocumentView.class)).when(readDocument).read(any(), any(), eq(path), any());
    }

    private dev.openbrain.proposals.ProposalCommit submitted() {
        ArgumentCaptor<dev.openbrain.proposals.ProposalCommit> captor =
                ArgumentCaptor.forClass(dev.openbrain.proposals.ProposalCommit.class);
        verify(publisher).publish(captor.capture());
        return captor.getValue();
    }
}
