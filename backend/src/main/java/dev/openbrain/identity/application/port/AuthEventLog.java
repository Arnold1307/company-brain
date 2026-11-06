package dev.openbrain.identity.application.port;

import dev.openbrain.identity.UserId;
import org.jspecify.annotations.Nullable;

/** The audit trail in {@code auth_event}: what happened to which account, by whom, when. Never secrets or inputs. */
public interface AuthEventLog {

    enum Kind {
        SIGN_IN_SUCCEEDED,
        SIGN_IN_FAILED,
        ACCOUNT_LOCKED,
        SIGN_IN_THROTTLED,
        SIGN_OUT,
        USER_INVITED,
        ACCOUNT_ACTIVATED,
        PASSWORD_CHANGED,
        PASSWORD_CHANGE_FAILED,
        RESET_LINK_ISSUED,
        PASSWORD_RESET,
        USER_DEACTIVATED,
        USER_REACTIVATED,
        GITLAB_CONNECTED,
        GITLAB_DISCONNECTED,
        PAT_PURGED,
        GITLAB_USERNAME_ASSIGNED
    }

    /** {@code user} is the account concerned (null if unknown), {@code actor} who acted (null: the person itself). */
    void record(Kind kind, @Nullable UserId user, @Nullable UserId actor);
}
