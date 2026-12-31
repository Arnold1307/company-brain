package dev.openbrain.identity.application.port;

import dev.openbrain.identity.UserId;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

public interface PersonalMcpTokenRepository {
    record Metadata(long id, String name, Instant createdAt, Instant expiresAt, @Nullable Instant revokedAt) {}

    Metadata insert(UserId user, String hash, String name, Instant createdAt, Instant expiresAt);
    List<Metadata> list(UserId user);
    boolean revoke(UserId user, long id, Instant now);
    void revokeAll(UserId user, Instant now);
    Optional<UserId> activeOwner(String hash, Instant now);
}
