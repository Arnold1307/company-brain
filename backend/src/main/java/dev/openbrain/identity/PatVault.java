package dev.openbrain.identity;

import dev.openbrain.identity.application.port.GitLabConnections;
import dev.openbrain.identity.application.port.GitLabConnections.Connection;
import dev.openbrain.identity.domain.PatRules;
import dev.openbrain.platform.TokenCipher;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Optional;

/**
 * Hands out the stored PAT of an account and its GitLab identity. The plain PAT is for the identity module and for
 * proposals only (enforced by ArchitectureTest); it must go to GitLab as a header or through a credential helper,
 * never into a URL, a process argument, a log or a response.
 */
public final class PatVault {

    private final GitLabConnections connections;
    private final TokenCipher cipher;
    private final Clock clock;

    PatVault(GitLabConnections connections, TokenCipher cipher, Clock clock) {
        this.connections = connections;
        this.cipher = cipher;
        this.clock = clock;
    }

    /** The decrypted PAT. Throws {@link GitLabConnectionRequired} when there is none or it has expired. */
    public String patOf(UserId user) {
        Connection connection = connections.find(user).orElseThrow(GitLabConnectionRequired::new);
        if (PatRules.isExpired(connection.expiresAt(), LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC))) {
            throw new GitLabConnectionRequired();
        }
        return cipher.decrypt(connection.pat());
    }

    /** The connected GitLab account, also when its PAT has expired; empty when no PAT is stored. */
    public Optional<GitLabIdentity> identityOf(UserId user) {
        return connections.find(user).map(c -> new GitLabIdentity(c.gitlabUserId(), c.username(), c.name()));
    }
}
