package dev.openbrain.identity;

import static org.assertj.core.api.Assertions.assertThat;

import dev.openbrain.identity.IdentityTestSupport.Browser;
import dev.openbrain.identity.IdentityTestSupport.Res;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/** Sign-in, lockout, sessions and CSRF against the real stack. Needs Docker (Testcontainers). */
class SignInIT extends IdentityTestBase {

    private Browser browser;

    @BeforeEach
    void createMara() {
        createUser("mara@firma.de", Role.USER, PW);
        browser = browser();
        hasher.reset();
    }

    private Res signIn(String email, String password) {
        return browser.signIn(email, password);
    }

    private Res signIn() {
        Res r = signIn("mara@firma.de", PW);
        assertThat(r.status()).isEqualTo(200);
        return r;
    }

    private Res get(String path) {
        return browser.get(path);
    }

    private void failTimes(int n) {
        for (int i = 0; i < n; i++) {
            assertThat(signIn("mara@firma.de", "falsch").status()).isEqualTo(401);
        }
    }

    private void failFromIp(int n) {
        for (int i = 0; i < n; i++) {
            assertThat(signIn("niemand" + i + "@firma.de", "falsch").status()).isEqualTo(401);
        }
    }

    private void touchEveryHour(int hours) {
        for (int i = 0; i < hours; i++) {
            clock.plusHours(1);
            get("/api/session");
        }
    }

    @Test
    void signInSetsSecureCookie() {
        var r = signIn("mara@firma.de", PW);

        assertThat(r.status()).isEqualTo(200);
        assertThat(r.cookie("SESSION").isHttpOnly()).isTrue();
        assertThat(r.cookie("SESSION").getSecure()).isTrue();
        assertThat(r.cookie("SESSION").getAttribute("SameSite")).isEqualToIgnoringCase("Lax");
    }

    @Test
    void sessionStoreDropsIdleSessionsAfter12HoursToo() {
        signIn();

        assertThat(jdbc.queryForObject("select max_inactive_interval from spring_session", Integer.class))
                .isEqualTo(12 * 60 * 60);
        assertThat(jdbc.queryForObject("select principal_name from spring_session", String.class))
                .isEqualTo(jdbc.queryForObject("select id::text from app_user", String.class));
    }

    @Test
    void signedInSessionDescribesTheAccount() {
        signIn();

        Res session = get("/api/session");

        assertThat(session.status()).isEqualTo(200);
        assertThat(session.json("email")).isEqualTo("mara@firma.de");
        assertThat(session.json("role")).isEqualTo("USER");
        assertThat(session.json("gitlab.state")).isEqualTo("NOT_CONNECTED");
        assertThat(session.body()).doesNotContain("password").doesNotContain("argon2");
    }

    @Test
    void signInChangesTheSessionId() {
        signIn();
        String before = browser.sessionCookie();

        signIn();

        assertThat(browser.sessionCookie()).isNotNull().isNotEqualTo(before);
        assertThat(jdbc.queryForObject("select count(*) from spring_session", Integer.class)).isEqualTo(1);
    }

    @Test
    void passwordIsStoredAsArgon2id() {
        assertThat(rawColumn("app_user", "password_hash")).startsWith("$argon2id$").doesNotContain(PW);
    }

    @Test
    void wrongPasswordAndUnknownMailLookTheSame() {
        Res wrongPassword = signIn("mara@firma.de", "falsch");
        Res unknownMail = signIn("gibtsnicht@firma.de", "falsch");

        assertThat(wrongPassword.status()).isEqualTo(401).isEqualTo(unknownMail.status());
        assertThat(wrongPassword.body()).isEqualTo(unknownMail.body());
    }

    @Test
    void lockedAccountLooksLikeAWrongPassword() {
        Res wrongPassword = signIn("mara@firma.de", "falsch");
        failTimes(4);

        Res locked = signIn("mara@firma.de", PW);

        assertThat(locked.status()).isEqualTo(401);
        assertThat(locked.body()).isEqualTo(wrongPassword.body());
    }

    @Test
    void overlongPasswordFailsLikeAWrongOneWithoutHashing() {
        Res wrongPassword = signIn("mara@firma.de", "falsch");
        hasher.reset();

        Res overlong = signIn("mara@firma.de", "x".repeat(257));

        assertThat(overlong.status()).isEqualTo(401);
        assertThat(overlong.body()).isEqualTo(wrongPassword.body());
        assertThat(hasher.calls()).isZero();
        assertThat(signIn("mara@firma.de", PW).status()).isEqualTo(200);
    }

    @Test
    void forwardedForIsIgnoredByDefault() {
        for (int i = 0; i < 20; i++) {
            Browser spoofing = new Browser(mvc, browser.ip()).forwardedFor("203.0.113." + (i + 1));
            assertThat(spoofing.signIn("niemand@firma.de", "falsch").status()).isEqualTo(401);
        }

        Res r = new Browser(mvc, browser.ip()).forwardedFor("198.51.100.7").signIn("mara@firma.de", PW);

        assertThat(r.status()).isEqualTo(429);
    }

    @Test
    void unknownMailStillHashes() {
        signIn("gibtsnicht@firma.de", "falsch");

        assertThat(hasher.calls()).isEqualTo(1);
    }

    @Test
    void locksAfter5FailuresFor15Minutes() {
        failTimes(5);

        assertThat(signIn("mara@firma.de", PW).status()).isEqualTo(401);
        clock.plusMinutes(14);
        assertThat(signIn("mara@firma.de", PW).status()).isEqualTo(401);
        clock.plusMinutes(2);
        assertThat(signIn("mara@firma.de", PW).status()).isEqualTo(200);
    }

    @Test
    void fourFailuresDoNotLock() {
        failTimes(4);

        assertThat(signIn("mara@firma.de", PW).status()).isEqualTo(200);
    }

    @Test
    void ipLimitAfter20Attempts() {
        failFromIp(20);

        Res r = signIn("x@firma.de", "y");

        assertThat(r.status()).isEqualTo(429);
        assertThat(r.json("code")).isEqualTo("TOO_MANY_ATTEMPTS");
        assertThat(new Browser(mvc).signIn("mara@firma.de", PW).status()).isEqualTo(200);
        clock.plusMinutes(2);
        assertThat(signIn("mara@firma.de", PW).status()).isEqualTo(200);
    }

    @Test
    void sessionEndsAfter12IdleHours() {
        signIn();
        clock.plusHours(11);
        assertThat(get("/api/session").status()).isEqualTo(200);

        clock.plusHours(13);

        assertThat(get("/api/session").status()).isEqualTo(401);
    }

    @Test
    void sessionEndsAfter7DaysEvenIfUsed() {
        signIn();

        touchEveryHour(7 * 24 + 1);

        assertThat(get("/api/session").status()).isEqualTo(401);
    }

    @Test
    void signOutEndsTheSession() {
        signIn();

        assertThat(browser.delete("/api/session").status()).isEqualTo(204);

        assertThat(get("/api/session").status()).isEqualTo(401);
        assertThat(jdbc.queryForObject("select count(*) from spring_session", Integer.class)).isZero();
    }

    @Test
    void deactivatedAccountCannotSignIn() {
        jdbc.update("update app_user set status = 'DEACTIVATED'");

        Res r = signIn("mara@firma.de", PW);

        assertThat(r.status()).isEqualTo(401);
        assertThat(r.body()).isEqualTo(signIn("gibtsnicht@firma.de", PW).body());
    }

    @Test
    void authEventsContainNoSecrets() {
        signIn();
        signIn("mara@firma.de", "falsch-" + PW);
        signIn(PW + "@firma.de", "falsch");

        assertThat(rows("auth_event")).isNotEmpty();
        assertThat(rows("auth_event")).noneMatch(r -> r.toString().contains(PW));
        assertThat(rows("auth_event")).noneMatch(r -> r.toString().contains("falsch"));
    }

    @Test
    void postWithoutCsrfIsRejected() {
        signIn();
        String body = "{\"currentPassword\":\"" + PW + "\",\"newPassword\":\"Neues-Passwort#42\"}";

        assertThat(browser.sendWithoutCsrf(HttpMethod.POST, "/api/account/password", body).status()).isEqualTo(403);
        Res put = browser.sendWithoutCsrf(HttpMethod.PUT, "/api/account/password", body);

        assertThat(put.status()).isEqualTo(403);
        assertThat(put.json("code")).isEqualTo("CSRF_TOKEN_INVALID");
        assertThat(new Browser(mvc).signIn("mara@firma.de", PW).status()).isEqualTo(200);
    }

    @Test
    void signInWithoutCsrfIsRejected() {
        String body = "{\"email\":\"mara@firma.de\",\"password\":\"" + PW + "\"}";

        assertThat(browser.sendWithoutCsrf(HttpMethod.POST, "/api/session", body).status()).isEqualTo(403);
    }

    @Test
    void unauthenticatedRequestGetsProblemDetails() {
        Res r = get("/api/session");

        assertThat(r.status()).isEqualTo(401);
        assertThat(r.json("code")).isEqualTo("UNAUTHENTICATED");
        assertThat(r.json("correlationId")).isEqualTo("test-correlation-id");
    }

    @Nested
    @TestPropertySource(properties = "open-brain.config=src/test/resources/catalog/local-login-disabled.yaml")
    class WhenLocalLoginIsDisabled {

        @Autowired
        MockMvc disabledMvc;

        @Test
        void localLoginCanBeDisabled() {
            Browser b = new Browser(disabledMvc);

            assertThat(b.signIn("mara@firma.de", PW).status()).isEqualTo(404);
            assertThat(b.post("/api/account/activate", "{\"token\":\"x\",\"password\":\"" + PW + "\"}").status())
                    .isEqualTo(404);
        }
    }
}
