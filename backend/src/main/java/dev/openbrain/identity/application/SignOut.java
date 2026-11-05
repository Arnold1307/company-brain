package dev.openbrain.identity.application;

import dev.openbrain.identity.UserId;
import dev.openbrain.identity.application.port.AuthEventLog;
import dev.openbrain.identity.application.port.AuthEventLog.Kind;

/** Records the end of a session; the web adapter discards the session itself. */
public class SignOut {

    private final AuthEventLog log;

    public SignOut(AuthEventLog log) {
        this.log = log;
    }

    public void signOut(UserId user) {
        log.record(Kind.SIGN_OUT, user, null);
    }
}
