package dev.openbrain.identity.adapter.out;

import dev.openbrain.identity.Role;
import dev.openbrain.identity.UserId;
import dev.openbrain.identity.application.UserView;
import dev.openbrain.identity.application.port.AccountRepository;
import dev.openbrain.identity.application.port.AuthEventLog;
import dev.openbrain.identity.domain.Account;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Accounts ({@code app_user}), one-time links ({@code user_token}), the audit trail ({@code auth_event}) and ending
 * sessions in the Spring Session tables. Sessions carry the account id as principal name.
 */
@Repository
class UserJdbcRepository implements AccountRepository, AuthEventLog {

    private static final String COLUMNS =
            "id, email, name, role, status, password_hash, failed_attempts, locked_until, gitlab_username";

    private final JdbcClient jdbc;
    private final Clock clock;

    UserJdbcRepository(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Override
    public Optional<Account> findByEmail(String email) {
        return jdbc.sql("select " + COLUMNS + " from app_user where email = ?")
                .param(email)
                .query(UserJdbcRepository::account)
                .optional();
    }

    @Override
    public Optional<Account> findById(UserId id) {
        return jdbc.sql("select " + COLUMNS + " from app_user where id = ?")
                .param(id.value())
                .query(UserJdbcRepository::account)
                .optional();
    }

    @Override
    public Optional<Account> lockById(UserId id) {
        return jdbc.sql("select " + COLUMNS + " from app_user where id = ? for update")
                .param(id.value())
                .query(UserJdbcRepository::account)
                .optional();
    }

    @Override
    public List<UserId> lockActiveAdmins() {
        jdbc.sql("select pg_advisory_xact_lock(7388701)").query((rs, n) -> 1).list();
        return jdbc.sql("select id from app_user where role = 'ADMIN' and status = 'ACTIVE' order by id for update")
                .query((rs, n) -> new UserId(rs.getLong("id")))
                .list();
    }

    @Override
    public boolean hasActiveAdmin() {
        return Boolean.TRUE.equals(
                jdbc.sql("select exists(select 1 from app_user where role = 'ADMIN' and status = 'ACTIVE')")
                        .query(Boolean.class)
                        .single());
    }

    @Override
    public Optional<UserId> insertInvited(String email, String name, Role role, Instant now) {
        return jdbc.sql("""
                        insert into app_user (email, name, role, status, created_at, updated_at)
                        values (?, ?, ?, 'INVITED', ?, ?)
                        on conflict (email) do nothing
                        returning id
                        """)
                .params(email, name, role.name(), ts(now), ts(now))
                .query((rs, n) -> new UserId(rs.getLong("id")))
                .optional();
    }

    @Override
    public void saveSignInState(UserId id, int failedAttempts, @Nullable Instant lockedUntil) {
        jdbc.sql("update app_user set failed_attempts = ?, locked_until = ? where id = ?")
                .param(failedAttempts)
                .param(lockedUntil == null ? null : ts(lockedUntil))
                .param(id.value())
                .update();
    }

    @Override
    public void setPassword(UserId id, String passwordHash, Instant now) {
        jdbc.sql("""
                        update app_user
                           set password_hash = ?, status = 'ACTIVE', failed_attempts = 0, locked_until = null,
                               password_changed_at = ?, updated_at = ?
                         where id = ?
                        """)
                .params(passwordHash, ts(now), ts(now), id.value())
                .update();
    }

    @Override
    public void setStatus(UserId id, Account.Status status, Instant now) {
        jdbc.sql("update app_user set status = ?, updated_at = ? where id = ?")
                .params(status.name(), ts(now), id.value())
                .update();
    }

    @Override
    public void setGitLabUsername(UserId id, @Nullable String username, Instant now) {
        jdbc.sql("update app_user set gitlab_username = ?, updated_at = ? where id = ?")
                .param(username)
                .param(ts(now))
                .param(id.value())
                .update();
    }

    @Override
    public List<UserView> page(int offset, int limit) {
        return jdbc.sql("""
                select u.id, u.email, u.name, u.role, u.status, u.gitlab_username,
                       (select max(e.occurred_at) from auth_event e
                        where e.user_id = u.id and e.kind = 'SIGN_IN_SUCCEEDED') as last_login_at
                  from app_user u
                 order by u.email
                 limit ? offset ?
                """)
                .params(limit, offset)
                .query((rs, n) -> {
                    Timestamp lastLogin = rs.getTimestamp("last_login_at");
                    return new UserView(
                            new UserId(rs.getLong("id")),
                            Objects.requireNonNull(rs.getString("email")),
                            Objects.requireNonNull(rs.getString("name")),
                            Role.valueOf(rs.getString("role")),
                            Account.Status.valueOf(rs.getString("status")),
                            rs.getString("gitlab_username"),
                            lastLogin == null ? null : lastLogin.toInstant());
                })
                .list();
    }

    @Override
    public long count() {
        return jdbc.sql("select count(*) from app_user").query(Long.class).single();
    }

    @Override
    public void insertLink(UserId user, String tokenHash, LinkPurpose purpose, Instant expiresAt, Instant now) {
        jdbc.sql("""
                        insert into user_token (user_id, token_hash, purpose, expires_at, created_at)
                        values (?, ?, ?, ?, ?)
                        """)
                .params(user.value(), tokenHash, purpose.name(), ts(expiresAt), ts(now))
                .update();
    }

    @Override
    public boolean isLinkLive(String tokenHash, Instant now) {
        return jdbc.sql("select exists (select 1 from user_token where token_hash = ? and used_at is null and expires_at > ?)")
                .params(tokenHash, ts(now))
                .query(Boolean.class)
                .single();
    }

    @Override
    public Optional<ConsumedLink> consumeLink(String tokenHash, Instant now) {
        return jdbc.sql("""
                        update user_token set used_at = ?
                         where token_hash = ? and used_at is null and expires_at > ?
                        returning user_id, purpose
                        """)
                .params(ts(now), tokenHash, ts(now))
                .query((rs, n) -> new ConsumedLink(
                        new UserId(rs.getLong("user_id")), LinkPurpose.valueOf(rs.getString("purpose"))))
                .optional();
    }

    @Override
    public void voidLinks(UserId user, Instant now) {
        jdbc.sql("update user_token set used_at = ? where user_id = ? and used_at is null")
                .params(ts(now), user.value())
                .update();
    }

    @Override
    public void endSessions(UserId user) {
        jdbc.sql("delete from spring_session where principal_name = ?")
                .param(principal(user))
                .update();
    }

    @Override
    public void endSessionsExcept(UserId user, String keptSessionId) {
        jdbc.sql("delete from spring_session where principal_name = ? and session_id <> ?")
                .params(principal(user), keptSessionId)
                .update();
    }

    @Override
    public void record(Kind kind, @Nullable UserId user, @Nullable UserId actor) {
        jdbc.sql("insert into auth_event (kind, user_id, actor_id, occurred_at) values (?, ?, ?, ?)")
                .param(kind.name())
                .param(user == null ? null : user.value())
                .param(actor == null ? null : actor.value())
                .param(ts(clock.instant()))
                .update();
    }

    /** The principal name under which Spring Session indexes the sessions of an account. */
    static String principal(UserId user) {
        return Long.toString(user.value());
    }

    private static Timestamp ts(Instant instant) {
        return Timestamp.from(instant);
    }

    private static Account account(ResultSet rs, int row) throws SQLException {
        Timestamp lockedUntil = rs.getTimestamp("locked_until");
        return new Account(
                new UserId(rs.getLong("id")),
                Objects.requireNonNull(rs.getString("email")),
                Objects.requireNonNull(rs.getString("name")),
                Role.valueOf(rs.getString("role")),
                Account.Status.valueOf(rs.getString("status")),
                rs.getString("password_hash"),
                rs.getInt("failed_attempts"),
                lockedUntil == null ? null : lockedUntil.toInstant(),
                rs.getString("gitlab_username"));
    }
}
