package dev.openbrain.identity.application;

import dev.openbrain.identity.CurrentUser;
import dev.openbrain.identity.UserId;
import dev.openbrain.identity.application.port.AccountRepository;
import dev.openbrain.identity.application.port.PersonalMcpTokenRepository;
import dev.openbrain.identity.application.port.PersonalMcpTokenRepository.Metadata;
import dev.openbrain.identity.domain.Account;
import dev.openbrain.identity.domain.LinkToken;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.springframework.transaction.annotation.Transactional;

public class PersonalMcpTokens {
    private static final Duration LIFETIME = Duration.ofDays(30);
    private final PersonalMcpTokenRepository tokens;
    private final AccountRepository accounts;
    private final Clock clock;

    public record Issued(Metadata metadata, String token) {
        @Override public String toString() { return "Issued[token=***]"; }
    }

    public PersonalMcpTokens(PersonalMcpTokenRepository tokens, AccountRepository accounts, Clock clock) {
        this.tokens = tokens;
        this.accounts = accounts;
        this.clock = clock;
    }

    @Transactional
    public Issued issue(UserId user, String name) {
        if (name == null || name.isBlank() || name.strip().length() > 100) {
            throw new IllegalArgumentException("Token name must contain 1 to 100 characters");
        }
        var account = accounts.lockById(user).orElseThrow(() -> new IdentityException(IdentityException.Code.UNAUTHENTICATED));
        if (account.status() != Account.Status.ACTIVE) throw new IdentityException(IdentityException.Code.UNAUTHENTICATED);
        var now = clock.instant();
        var secret = LinkToken.generate();
        return new Issued(tokens.insert(user, secret.hash(), name.strip(), now, now.plus(LIFETIME)), secret.value());
    }

    public List<Metadata> list(UserId user) {
        return tokens.list(user);
    }

    public boolean revoke(UserId user, long id) {
        return tokens.revoke(user, id, clock.instant());
    }

    public Optional<CurrentUser> authenticate(String value) {
        if (value == null || !value.matches("[A-Za-z0-9_-]{43}")) return Optional.empty();
        return tokens.activeOwner(LinkToken.hashOf(value), clock.instant())
                .flatMap(accounts::findById)
                .filter(account -> account.status() == Account.Status.ACTIVE)
                .map(Account::asCurrentUser);
    }
}
