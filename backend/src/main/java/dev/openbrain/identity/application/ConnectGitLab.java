package dev.openbrain.identity.application;

import dev.openbrain.identity.CurrentUser;
import dev.openbrain.identity.application.IdentityException.Code;
import dev.openbrain.identity.application.port.AuthEventLog;
import dev.openbrain.identity.application.port.AuthEventLog.Kind;
import dev.openbrain.identity.application.port.GitLabConnections;
import dev.openbrain.identity.application.port.GitLabConnections.Connection;
import dev.openbrain.identity.application.port.PatGateway;
import dev.openbrain.identity.application.port.PatGateway.GitLabAccount;
import dev.openbrain.identity.application.port.PatGateway.GitLabCallFailed;
import dev.openbrain.identity.application.port.PatGateway.TokenInfo;
import dev.openbrain.identity.domain.PatRules;
import dev.openbrain.platform.TokenCipher;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.springframework.transaction.support.TransactionOperations;

/**
 * Checks a personal access token (PAT) at GitLab right away and stores it encrypted. The GitLab account must be the
 * person's own (email or a username assigned by an administrator) and may belong to no other account. Expiry and
 * scopes come from GitLab; if GitLab does not tell them, they stay unknown. A refused PAT leaves an existing
 * connection as it was. The PAT never appears in the result, an exception or the audit trail.
 */
public class ConnectGitLab {

    private final PatGateway gitlab;
    private final GitLabConnections connections;
    private final TokenCipher cipher;
    private final AuthEventLog log;
    private final Clock clock;
    private final TransactionOperations tx;

    public ConnectGitLab(
            PatGateway gitlab,
            GitLabConnections connections,
            TokenCipher cipher,
            AuthEventLog log,
            Clock clock,
            TransactionOperations tx) {
        this.gitlab = gitlab;
        this.connections = connections;
        this.cipher = cipher;
        this.log = log;
        this.clock = clock;
        this.tx = tx;
    }

    public GitLabConnectionView connect(CurrentUser user, String pat) {
        if (!PatRules.isWellFormed(pat)) {
            throw new IdentityException(Code.PAT_INVALID);
        }
        GitLabAccount account = ask(() -> gitlab.account(pat));
        Optional<TokenInfo> info = ask(() -> gitlab.tokenInfo(pat));
        Instant now = clock.instant();
        LocalDate today = LocalDate.ofInstant(now, ZoneOffset.UTC);
        @Nullable Set<String> scopes = info.map(TokenInfo::scopes).orElse(null);
        @Nullable LocalDate expiresAt = info.map(TokenInfo::expiresAt).orElse(null);
        if (info.isPresent() && !info.get().active()) {
            throw new IdentityException(Code.PAT_INVALID);
        }
        if (PatRules.isExpired(expiresAt, today)) {
            throw new IdentityException(Code.PAT_EXPIRED);
        }
        if (!PatRules.canRead(scopes)) {
            throw new IdentityException(Code.SCOPE_MISSING);
        }
        String assigned = connections.assignedUsername(user.id()).orElse(null);
        boolean byEmail = PatRules.emailMatches(user.email(), account.email());
        if (!byEmail && !PatRules.usernameMatches(assigned, account.username())) {
            throw new IdentityException(Code.EMAIL_MISMATCH);
        }
        Connection connection = new Connection(
                account.id(),
                account.username(),
                account.name(),
                cipher.encrypt(pat),
                scopes,
                expiresAt,
                PatRules.canPropose(scopes),
                now,
                !byEmail);
        Objects.requireNonNull(tx.execute(status -> {
            // checked again under the account lock: an administrator may have changed the username meanwhile
            if (!byEmail && !PatRules.usernameMatches(
                    connections.assignedUsername(user.id()).orElse(null), account.username())) {
                throw new IdentityException(Code.EMAIL_MISMATCH);
            }
            if (!connections.save(user.id(), connection, now)) {
                throw new IdentityException(Code.GITLAB_ACCOUNT_TAKEN);
            }
            log.record(Kind.GITLAB_CONNECTED, user.id(), null);
            return Boolean.TRUE;
        }));
        return GitLabConnectionView.of(connection, today);
    }

    private static <T> T ask(GitLabCall<T> call) {
        try {
            return call.run();
        } catch (GitLabCallFailed e) {
            throw new IdentityException(switch (e.failure()) {
                case INVALID -> Code.PAT_INVALID;
                case EXPIRED -> Code.PAT_EXPIRED;
                case FORBIDDEN -> Code.SCOPE_MISSING;
                case UNAVAILABLE -> Code.GITLAB_UNAVAILABLE;
            });
        }
    }

    @FunctionalInterface
    private interface GitLabCall<T> {
        T run();
    }
}
