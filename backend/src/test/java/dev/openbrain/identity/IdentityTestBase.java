package dev.openbrain.identity;

import dev.openbrain.PostgresTestBase;
import dev.openbrain.identity.IdentityTestSupport.Browser;
import dev.openbrain.identity.IdentityTestSupport.HashCounter;
import dev.openbrain.identity.IdentityTestSupport.MutableClock;
import dev.openbrain.identity.application.InviteUser;
import dev.openbrain.identity.application.port.PasswordHasher;
import dev.openbrain.identity.domain.PasswordPolicy;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;

/** Common setup for the identity integration tests: real database, real Argon2, real Spring Security chain. */
@AutoConfigureMockMvc
@RecordApplicationEvents
@Import(IdentityTestSupport.Config.class)
abstract class IdentityTestBase extends PostgresTestBase {

    static final String PW = IdentityTestSupport.PW;

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    MutableClock clock;

    @Autowired
    HashCounter hasher;

    @Autowired
    InviteUser inviteUser;

    @Autowired
    PasswordHasher passwordHasher;

    @Autowired
    ApplicationEvents applicationEvents;

    @BeforeEach
    void cleanIdentityTables() {
        jdbc.update("delete from spring_session");
        jdbc.update("delete from auth_event");
        jdbc.update("delete from user_token");
        jdbc.update("delete from app_user");
        hasher.reset();
    }

    Browser browser() {
        return new Browser(mvc);
    }

    /**
     * Creates an active account: a real invitation, then the password set directly (activation through the link is
     * tested on its own and is switched off together with local sign-in).
     */
    UserId createUser(String email, Role role, String password) {
        var invitation = inviteUser.invite(null, email, email.substring(0, email.indexOf('@')), role);
        UserId id = invitation.user().id();
        jdbc.update(
                "update app_user set password_hash = ?, status = 'ACTIVE' where id = ?",
                passwordHasher.hash(PasswordPolicy.normalize(password)),
                id.value());
        return id;
    }

    static String tokenOf(String link) {
        return link.substring(link.indexOf("token=") + "token=".length());
    }

    @Nullable String rawColumn(String table, String column) {
        return rawColumn(table, column, "true");
    }

    @Nullable String rawColumn(String table, String column, String where) {
        List<@Nullable String> values =
                jdbc.queryForList("select " + column + " from " + table + " where " + where, String.class);
        if (values.size() != 1) {
            throw new AssertionError("expected one row in " + table + ", got " + values.size());
        }
        return values.getFirst();
    }

    List<Map<String, @Nullable Object>> rows(String table) {
        return jdbc.queryForList("select * from " + table);
    }

    <T> List<T> events(Class<T> type) {
        return applicationEvents.stream(type).toList();
    }
}
