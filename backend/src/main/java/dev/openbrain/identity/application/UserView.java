package dev.openbrain.identity.application;

import dev.openbrain.identity.Role;
import dev.openbrain.identity.UserId;
import dev.openbrain.identity.domain.Account;
import java.time.Instant;
import org.jspecify.annotations.Nullable;

/** An account as administrators see it: no hash, no lock details. */
public record UserView(
        UserId id,
        String email,
        String name,
        Role role,
        Account.Status status,
        @Nullable String gitlabUsername,
        @Nullable Instant lastLoginAt) {

    public UserView(UserId id, String email, String name, Role role, Account.Status status) {
        this(id, email, name, role, status, null, null);
    }

    public static UserView of(Account account) {
        return new UserView(
                account.id(),
                account.email(),
                account.name(),
                account.role(),
                account.status(),
                account.gitlabUsername(),
                null);
    }

    public static UserView of(Account account, @Nullable String gitlabUsername, @Nullable Instant lastLoginAt) {
        return new UserView(
                account.id(),
                account.email(),
                account.name(),
                account.role(),
                account.status(),
                gitlabUsername,
                lastLoginAt);
    }
}
