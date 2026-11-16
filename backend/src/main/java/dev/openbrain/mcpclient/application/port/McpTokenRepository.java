package dev.openbrain.mcpclient.application.port;

import dev.openbrain.identity.UserId;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

public interface McpTokenRepository {
    record TokenView(long id, String name, String mcpUrl, @Nullable String website, Instant updatedAt) {}

    record StoredToken(long id, UserId owner, String name, String mcpUrl, @Nullable String website, String plainToken,
            Instant updatedAt) {}

    long upsert(UserId owner, String name, String mcpUrl, @Nullable String website, String plainToken);

    List<TokenView> listOwn(UserId owner);

    Optional<StoredToken> find(long id, UserId owner);

    Optional<StoredToken> findByName(UserId owner, String name);

    boolean delete(long id, UserId owner);
}
