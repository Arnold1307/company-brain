package dev.openbrain.identity.application;

import dev.openbrain.identity.UserId;
import dev.openbrain.identity.application.port.AuthEventLog;
import dev.openbrain.identity.application.port.AuthEventLog.Kind;
import dev.openbrain.identity.application.port.GitLabConnections;
import java.time.Clock;

/**
 * Deletes the stored PAT of an account: when the person removes it, and when the account is deactivated. Nothing to
 * delete is not an error.
 */
public class DisconnectGitLab {

    private final GitLabConnections connections;
    private final AuthEventLog log;
    private final Clock clock;

    public DisconnectGitLab(GitLabConnections connections, AuthEventLog log, Clock clock) {
        this.connections = connections;
        this.log = log;
        this.clock = clock;
    }

    public void disconnect(UserId user) {
        if (connections.remove(user, clock.instant())) {
            log.record(Kind.GITLAB_DISCONNECTED, user, null);
        }
    }
}
