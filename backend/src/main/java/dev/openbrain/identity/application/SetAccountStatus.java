package dev.openbrain.identity.application;

import dev.openbrain.identity.CurrentUser;
import dev.openbrain.identity.UserDeactivated;
import dev.openbrain.identity.UserId;
import dev.openbrain.identity.application.IdentityException.Code;
import dev.openbrain.identity.application.port.AccountRepository;
import dev.openbrain.identity.application.port.AuthEventLog;
import dev.openbrain.identity.application.port.AuthEventLog.Kind;
import dev.openbrain.identity.application.port.PersonalMcpTokenRepository;
import dev.openbrain.identity.domain.Account;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.support.TransactionOperations;

/**
 * Deactivates or reactivates an account. Deactivation ends all sessions and open links at once and publishes
 * {@link UserDeactivated}. The last active administrator cannot be deactivated; the admin rows are locked so two
 * administrators cannot deactivate each other at the same time.
 */
public class SetAccountStatus {

    private final AccountRepository accounts;
    private final AuthEventLog log;
    private final ApplicationEventPublisher events;
    private final Clock clock;
    private final TransactionOperations tx;
    private final PersonalMcpTokenRepository tokens;

    public SetAccountStatus(
            AccountRepository accounts,
            AuthEventLog log,
            ApplicationEventPublisher events,
            Clock clock,
            TransactionOperations tx,
            PersonalMcpTokenRepository tokens) {
        this.accounts = accounts;
        this.log = log;
        this.events = events;
        this.clock = clock;
        this.tx = tx;
        this.tokens = tokens;
    }

    public UserView set(CurrentUser by, UserId target, Account.Status wanted) {
        Admins.require(by);
        if (wanted == Account.Status.INVITED) {
            throw new IdentityException(Code.STATUS_INVALID);
        }
        Instant now = clock.instant();
        return Objects.requireNonNull(tx.execute(status -> {
            List<UserId> activeAdmins = accounts.lockActiveAdmins();
            Account account = accounts.lockById(target).orElseThrow(() -> new IdentityException(Code.USER_NOT_FOUND));
            if (wanted == Account.Status.DEACTIVATED && account.status() != Account.Status.DEACTIVATED) {
                if (activeAdmins.contains(target) && activeAdmins.size() <= 1) {
                    throw new IdentityException(Code.LAST_ADMIN);
                }
                accounts.setStatus(target, Account.Status.DEACTIVATED, now);
                accounts.endSessions(target);
                accounts.voidLinks(target, now);
                tokens.revokeAll(target, now);
                log.record(Kind.USER_DEACTIVATED, target, by.id());
                events.publishEvent(new UserDeactivated(target));
                return withStatus(account, Account.Status.DEACTIVATED);
            }
            if (wanted == Account.Status.ACTIVE && account.status() == Account.Status.DEACTIVATED) {
                Account.Status reactivated = account.reactivatedStatus();
                accounts.setStatus(target, reactivated, now);
                log.record(Kind.USER_REACTIVATED, target, by.id());
                return withStatus(account, reactivated);
            }
            return UserView.of(account);
        }));
    }

    private static UserView withStatus(Account account, Account.Status status) {
        return new UserView(account.id(), account.email(), account.name(), account.role(), status, account.gitlabUsername(), null);
    }
}
