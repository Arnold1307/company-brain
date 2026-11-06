package dev.openbrain.identity.adapter.out;

import dev.openbrain.identity.UserId;
import dev.openbrain.identity.application.port.GitLabConnections;
import dev.openbrain.platform.EncryptedToken;
import java.sql.Array;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * {@code gitlab_connection}: the PAT only as AES-GCM cipher text with nonce and key id. Removing a PAT clears every
 * GitLab column and keeps the row. A GitLab account can be stored for one account only (partial unique index).
 */
@Repository
class GitLabConnectionJdbcRepository implements GitLabConnections {

    private static final String CLEARED = """
            gitlab_user_id = null, gitlab_username = null, gitlab_name = null, pat_cipher = null, pat_nonce = null,
            key_id = null, scopes = null, expires_at = null, can_propose = null, connected_at = null,
            admitted_by_username = null
            """;

    private final JdbcClient jdbc;

    GitLabConnectionJdbcRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Connection> find(UserId user) {
        return jdbc.sql("""
                        select gitlab_user_id, gitlab_username, gitlab_name, pat_cipher, pat_nonce, key_id, scopes,
                               expires_at, can_propose, connected_at, admitted_by_username
                          from gitlab_connection
                         where user_id = ? and pat_cipher is not null
                        """)
                .param(user.value())
                .query(GitLabConnectionJdbcRepository::connection)
                .optional();
    }

    @Override
    public boolean save(UserId user, Connection c, Instant now) {
        try {
            jdbc.sql("""
                            insert into gitlab_connection (user_id, gitlab_user_id, gitlab_username, gitlab_name,
                                   pat_cipher, pat_nonce, key_id, scopes, expires_at, can_propose, connected_at,
                                   admitted_by_username, updated_at)
                            values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                            on conflict (user_id) do update set
                                   gitlab_user_id = excluded.gitlab_user_id,
                                   gitlab_username = excluded.gitlab_username,
                                   gitlab_name = excluded.gitlab_name,
                                   pat_cipher = excluded.pat_cipher,
                                   pat_nonce = excluded.pat_nonce,
                                   key_id = excluded.key_id,
                                   scopes = excluded.scopes,
                                   expires_at = excluded.expires_at,
                                   can_propose = excluded.can_propose,
                                   connected_at = excluded.connected_at,
                                   admitted_by_username = excluded.admitted_by_username,
                                   updated_at = excluded.updated_at
                            """)
                    .param(user.value())
                    .param(c.gitlabUserId())
                    .param(c.username())
                    .param(c.name())
                    .param(c.pat().cipherText())
                    .param(c.pat().nonce())
                    .param(c.pat().keyId())
                    .param(c.scopes() == null ? null : c.scopes().stream().sorted().toArray(String[]::new))
                    .param(c.expiresAt() == null ? null : Date.valueOf(c.expiresAt()))
                    .param(c.canPropose())
                    .param(Timestamp.from(c.connectedAt()))
                    .param(c.admittedByUsername())
                    .param(Timestamp.from(now))
                    .update();
            return true;
        } catch (DuplicateKeyException e) {
            return false;
        }
    }

    @Override
    public boolean remove(UserId user, Instant now) {
        return jdbc.sql("update gitlab_connection set " + CLEARED + ", updated_at = ? "
                        + "where user_id = ? and pat_cipher is not null")
                .params(Timestamp.from(now), user.value())
                .update() > 0;
    }

    @Override
    public boolean removeAdmittedByUsername(UserId user, Instant now) {
        return jdbc.sql("update gitlab_connection set " + CLEARED + ", updated_at = ? "
                        + "where user_id = ? and pat_cipher is not null and admitted_by_username")
                .params(Timestamp.from(now), user.value())
                .update() > 0;
    }

    @Override
    public List<UserId> removeUnusedSince(Instant cutoff, Instant now) {
        return jdbc.sql("update gitlab_connection c set " + CLEARED + ", updated_at = ? "
                        + """
                        where c.pat_cipher is not null
                          and c.connected_at < ?
                          and not exists (select 1 from auth_event e
                                           where e.user_id = c.user_id
                                             and e.kind = 'SIGN_IN_SUCCEEDED'
                                             and e.occurred_at >= ?)
                        returning c.user_id
                        """)
                .params(Timestamp.from(now), Timestamp.from(cutoff), Timestamp.from(cutoff))
                .query((rs, n) -> new UserId(rs.getLong("user_id")))
                .list();
    }

    @Override
    public Optional<String> assignedUsername(UserId user) {
        return jdbc.sql("select gitlab_username from app_user where id = ? and gitlab_username is not null for update")
                .param(user.value())
                .query(String.class)
                .optional();
    }

    private static Connection connection(ResultSet rs, int row) throws SQLException {
        Date expiresAt = rs.getDate("expires_at");
        return new Connection(
                rs.getLong("gitlab_user_id"),
                Objects.requireNonNull(rs.getString("gitlab_username")),
                Objects.requireNonNull(rs.getString("gitlab_name")),
                new EncryptedToken(
                        Objects.requireNonNull(rs.getString("key_id")),
                        Objects.requireNonNull(rs.getBytes("pat_nonce")),
                        Objects.requireNonNull(rs.getBytes("pat_cipher"))),
                scopes(rs.getArray("scopes")),
                expiresAt == null ? null : expiresAt.toLocalDate(),
                rs.getBoolean("can_propose"),
                Objects.requireNonNull(rs.getTimestamp("connected_at")).toInstant(),
                rs.getBoolean("admitted_by_username"));
    }

    private static @Nullable Set<String> scopes(@Nullable Array array) throws SQLException {
        if (array == null) {
            return null;
        }
        return Set.of((String[]) array.getArray());
    }
}
