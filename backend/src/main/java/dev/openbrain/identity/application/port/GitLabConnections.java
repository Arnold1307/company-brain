package dev.openbrain.identity.application.port;

import dev.openbrain.identity.UserId;
import dev.openbrain.platform.EncryptedToken;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/** The stored GitLab connections ({@code gitlab_connection}). The PAT is only ever stored and read encrypted. */
public interface GitLabConnections {

    /** A stored connection. {@code scopes} and {@code expiresAt} are null when GitLab did not tell them. */
    record Connection(
            long gitlabUserId,
            String username,
            String name,
            EncryptedToken pat,
            @Nullable Set<String> scopes,
            @Nullable LocalDate expiresAt,
            boolean canPropose,
            Instant connectedAt,
            boolean admittedByUsername) {

        public Connection {
            scopes = scopes == null ? null : Set.copyOf(scopes);
        }

        @Override
        public String toString() {
            return "Connection[gitlabUserId=" + gitlabUserId + ", username=" + username + ", pat=***]";
        }
    }

    Optional<Connection> find(UserId user);

    /**
     * Stores the connection, replacing a previous one of the account. Returns false (and stores nothing) when the
     * GitLab account is connected to another account.
     */
    boolean save(UserId user, Connection connection, Instant now);

    /** Clears the PAT and every GitLab detail of the account. Returns whether there was a PAT. */
    boolean remove(UserId user, Instant now);

    /**
     * Clears the PAT if the connection was admitted through the assigned GitLab username (not the email). Returns
     * whether there was such a PAT.
     */
    boolean removeAdmittedByUsername(UserId user, Instant now);

    /**
     * Clears the PATs of accounts that neither signed in nor connected since {@code cutoff}. Returns those accounts.
     */
    List<UserId> removeUnusedSince(Instant cutoff, Instant now);

    /**
     * The GitLab username an administrator assigned to the account, if any. Inside a transaction the account row stays
     * locked, so an assignment cannot change in between.
     */
    Optional<String> assignedUsername(UserId user);
}
