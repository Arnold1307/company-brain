package dev.openbrain.identity.application;

import dev.openbrain.catalog.AuthSettings;
import dev.openbrain.catalog.Catalog;
import dev.openbrain.catalog.CatalogHolder;
import dev.openbrain.identity.CurrentUser;
import dev.openbrain.identity.application.IdentityException.Code;
import dev.openbrain.identity.application.port.AccountRepository;
import dev.openbrain.identity.application.port.AuthEventLog;
import dev.openbrain.identity.application.port.AuthEventLog.Kind;
import dev.openbrain.identity.application.port.PasswordHasher;
import dev.openbrain.identity.domain.Account;
import dev.openbrain.identity.domain.PasswordPolicy;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import org.springframework.transaction.support.TransactionOperations;

/**
 * Changes the own password. Needs the current password, which counts like a sign-in attempt (the lockout applies),
 * so a taken-over session cannot guess it. Every other session of the person ends; the current one stays.
 */
public class ChangePassword {

    private final AccountRepository accounts;
    private final AuthEventLog log;
    private final PasswordHasher hasher;
    private final PasswordPolicy policy;
    private final CatalogHolder catalogHolder;
    private final Clock clock;
    private final TransactionOperations tx;

    public ChangePassword(
            AccountRepository accounts,
            AuthEventLog log,
            PasswordHasher hasher,
            PasswordPolicy policy,
            CatalogHolder catalogHolder,
            Clock clock,
            TransactionOperations tx) {
        this.accounts = accounts;
        this.log = log;
        this.hasher = hasher;
        this.policy = policy;
        this.catalogHolder = catalogHolder;
        this.clock = clock;
        this.tx = tx;
    }

    public void change(CurrentUser user, String currentSessionId, String currentPassword, String newPassword) {
        boolean localEnabled = catalogHolder.current().map(Catalog::auth).map(AuthSettings::localEnabled).orElse(true);
        if (!localEnabled) {
            throw new IdentityException(Code.LOCAL_LOGIN_DISABLED);
        }
        String accepted = Passwords.accepted(policy, newPassword);
        Account account = accounts.findById(user.id()).orElseThrow(() -> new IdentityException(Code.UNAUTHENTICATED));
        String storedHash = account.passwordHash();
        boolean matches = storedHash != null
                && !SignIn.exceedsMaxLength(currentPassword)
                && hasher.matches(PasswordPolicy.normalize(currentPassword), storedHash);
        String newHash = matches ? hasher.hash(accepted) : "";
        Instant now = clock.instant();
        boolean changed = Objects.requireNonNull(tx.execute(status -> {
            Account fresh =
                    accounts.lockById(user.id()).orElseThrow(() -> new IdentityException(Code.UNAUTHENTICATED));
            Account.Attempt attempt = fresh.attempt(matches && Objects.equals(fresh.passwordHash(), storedHash), now);
            accounts.saveSignInState(fresh.id(), attempt.account().failedAttempts(), attempt.account().lockedUntil());
            if (!attempt.granted()) {
                log.record(Kind.PASSWORD_CHANGE_FAILED, fresh.id(), null);
                if (attempt.lockedNow()) {
                    log.record(Kind.ACCOUNT_LOCKED, fresh.id(), null);
                }
                return false;
            }
            accounts.setPassword(fresh.id(), newHash, now);
            accounts.voidLinks(fresh.id(), now);
            accounts.endSessionsExcept(fresh.id(), currentSessionId);
            log.record(Kind.PASSWORD_CHANGED, fresh.id(), null);
            return true;
        }));
        if (!changed) {
            throw new IdentityException(Code.CURRENT_PASSWORD_WRONG);
        }
    }
}
