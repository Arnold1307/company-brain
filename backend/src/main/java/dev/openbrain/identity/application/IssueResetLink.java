package dev.openbrain.identity.application;

import dev.openbrain.identity.CurrentUser;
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
import org.springframework.transaction.support.TransactionOperations;

/** An administrator creates a new one-time link for a forgotten password. Earlier open links of the account die. */
public class IssueResetLink {

    private final AccountRepository accounts;
    private final AuthEventLog log;
    private final OneTimeLinks links;
    private final Clock clock;
    private final TransactionOperations tx;

    public IssueResetLink(
            AccountRepository accounts, AuthEventLog log, String publicUrl, Clock clock, TransactionOperations tx) {
        this.accounts = accounts;
        this.log = log;
        this.links = new OneTimeLinks(accounts, publicUrl);
        this.clock = clock;
        this.tx = tx;
    }

    public String issue(CurrentUser by, UserId target) {
        Admins.require(by);
        Instant now = clock.instant();
        return Objects.requireNonNull(tx.execute(status -> {
            Account account = accounts.lockById(target).orElseThrow(() -> new IdentityException(Code.USER_NOT_FOUND));
            if (account.status() == Account.Status.DEACTIVATED) {
                throw new IdentityException(Code.ACCOUNT_DEACTIVATED);
            }
            String link = links.issue(target, LinkPurpose.RESET, now);
            log.record(Kind.RESET_LINK_ISSUED, target, by.id());
            return link;
        }));
    }
}
