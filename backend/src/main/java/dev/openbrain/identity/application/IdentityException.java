package dev.openbrain.identity.application;

/** A refused identity operation. The code goes to the client; it never says whether an email address exists. */
public final class IdentityException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public enum Code {
        SIGN_IN_FAILED,
        TOO_MANY_ATTEMPTS,
        LOCAL_LOGIN_DISABLED,
        UNAUTHENTICATED,
        NOT_ALLOWED,
        LINK_INVALID,
        PASSWORD_TOO_SHORT,
        PASSWORD_TOO_LONG,
        PASSWORD_TOO_COMMON,
        CURRENT_PASSWORD_WRONG,
        EMAIL_INVALID,
        NAME_INVALID,
        STATUS_INVALID,
        EMAIL_TAKEN,
        USER_NOT_FOUND,
        ACCOUNT_DEACTIVATED,
        LAST_ADMIN,
        PAT_INVALID,
        PAT_EXPIRED,
        SCOPE_MISSING,
        EMAIL_MISMATCH,
        GITLAB_ACCOUNT_TAKEN,
        GITLAB_UNAVAILABLE,
        GITLAB_CONNECTION_REQUIRED,
        GITLAB_USERNAME_INVALID
    }

    private final Code code;

    public IdentityException(Code code) {
        super(code.name(), null, false, false);
        this.code = code;
    }

    public Code code() {
        return code;
    }
}
