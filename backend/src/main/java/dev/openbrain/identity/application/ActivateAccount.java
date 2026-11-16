package dev.openbrain.identity.application;

import dev.openbrain.catalog.AuthSettings;
import dev.openbrain.catalog.Catalog;
import dev.openbrain.catalog.CatalogHolder;
import dev.openbrain.identity.application.IdentityException.Code;
import dev.openbrain.identity.application.port.AccountRepository;
import dev.openbrain.identity.application.port.AccountRepository.ConsumedLink;
import dev.openbrain.identity.application.port.AccountRepository.LinkPurpose;
import dev.openbrain.identity.application.port.AuthEventLog;
import dev.openbrain.identity.application.port.AuthEventLog.Kind;
import dev.openbrain.identity.application.port.PasswordHasher;
import dev.openbrain.identity.domain.Account;
import dev.openbrain.identity.domain.LinkToken;
import dev.openbrain.identity.domain.PasswordPolicy;
import java.time.Clock;
import java.time.Instant;
import org.springframework.transaction.support.TransactionOperations;

/**
 * Sets the password through a one-time link (invitation or reset). The password is checked before the link is used,
 * so a rejected password does not burn the link. Unknown, used, expired and deactivated links all answer
 * {@code LINK_INVALID}. The password is hashed only after the link was found live (no hashing work for junk
 * tokens); the link is then used up atomically. Every session of the account ends.
 */
public class ActivateAccount {

    private static final int MAX_TOKEN_LENGTH = 128;

    private final AccountRepository accounts;
    private final AuthEventLog log;
    private final PasswordHasher hasher;
    private final PasswordPolicy policy;
    private final CatalogHolder catalogHolder;
    private final Clock clock;
    private final TransactionOperations tx;

    public ActivateAccount(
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

    public void activate(String token, String password) {
        boolean localEnabled = catalogHolder.current().map(Catalog::auth).map(AuthSettings::localEnabled).orElse(true);
        if (!localEnabled) {
            throw new IdentityException(Code.LOCAL_LOGIN_DISABLED);
        }
        String accepted = Passwords.accepted(policy, password);
        if (token.isEmpty() || token.length() > MAX_TOKEN_LENGTH) {
            throw new IdentityException(Code.LINK_INVALID);
        }
        String tokenHash = LinkToken.hashOf(token);
        Instant now = clock.instant();
        // Argon2 only for a live link: junk or expired tokens must not cost CPU and memory.
        if (!accounts.isLinkLive(tokenHash, now)) {
            throw new IdentityException(Code.LINK_INVALID);
        }
        String hash = hasher.hash(accepted);
        tx.executeWithoutResult(status -> {
            ConsumedLink link = accounts.consumeLink(tokenHash, now)
                    .orElseThrow(() -> new IdentityException(Code.LINK_INVALID));
            Account account =
                    accounts.lockById(link.user()).orElseThrow(() -> new IdentityException(Code.LINK_INVALID));
            if (account.status() == Account.Status.DEACTIVATED) {
                throw new IdentityException(Code.LINK_INVALID);
            }
            accounts.setPassword(account.id(), hash, now);
            accounts.voidLinks(account.id(), now);
            accounts.endSessions(account.id());
            Kind kind = link.purpose() == LinkPurpose.INVITE ? Kind.ACCOUNT_ACTIVATED : Kind.PASSWORD_RESET;
            log.record(kind, account.id(), null);
        });
    }
}
