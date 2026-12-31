package dev.openbrain.identity.application.port;

import dev.openbrain.identity.Role;
import dev.openbrain.identity.UserId;
import dev.openbrain.identity.application.UserView;
import dev.openbrain.identity.domain.Account;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

/** Accounts, their one-time links and their sessions. Emails are passed in normalized form. */
public interface AccountRepository {

    enum LinkPurpose {
        INVITE,
        RESET
    }

    record ConsumedLink(UserId user, LinkPurpose purpose) {}

    Optional<Account> findByEmail(String email);

    Optional<Account> findById(UserId id);

    /** Reads the account and locks its row until the transaction ends. */
    Optional<Account> lockById(UserId id);

    /** Locks the rows of all active administrators and returns their ids. */
    List<UserId> lockActiveAdmins();

    /** Whether at least one active administrator exists. */
    default boolean hasActiveAdmin() {
        return !lockActiveAdmins().isEmpty();
    }

    /** Creates an invited account, or returns empty when the email is taken. */
    Optional<UserId> insertInvited(String email, String name, Role role, Instant now);

    void saveSignInState(UserId id, int failedAttempts, @Nullable Instant lockedUntil);

    /** Stores a new password hash, activates the account and clears the sign-in protection. */
    void setPassword(UserId id, String passwordHash, Instant now);

    void setStatus(UserId id, Account.Status status, Instant now);

    /** Assigns the GitLab username used when the GitLab email differs; null removes it. */
    void setGitLabUsername(UserId id, @Nullable String username, Instant now);

    List<UserView> page(int offset, int limit);

    long count();

    void insertLink(UserId user, String tokenHash, LinkPurpose purpose, Instant expiresAt, Instant now);

    /** Whether the link exists, is unused and has not expired. Does not use it up. */
    boolean isLinkLive(String tokenHash, Instant now);

    /** Marks the link used if it exists, is unused and has not expired. Atomic: a link works exactly once. */
    Optional<ConsumedLink> consumeLink(String tokenHash, Instant now);

    /** Marks every open link of the account used. */
    void voidLinks(UserId user, Instant now);

    void endSessions(UserId user);

    void endSessionsExcept(UserId user, String keptSessionId);
}
