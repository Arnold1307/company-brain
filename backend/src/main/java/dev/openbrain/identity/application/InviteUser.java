package dev.openbrain.identity.application;

import dev.openbrain.identity.CurrentUser;
import dev.openbrain.identity.Role;
import dev.openbrain.identity.UserId;
import dev.openbrain.identity.application.IdentityException.Code;
import dev.openbrain.identity.application.port.AccountRepository;
import dev.openbrain.identity.application.port.AccountRepository.LinkPurpose;
import dev.openbrain.identity.application.port.AuthEventLog;
import dev.openbrain.identity.application.port.AuthEventLog.Kind;
import dev.openbrain.identity.domain.Account;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.springframework.transaction.support.TransactionOperations;

/** Creates an account by email address and returns its one-time link. There is no open registration. */
public class InviteUser {

    private static final int MAX_NAME_LENGTH = 200;

    private final AccountRepository accounts;
    private final AuthEventLog log;
    private final OneTimeLinks links;
    private final Clock clock;
    private final TransactionOperations tx;

    public InviteUser(
            AccountRepository accounts, AuthEventLog log, String publicUrl, Clock clock, TransactionOperations tx) {
        this.accounts = accounts;
        this.log = log;
        this.links = new OneTimeLinks(accounts, publicUrl);
        this.clock = clock;
        this.tx = tx;
    }

    /** {@code by} is the inviting administrator, or null for the operator on the command line (--create-admin). */
    public Invitation invite(@Nullable CurrentUser by, String email, String name, Role role) {
        if (by != null) {
            Admins.require(by);
        }
        String normalized = Account.normalizeEmail(email);
        if (!Account.isValidEmail(normalized)) {
            throw new IdentityException(Code.EMAIL_INVALID);
        }
        String cleanName = name.strip();
        if (cleanName.isEmpty() || cleanName.length() > MAX_NAME_LENGTH) {
            throw new IdentityException(Code.NAME_INVALID);
        }
        Instant now = clock.instant();
        @Nullable UserId actor = by == null ? null : by.id();
        return Objects.requireNonNull(tx.execute(status -> {
            UserId id = accounts.insertInvited(normalized, cleanName, role, now)
                    .orElseThrow(() -> new IdentityException(Code.EMAIL_TAKEN));
            String link = links.issue(id, LinkPurpose.INVITE, now);
            log.record(Kind.USER_INVITED, id, actor);
            return new Invitation(new UserView(id, normalized, cleanName, role, Account.Status.INVITED), link);
        }));
    }
}
