package dev.openbrain.identity.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import dev.openbrain.identity.CurrentUser;
import dev.openbrain.identity.Role;
import dev.openbrain.identity.UserDeactivated;
import dev.openbrain.identity.UserId;
import dev.openbrain.identity.application.IdentityException.Code;
import dev.openbrain.identity.application.port.AccountRepository;
import dev.openbrain.identity.application.port.AccountRepository.LinkPurpose;
import dev.openbrain.identity.application.port.AuthEventLog;
import dev.openbrain.identity.application.port.AuthEventLog.Kind;
import dev.openbrain.identity.application.port.GitLabConnections;
import dev.openbrain.identity.domain.Account;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.support.TransactionOperations;

/** The use cases check the administrator role themselves and write the audit trail. */
class AccountAdministrationTest {

    private static final Instant NOW = Instant.parse("2026-12-16T09:00:00Z");
    private static final CurrentUser ADMIN = new CurrentUser(new UserId(1), "admin@firma.de", "Admin", Role.ADMIN);
    private static final CurrentUser USER = new CurrentUser(new UserId(2), "user@firma.de", "User", Role.USER);
    private static final UserId TARGET = new UserId(3);

    private final AccountRepository accounts = mock(AccountRepository.class);
    private final GitLabConnections connections = mock(GitLabConnections.class);
    private final AuthEventLog log = mock(AuthEventLog.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    private final TransactionOperations tx = TransactionOperations.withoutTransaction();

    private final SetAccountStatus setStatus = new SetAccountStatus(accounts, log, events, clock, tx,
            mock(dev.openbrain.identity.application.port.PersonalMcpTokenRepository.class));
    private final AssignGitLabUsername assignUsername =
            new AssignGitLabUsername(accounts, connections, log, clock, tx);
    private final IssueResetLink issueResetLink =
            new IssueResetLink(accounts, log, "https://brain.firma.de", clock, tx);
    private final InviteUser inviteUser = new InviteUser(accounts, log, "https://brain.firma.de", clock, tx);
    private final ListUsers listUsers = new ListUsers(accounts);

    @Test
    void nonAdminIsRefusedBeforeAnythingIsRead() {
        assertRefused(() -> setStatus.set(USER, TARGET, Account.Status.DEACTIVATED));
        assertRefused(() -> assignUsername.assign(USER, TARGET, "erika"));
        assertRefused(() -> issueResetLink.issue(USER, TARGET));
        assertRefused(() -> inviteUser.invite(USER, "neu@firma.de", "Neu", Role.ADMIN));
        assertRefused(() -> listUsers.list(USER, 0, 20));

        verifyNoInteractions(accounts, connections, log, events);
    }

    @Test
    void deactivationEndsSessionsVoidsLinksAndIsLogged() {
        when(accounts.lockActiveAdmins()).thenReturn(List.of(ADMIN.id()));
        when(accounts.lockById(TARGET)).thenReturn(Optional.of(account(Account.Status.ACTIVE)));

        UserView view = setStatus.set(ADMIN, TARGET, Account.Status.DEACTIVATED);

        assertThat(view.status()).isEqualTo(Account.Status.DEACTIVATED);
        verify(accounts).setStatus(TARGET, Account.Status.DEACTIVATED, NOW);
        verify(accounts).endSessions(TARGET);
        verify(accounts).voidLinks(TARGET, NOW);
        verify(log).record(Kind.USER_DEACTIVATED, TARGET, ADMIN.id());
        verify(events).publishEvent(new UserDeactivated(TARGET));
    }

    @Test
    void reactivationIsLogged() {
        when(accounts.lockById(TARGET)).thenReturn(Optional.of(account(Account.Status.DEACTIVATED)));

        UserView view = setStatus.set(ADMIN, TARGET, Account.Status.ACTIVE);

        assertThat(view.status()).isEqualTo(Account.Status.ACTIVE);
        verify(log).record(Kind.USER_REACTIVATED, TARGET, ADMIN.id());
    }

    @Test
    void unchangedStatusReturnsTheAccountWithoutWriting() {
        when(accounts.lockById(TARGET)).thenReturn(Optional.of(account(Account.Status.ACTIVE)));

        UserView view = setStatus.set(ADMIN, TARGET, Account.Status.ACTIVE);

        assertThat(view.id()).isEqualTo(TARGET);
        verify(accounts, never()).setStatus(any(), any(), any());
        verifyNoInteractions(log, events);
    }

    @Test
    void changedUsernameEndsTheConnectionAndBothAreLogged() {
        when(accounts.lockById(TARGET)).thenReturn(Optional.of(account(Account.Status.ACTIVE)));
        when(connections.assignedUsername(TARGET)).thenReturn(Optional.of("alt"));
        when(connections.removeAdmittedByUsername(TARGET, NOW)).thenReturn(true);

        assignUsername.assign(ADMIN, TARGET, "neu");

        verify(accounts).setGitLabUsername(TARGET, "neu", NOW);
        verify(log).record(Kind.GITLAB_USERNAME_ASSIGNED, TARGET, ADMIN.id());
        verify(log).record(Kind.GITLAB_DISCONNECTED, TARGET, ADMIN.id());
    }

    @Test
    void unchangedUsernameKeepsTheConnection() {
        when(accounts.lockById(TARGET)).thenReturn(Optional.of(account(Account.Status.ACTIVE)));
        when(connections.assignedUsername(TARGET)).thenReturn(Optional.of("erika"));

        assignUsername.assign(ADMIN, TARGET, "erika");

        verify(connections, never()).removeAdmittedByUsername(any(), any());
    }

    @Test
    void resetLinkReplacesOpenLinksAndIsLogged() {
        when(accounts.lockById(TARGET)).thenReturn(Optional.of(account(Account.Status.ACTIVE)));

        String link = issueResetLink.issue(ADMIN, TARGET);

        assertThat(link).startsWith("https://brain.firma.de/konto-einrichten?token=");
        verify(accounts).voidLinks(TARGET, NOW);
        verify(accounts).insertLink(eq(TARGET), any(), eq(LinkPurpose.RESET), eq(NOW.plus(OneTimeLinks.VALIDITY)), eq(NOW));
        verify(log).record(Kind.RESET_LINK_ISSUED, TARGET, ADMIN.id());
    }

    @Test
    void unknownAccountIsReported() {
        when(accounts.lockById(TARGET)).thenReturn(Optional.empty());

        assertCode(Code.USER_NOT_FOUND, () -> setStatus.set(ADMIN, TARGET, Account.Status.ACTIVE));
        assertCode(Code.USER_NOT_FOUND, () -> assignUsername.assign(ADMIN, TARGET, "erika"));
        assertCode(Code.USER_NOT_FOUND, () -> issueResetLink.issue(ADMIN, TARGET));
    }

    @Test
    void listReadsTheRequestedPage() {
        when(accounts.page(anyInt(), anyInt())).thenReturn(List.of());

        listUsers.list(ADMIN, 2, 20);

        verify(accounts).page(40, 20);
    }

    @Test
    void purgeLogsEveryDeletedPatAndReturnsTheirNumber() {
        UserId other = new UserId(4);
        when(connections.removeUnusedSince(NOW.minus(PurgeInactivePats.INACTIVE_LIMIT), NOW))
                .thenReturn(List.of(TARGET, other));

        int purged = new PurgeInactivePats(connections, log, clock, tx).purge();

        assertThat(purged).isEqualTo(2);
        verify(log).record(Kind.PAT_PURGED, TARGET, null);
        verify(log).record(Kind.PAT_PURGED, other, null);
    }

    @Test
    void signOutIsLogged() {
        new SignOut(log).signOut(TARGET);

        verify(log).record(Kind.SIGN_OUT, TARGET, null);
    }

    private static Account account(Account.Status status) {
        return new Account(TARGET, "erika@firma.de", "Erika", Role.USER, status, "hash", 0, null);
    }

    private static void assertRefused(ThrowingCallable call) {
        assertCode(Code.NOT_ALLOWED, call);
    }

    private static void assertCode(Code code, ThrowingCallable call) {
        assertThatThrownBy(call)
                .isInstanceOfSatisfying(IdentityException.class, e -> assertThat(e.code()).isEqualTo(code));
    }
}
