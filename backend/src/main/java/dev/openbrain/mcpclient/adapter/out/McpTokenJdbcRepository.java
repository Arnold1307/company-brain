package dev.openbrain.mcpclient.adapter.out;

import dev.openbrain.identity.UserId;
import dev.openbrain.mcpclient.application.port.McpTokenRepository;
import dev.openbrain.platform.EncryptedToken;
import dev.openbrain.platform.TokenCipher;
import dev.openbrain.settings.EncryptionKeyProvider;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Base64;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * JDBC repository for {@code mcp_user_token}. Seals {@code auth_token_enc} with {@link TokenCipher} using the
 * {@code v1:<keyId>:<base64-nonce>:<base64-ciphertext>} format before writing to PostgreSQL.
 */
@Repository
class McpTokenJdbcRepository implements McpTokenRepository {
    private static final String FORMAT_PREFIX = "v1:";

    private final JdbcClient jdbc;
    private final TokenCipher cipher;

    @Autowired
    McpTokenJdbcRepository(JdbcClient jdbc, EncryptionKeyProvider keys) {
        this(jdbc, keys.cipher());
    }

    McpTokenJdbcRepository(JdbcClient jdbc, TokenCipher cipher) {
        this.jdbc = jdbc;
        this.cipher = cipher;
    }

    @Override
    public long upsert(UserId owner, String name, String mcpUrl, @Nullable String website, String plainToken) {
        String sealed = encode(cipher.encrypt(plainToken));
        return jdbc.sql("""
                        insert into mcp_user_token (owner_id, name, mcp_url, website, auth_token_enc, created_at, updated_at)
                        values (:owner, :name, :url, :website, :enc, now(), now())
                        on conflict (owner_id, name) do update set
                            mcp_url = excluded.mcp_url,
                            website = excluded.website,
                            auth_token_enc = excluded.auth_token_enc,
                            updated_at = now()
                        returning id
                        """)
                .param("owner", owner.value())
                .param("name", name)
                .param("url", mcpUrl)
                .param("website", website)
                .param("enc", sealed)
                .query(Long.class)
                .single();
    }

    @Override
    public List<TokenView> listOwn(UserId owner) {
        return jdbc.sql("""
                        select id, name, mcp_url, website, updated_at
                        from mcp_user_token where owner_id = :owner order by name
                        """)
                .param("owner", owner.value())
                .query((rs, row) -> new TokenView(
                        rs.getLong("id"),
                        Objects.requireNonNull(rs.getString("name")),
                        Objects.requireNonNull(rs.getString("mcp_url")),
                        rs.getString("website"),
                        rs.getTimestamp("updated_at").toInstant()))
                .list();
    }

    @Override
    public Optional<StoredToken> find(long id, UserId owner) {
        return jdbc.sql("""
                        select id, owner_id, name, mcp_url, website, auth_token_enc, updated_at
                        from mcp_user_token where id = :id and owner_id = :owner
                        """)
                .param("id", id)
                .param("owner", owner.value())
                .query(this::mapStored)
                .optional();
    }

    @Override
    public Optional<StoredToken> findByName(UserId owner, String name) {
        return jdbc.sql("""
                        select id, owner_id, name, mcp_url, website, auth_token_enc, updated_at
                        from mcp_user_token where owner_id = :owner and name = :name
                        """)
                .param("owner", owner.value())
                .param("name", name)
                .query(this::mapStored)
                .optional();
    }

    @Override
    public boolean delete(long id, UserId owner) {
        return jdbc.sql("delete from mcp_user_token where id = :id and owner_id = :owner")
                .param("id", id)
                .param("owner", owner.value())
                .update() > 0;
    }

    private StoredToken mapStored(ResultSet rs, int row) throws SQLException {
        String enc = Objects.requireNonNull(rs.getString("auth_token_enc"));
        return new StoredToken(
                rs.getLong("id"),
                new UserId(rs.getLong("owner_id")),
                Objects.requireNonNull(rs.getString("name")),
                Objects.requireNonNull(rs.getString("mcp_url")),
                rs.getString("website"),
                cipher.decrypt(decode(enc)),
                rs.getTimestamp("updated_at").toInstant());
    }

    private static String encode(EncryptedToken token) {
        Base64.Encoder b64 = Base64.getEncoder();
        return FORMAT_PREFIX
                + token.keyId()
                + ":"
                + b64.encodeToString(token.nonce())
                + ":"
                + b64.encodeToString(token.cipherText());
    }

    private static EncryptedToken decode(String encoded) {
        if (!encoded.startsWith(FORMAT_PREFIX)) {
            throw new IllegalStateException("Unsupported encrypted MCP token format");
        }
        String rest = encoded.substring(FORMAT_PREFIX.length());
        int firstColon = rest.indexOf(':');
        int secondColon = firstColon < 0 ? -1 : rest.indexOf(':', firstColon + 1);
        if (firstColon <= 0 || secondColon <= firstColon + 1 || secondColon >= rest.length() - 1) {
            throw new IllegalStateException("Malformed encrypted MCP token payload");
        }
        Base64.Decoder b64 = Base64.getDecoder();
        String keyId = rest.substring(0, firstColon);
        byte[] nonce = b64.decode(rest.substring(firstColon + 1, secondColon));
        byte[] cipherText = b64.decode(rest.substring(secondColon + 1));
        return new EncryptedToken(keyId, nonce, cipherText);
    }
}
