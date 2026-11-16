package dev.openbrain.mcpclient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.openbrain.PostgresTestBase;
import dev.openbrain.identity.UserId;
import dev.openbrain.mcpclient.application.McpTokenService;
import dev.openbrain.mcpclient.domain.McpTokenRules;
import java.util.Objects;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/** Personal MCP tokens are sealed in PostgreSQL and isolated per Konto. */
class McpTokenIT extends PostgresTestBase {
    @Autowired McpTokenService tokens;
    @Autowired JdbcTemplate jdbc;
    private UserId owner;
    private UserId other;

    @BeforeEach void setUp() {
        jdbc.update("delete from mcp_user_token");
        jdbc.update("delete from app_user");
        owner = user("owner@example.test");
        other = user("other@example.test");
    }

    @Test void tokenIsEncryptedAtRestAndDecryptedOnlyForOwner() {
        String secret = "mcp-super-secret-value-42";
        long id = tokens.save(owner, "Jira MCP", "https://mcp.example.test/sse", "https://jira.example.test", secret);

        String rawColumn = jdbc.queryForObject(
                "select auth_token_enc from mcp_user_token where id = ?", String.class, id);
        assertThat(rawColumn).startsWith("v1:").doesNotContain(secret);

        assertThat(tokens.listOwn(owner)).singleElement().satisfies(view -> {
            assertThat(view.id()).isEqualTo(id);
            assertThat(view.name()).isEqualTo("Jira MCP");
            assertThat(view.mcpUrl()).isEqualTo("https://mcp.example.test/sse");
            assertThat(view.website()).isEqualTo("https://jira.example.test");
            assertThat(view.toString()).doesNotContain(secret);
        });

        assertThat(tokens.resolveForConnection(id, owner)).hasValueSatisfying(stored ->
                assertThat(stored.plainToken()).isEqualTo(secret));
        assertThat(tokens.resolveByName(owner, "Jira MCP")).hasValueSatisfying(stored ->
                assertThat(stored.plainToken()).isEqualTo(secret));
    }

    @Test void upsertBySameNameUpdatesTokenAndOtherUserSeesNothing() {
        long first = tokens.save(owner, "Confluence", "https://mcp1.example.test/mcp", null, "tok-1");
        long second = tokens.save(owner, "Confluence", "https://mcp2.example.test/mcp", null, "tok-2");
        assertThat(second).isEqualTo(first);

        assertThat(tokens.resolveForConnection(first, owner)).hasValueSatisfying(stored -> {
            assertThat(stored.mcpUrl()).isEqualTo("https://mcp2.example.test/mcp");
            assertThat(stored.plainToken()).isEqualTo("tok-2");
        });

        assertThat(tokens.listOwn(other)).isEmpty();
        assertThat(tokens.get(first, other)).isEmpty();
        assertThat(tokens.resolveForConnection(first, other)).isEmpty();
        assertThat(tokens.delete(first, other)).isFalse();
        assertThat(tokens.delete(first, owner)).isTrue();
        assertThat(tokens.listOwn(owner)).isEmpty();
    }

    @Test void ssrfUrlsAreRefused() {
        assertThatThrownBy(() -> tokens.save(owner, "Lokal", "http://127.0.0.1:9000/mcp", null, "tok"))
                .isInstanceOf(McpTokenRules.InvalidMcpToken.class);
    }

    private UserId user(String email) {
        Long id = jdbc.queryForObject("""
                insert into app_user(email, name, role, status, created_at, updated_at)
                values (?, ?, 'USER', 'ACTIVE', now(), now()) returning id
                """, Long.class, email, email.substring(0, email.indexOf('@')));
        return new UserId(Objects.requireNonNull(id));
    }
}
