package dev.openbrain.mcpclient.application;

import dev.openbrain.identity.UserId;
import dev.openbrain.mcpclient.application.port.McpTokenRepository;
import dev.openbrain.mcpclient.application.port.McpTokenRepository.StoredToken;
import dev.openbrain.mcpclient.application.port.McpTokenRepository.TokenView;
import dev.openbrain.mcpclient.domain.McpTokenRules;
import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

/**
 * Manages personal MCP tokens of one Konto. Tokens are sealed with {@code TokenCipher} in the repository adapter and
 * never exposed in list responses, logs, or error messages.
 */
@Service
public class McpTokenService {
    private final McpTokenRepository tokens;

    public McpTokenService(McpTokenRepository tokens) {
        this.tokens = tokens;
    }

    public long save(UserId owner, @Nullable String name, @Nullable String mcpUrl, @Nullable String website,
            @Nullable String authToken) {
        return tokens.upsert(
                owner,
                McpTokenRules.requireName(name),
                McpTokenRules.requireMcpUrl(mcpUrl),
                McpTokenRules.optionalWebsite(website),
                McpTokenRules.requireToken(authToken));
    }

    public List<TokenView> listOwn(UserId owner) {
        return tokens.listOwn(owner);
    }

    public Optional<TokenView> get(long id, UserId owner) {
        return tokens.find(id, owner)
                .map(s -> new TokenView(s.id(), s.name(), s.mcpUrl(), s.website(), s.updatedAt()));
    }

    /** Internal lookup for connecting to an external MCP server on behalf of {@code owner}. */
    public Optional<StoredToken> resolveForConnection(long id, UserId owner) {
        return tokens.find(id, owner);
    }

    public Optional<StoredToken> resolveByName(UserId owner, String name) {
        return tokens.findByName(owner, McpTokenRules.requireName(name));
    }

    public boolean delete(long id, UserId owner) {
        return tokens.delete(id, owner);
    }
}
