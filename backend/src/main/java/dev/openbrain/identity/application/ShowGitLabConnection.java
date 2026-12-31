package dev.openbrain.identity.application;

import dev.openbrain.identity.UserId;
import dev.openbrain.identity.application.port.GitLabConnections;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;

/** The state of the GitLab connection of an account, without the PAT. Does not ask GitLab. */
public class ShowGitLabConnection {

    private final GitLabConnections connections;
    private final Clock clock;

    public ShowGitLabConnection(GitLabConnections connections, Clock clock) {
        this.connections = connections;
        this.clock = clock;
    }

    public GitLabConnectionView show(UserId user) {
        LocalDate today = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
        return connections.find(user)
                .map(c -> GitLabConnectionView.of(c, today))
                .orElseGet(GitLabConnectionView::notConnected);
    }
}
