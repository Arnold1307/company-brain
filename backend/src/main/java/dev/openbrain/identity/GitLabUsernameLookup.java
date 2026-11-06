package dev.openbrain.identity;

import dev.openbrain.identity.application.port.GitLabConnections;
import java.util.Optional;
import org.springframework.stereotype.Service;

/** Looks up the authenticated account's assigned or currently connected GitLab username. */
@Service
public class GitLabUsernameLookup {
    private final GitLabConnections connections;

    public GitLabUsernameLookup(GitLabConnections connections) {
        this.connections = connections;
    }

    public Optional<String> username(UserId user) {
        Optional<String> assigned = connections.assignedUsername(user);
        if (assigned.isPresent()) return assigned;
        return connections.find(user).map(GitLabConnections.Connection::username);
    }
}
