package dev.openbrain.identity.application;

import dev.openbrain.identity.UserId;
import dev.openbrain.identity.application.port.AuthEventLog;
import dev.openbrain.identity.application.port.AuthEventLog.Kind;
import dev.openbrain.identity.application.port.GitLabConnections;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import org.springframework.transaction.support.TransactionOperations;

/** Deletes the PATs of people who have not signed in for {@link #INACTIVE_LIMIT}. Runs daily. */
public class PurgeInactivePats {

    public static final Duration INACTIVE_LIMIT = Duration.ofDays(90);

    private final GitLabConnections connections;
    private final AuthEventLog log;
    private final Clock clock;
    private final TransactionOperations tx;

    public PurgeInactivePats(GitLabConnections connections, AuthEventLog log, Clock clock, TransactionOperations tx) {
        this.connections = connections;
        this.log = log;
        this.clock = clock;
        this.tx = tx;
    }

    /** Returns how many PATs were deleted. */
    public int purge() {
        Instant now = clock.instant();
        return Objects.requireNonNull(tx.execute(status -> {
            List<UserId> purged = connections.removeUnusedSince(now.minus(INACTIVE_LIMIT), now);
            purged.forEach(user -> log.record(Kind.PAT_PURGED, user, null));
            return purged.size();
        }));
    }
}
