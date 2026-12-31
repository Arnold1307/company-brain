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
import dev.openbrain.identity.domain.AttemptLimit;
import dev.openbrain.identity.domain.LinkToken;
import dev.openbrain.identity.domain.PasswordPolicy;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import org.springframework.transaction.support.TransactionOperations;

/**
 * Password sign-in. Every attempt that passes the per-address limit costs exactly one Argon2 comparison, also for
 * unknown addresses (against a fixed hash), so neither the answer nor its timing tells whether an address exists.
 * Wrong password, unknown address, locked, invited and deactivated accounts all fail with {@code SIGN_IN_FAILED}.
 */
public class SignIn {

    private final AccountRepository accounts;
    private final AuthEventLog log;
    private final PasswordHasher hasher;
    private final AttemptLimit perAddress;
    private final CatalogHolder catalogHolder;
    private final Clock clock;
    private final TransactionOperations tx;
    private final String fixedHash;

    public SignIn(
            AccountRepository accounts,
            AuthEventLog log,
            PasswordHasher hasher,
            AttemptLimit perAddress,
            CatalogHolder catalogHolder,
            Clock clock,
            TransactionOperations tx) {
        this.accounts = accounts;
        this.log = log;
        this.hasher = hasher;
        this.perAddress = perAddress;
        this.catalogHolder = catalogHolder;
        this.clock = clock;
        this.tx = tx;
        this.fixedHash = hasher.hash(LinkToken.generate().value());
    }

    public CurrentUser signIn(String email, String password, String clientAddress) {
        boolean localEnabled = catalogHolder.current().map(Catalog::auth).map(AuthSettings::localEnabled).orElse(true);
        if (!localEnabled) {
            throw new IdentityException(Code.LOCAL_LOGIN_DISABLED);
        }
        Instant now = clock.instant();
        if (!perAddress.tryAcquire(clientAddress, now)) {
            log.record(Kind.SIGN_IN_THROTTLED, null, null);
            throw new IdentityException(Code.TOO_MANY_ATTEMPTS);
        }
        if (exceedsMaxLength(password)) {
            // Rejected before normalization and hashing, for every address alike: reveals nothing about the address.
            log.record(Kind.SIGN_IN_FAILED, null, null);
            throw new IdentityException(Code.SIGN_IN_FAILED);
        }
        Optional<Account> found = accounts.findByEmail(Account.normalizeEmail(email));
        String storedHash = found.map(Account::passwordHash).orElse(null);
        String compareWith = storedHash == null ? fixedHash : storedHash;
        boolean matches = hasher.matches(PasswordPolicy.normalize(password), compareWith) && storedHash != null;
        if (found.isEmpty()) {
            log.record(Kind.SIGN_IN_FAILED, null, null);
            throw new IdentityException(Code.SIGN_IN_FAILED);
        }
        Account.Attempt attempt = Objects.requireNonNull(tx.execute(status -> {
            Account fresh = accounts.lockById(found.get().id()).orElseThrow(() -> new IdentityException(Code.SIGN_IN_FAILED));
            // The hash may have changed since it was read; then the comparison above says nothing.
            boolean stillMatches = matches && Objects.equals(fresh.passwordHash(), storedHash);
            Account.Attempt result = fresh.attempt(stillMatches, now);
            accounts.saveSignInState(fresh.id(), result.account().failedAttempts(), result.account().lockedUntil());
            log.record(result.granted() ? Kind.SIGN_IN_SUCCEEDED : Kind.SIGN_IN_FAILED, fresh.id(), null);
            if (result.lockedNow()) {
                log.record(Kind.ACCOUNT_LOCKED, fresh.id(), null);
            }
            return result;
        }));
        if (!attempt.granted()) {
            throw new IdentityException(Code.SIGN_IN_FAILED);
        }
        return attempt.account().asCurrentUser();
    }

    /** Raw input over the policy maximum; checked on UTF-16 length first so huge inputs are not even counted. */
    static boolean exceedsMaxLength(String password) {
        return password.length() > 2 * PasswordPolicy.MAX_LENGTH
                || password.codePointCount(0, password.length()) > PasswordPolicy.MAX_LENGTH;
    }
}
