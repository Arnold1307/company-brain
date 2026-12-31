package dev.openbrain.identity.application;

import dev.openbrain.identity.CurrentUser;
import dev.openbrain.identity.Role;
import dev.openbrain.identity.UserId;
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
import java.util.Optional;
import org.springframework.transaction.support.TransactionOperations;

/**
 * Creates and immediately activates the very first administrator account during initial setup, serialized via
 * {@link AccountRepository#lockActiveAdmins()} so concurrent calls produce at most one administrator.
 */
public class CreateFirstAdmin {

    private static final int MAX_NAME_LENGTH = 200;

    private final AccountRepository accounts;
    private final AuthEventLog log;
    private final PasswordHasher hasher;
    private final PasswordPolicy policy;
    private final Clock clock;
    private final TransactionOperations tx;

    public CreateFirstAdmin(
            AccountRepository accounts,
            AuthEventLog log,
            PasswordHasher hasher,
            PasswordPolicy policy,
            Clock clock,
            TransactionOperations tx) {
        this.accounts = accounts;
        this.log = log;
        this.hasher = hasher;
        this.policy = policy;
        this.clock = clock;
        this.tx = tx;
    }

    /**
     * Validates input and creates the first active administrator, or returns {@link Optional#empty()} when an active
     * administrator already exists.
     */
    public Optional<CurrentUser> create(String email, String name, String password) {
        String normalized = Account.normalizeEmail(email);
        if (!Account.isValidEmail(normalized)) {
            throw new IdentityException(Code.EMAIL_INVALID);
        }
        String cleanName = name.strip();
        if (cleanName.isEmpty() || cleanName.length() > MAX_NAME_LENGTH) {
            throw new IdentityException(Code.NAME_INVALID);
        }
        String accepted = Passwords.accepted(policy, password);
        String hash = hasher.hash(accepted);
        Instant now = clock.instant();
        return Objects.requireNonNull(tx.execute(status -> {
            if (!accounts.lockActiveAdmins().isEmpty()) {
                return Optional.empty();
            }
            UserId id = accounts.insertInvited(normalized, cleanName, Role.ADMIN, now)
                    .orElseThrow(() -> new IdentityException(Code.EMAIL_TAKEN));
            accounts.setPassword(id, hash, now);
            log.record(Kind.ACCOUNT_ACTIVATED, id, id);
            return Optional.of(new CurrentUser(id, normalized, cleanName, Role.ADMIN));
        }));
    }
}
