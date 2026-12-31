package dev.openbrain.identity.adapter.out;

import dev.openbrain.identity.UserId;
import dev.openbrain.identity.application.port.PersonalMcpTokenRepository;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class PersonalMcpTokenJdbcRepository implements PersonalMcpTokenRepository {
    private final JdbcClient jdbc;

    PersonalMcpTokenJdbcRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Metadata insert(UserId user, String hash, String name, Instant createdAt, Instant expiresAt) {
        long id = jdbc.sql("""
                insert into personal_mcp_token (user_id, token_hash, name, created_at, expires_at)
                values (?, ?, ?, ?, ?) returning id
                """).params(user.value(), hash, name, Timestamp.from(createdAt), Timestamp.from(expiresAt))
                .query(Long.class).single();
        return new Metadata(id, name, createdAt, expiresAt, null);
    }

    @Override
    public List<Metadata> list(UserId user) {
        return jdbc.sql("""
                select id, name, created_at, expires_at, revoked_at from personal_mcp_token
                where user_id = ? order by id desc
                """).param(user.value()).query((rs, row) -> new Metadata(
                        rs.getLong("id"), rs.getString("name"), rs.getTimestamp("created_at").toInstant(),
                        rs.getTimestamp("expires_at").toInstant(),
                        rs.getTimestamp("revoked_at") == null ? null : rs.getTimestamp("revoked_at").toInstant()))
                .list();
    }

    @Override
    public boolean revoke(UserId user, long id, Instant now) {
        return jdbc.sql("update personal_mcp_token set revoked_at = ? where user_id = ? and id = ? and revoked_at is null")
                .params(Timestamp.from(now), user.value(), id).update() == 1;
    }

    @Override
    public void revokeAll(UserId user, Instant now) {
        jdbc.sql("update personal_mcp_token set revoked_at = ? where user_id = ? and revoked_at is null")
                .params(Timestamp.from(now), user.value()).update();
    }

    @Override
    public Optional<UserId> activeOwner(String hash, Instant now) {
        return jdbc.sql("""
                select user_id from personal_mcp_token
                where token_hash = ? and revoked_at is null and expires_at > ?
                """).params(hash, Timestamp.from(now)).query((rs, row) -> new UserId(rs.getLong("user_id")))
                .optional();
    }
}
