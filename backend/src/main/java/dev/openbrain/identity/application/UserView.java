package dev.openbrain.identity.application;

import dev.openbrain.identity.Role;
import dev.openbrain.identity.UserId;
import dev.openbrain.identity.domain.Account;

/** An account as administrators see it: no hash, no lock details. */
public record UserView(UserId id, String email, String name, Role role, Account.Status status) {

    static UserView of(Account account) {
        return new UserView(account.id(), account.email(), account.name(), account.role(), account.status());
    }
}
