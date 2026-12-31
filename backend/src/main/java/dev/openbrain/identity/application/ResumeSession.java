package dev.openbrain.identity.application;

import dev.openbrain.identity.CurrentUser;
import dev.openbrain.identity.Role;
import dev.openbrain.identity.UserId;
import dev.openbrain.identity.application.port.AccountRepository;
import dev.openbrain.identity.domain.Account;
import dev.openbrain.identity.domain.SessionPolicy;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;

/**
 * Checks an existing session on every request: within the idle and absolute limits, account still active, role
 * unchanged since sign-in. Empty means the session must end.
 */
public class ResumeSession {

    private final AccountRepository accounts;
    private final Clock clock;

    public ResumeSession(AccountRepository accounts, Clock clock) {
        this.accounts = accounts;
        this.clock = clock;
    }

    public Optional<CurrentUser> resume(UserId user, Role roleAtSignIn, Instant signedInAt, Instant lastSeenAt) {
        if (!SessionPolicy.isValid(signedInAt, lastSeenAt, clock.instant())) {
            return Optional.empty();
        }
        return accounts.findById(user)
                .filter(a -> a.status() == Account.Status.ACTIVE && a.role() == roleAtSignIn)
                .map(Account::asCurrentUser);
    }
}
