package dev.openbrain.identity.application;

import dev.openbrain.identity.CurrentUser;
import dev.openbrain.identity.UserId;
import dev.openbrain.identity.application.IdentityException.Code;
import dev.openbrain.identity.application.port.AccountRepository;
import dev.openbrain.identity.application.port.AuthEventLog;
import dev.openbrain.identity.application.port.AuthEventLog.Kind;
import dev.openbrain.identity.domain.Account;
import dev.openbrain.identity.domain.PatRules;
import java.time.Clock;
import org.jspecify.annotations.Nullable;

/**
 * An administrator assigns the GitLab username of an account whose GitLab email differs from the account email. An
 * empty username removes the assignment. It changes only which GitLab account may be connected, never what is visible.
 */
public class AssignGitLabUsername {

    private final AccountRepository accounts;
    private final AuthEventLog log;
    private final Clock clock;

    public AssignGitLabUsername(AccountRepository accounts, AuthEventLog log, Clock clock) {
        this.accounts = accounts;
        this.log = log;
        this.clock = clock;
    }

    public UserView assign(CurrentUser by, UserId target, String username) {
        Admins.require(by);
        String trimmed = username.trim();
        if (!trimmed.isEmpty() && !PatRules.isValidUsername(trimmed)) {
            throw new IdentityException(Code.GITLAB_USERNAME_INVALID);
        }
        Account account = accounts.findById(target).orElseThrow(() -> new IdentityException(Code.USER_NOT_FOUND));
        @Nullable String value = trimmed.isEmpty() ? null : trimmed;
        accounts.setGitLabUsername(target, value, clock.instant());
        log.record(Kind.GITLAB_USERNAME_ASSIGNED, target, by.id());
        return UserView.of(account);
    }
}
