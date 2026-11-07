package dev.openbrain.identity.application;

import dev.openbrain.identity.CurrentUser;
import dev.openbrain.identity.UserId;
import dev.openbrain.identity.application.IdentityException.Code;
import dev.openbrain.identity.application.port.AccountRepository;
import dev.openbrain.identity.application.port.AuthEventLog;
import dev.openbrain.identity.application.port.AuthEventLog.Kind;
import dev.openbrain.identity.application.port.GitLabConnections;
import dev.openbrain.identity.domain.Account;
import dev.openbrain.identity.domain.PatRules;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.springframework.transaction.support.TransactionOperations;

/**
 * An administrator assigns the GitLab username of an account whose GitLab email differs from the account email. An
 * empty username removes the assignment. It changes only which GitLab account may be connected, never what is visible.
 * When the username changes or is removed, a connection that was admitted through the old username ends: the person
 * connects again. A connection admitted through the email stays. All in one transaction, the account row locked.
 */
public class AssignGitLabUsername {

    private final AccountRepository accounts;
    private final GitLabConnections connections;
    private final AuthEventLog log;
    private final Clock clock;
    private final TransactionOperations tx;

    public AssignGitLabUsername(
            AccountRepository accounts,
            GitLabConnections connections,
            AuthEventLog log,
            Clock clock,
            TransactionOperations tx) {
        this.accounts = accounts;
        this.connections = connections;
        this.log = log;
        this.clock = clock;
        this.tx = tx;
    }

    public UserView assign(CurrentUser by, UserId target, String username) {
        Admins.require(by);
        String trimmed = username.trim();
        if (!trimmed.isEmpty() && !PatRules.isValidUsername(trimmed)) {
            throw new IdentityException(Code.GITLAB_USERNAME_INVALID);
        }
        @Nullable String wanted = trimmed.isEmpty() ? null : trimmed;
        Instant now = clock.instant();
        return Objects.requireNonNull(tx.execute(status -> {
            Account account =
                    accounts.lockById(target).orElseThrow(() -> new IdentityException(Code.USER_NOT_FOUND));
            @Nullable String previous = connections.assignedUsername(target).orElse(null);
            accounts.setGitLabUsername(target, wanted, now);
            log.record(Kind.GITLAB_USERNAME_ASSIGNED, target, by.id());
            boolean same = previous == null ? wanted == null : PatRules.usernameMatches(previous, wanted);
            if (!same && connections.removeAdmittedByUsername(target, now)) {
                log.record(Kind.GITLAB_DISCONNECTED, target, by.id());
            }
            return UserView.of(account, wanted, null);
        }));
    }
}
