package dev.openbrain.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.openbrain.identity.IdentityTestSupport.Browser;
import dev.openbrain.identity.IdentityTestSupport.Res;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ApplicationContext;

/** Invitations, one-time links, administration and the create-admin command. Needs Docker (Testcontainers). */
@ExtendWith(OutputCaptureExtension.class)
class UserAdminIT extends IdentityTestBase {

    private static final String NEW_PW = "Neues-Passwort#42";

    @Autowired
    ApplicationContext context;

    private CapturedOutput output;
    private UserId adminId;
    private UserId maraId;
    private Browser admin;

    @BeforeEach
    void createAccounts(CapturedOutput output) {
        this.output = output;
        adminId = createUser("chefin@firma.de", Role.ADMIN, PW);
        maraId = createUser("mara@firma.de", Role.USER, PW);
        admin = browser();
        assertThat(admin.signIn("chefin@firma.de", PW).status()).isEqualTo(200);
    }

    private String invite(String email) {
        Res r = admin.post("/api/admin/users", "{\"email\":\"" + email + "\",\"name\":\"Neu\",\"role\":\"USER\"}");
        assertThat(r.status()).isEqualTo(201);
        return tokenOf(r.text("link"));
    }

    private int activate(String token, String password) {
        return browser().post("/api/account/activate", "{\"token\":\"" + token + "\",\"password\":\"" + password + "\"}")
                .status();
    }

    private Browser signInAsUser() {
        Browser b = browser();
        assertThat(b.signIn("mara@firma.de", PW).status()).isEqualTo(200);
        return b;
    }

    private Res deactivate(UserId id) {
        return admin.patch("/api/admin/users/" + id.value(), "{\"status\":\"DEACTIVATED\"}");
    }

    private String runCli(String... args) throws Exception {
        int before = output.getOut().length();
        context.getBean("createAdminRunner", ApplicationRunner.class).run(new DefaultApplicationArguments(args));
        return output.getOut().substring(before);
    }

    private static String newUser() {
        return "{\"email\":\"neu@firma.de\",\"name\":\"Neu\",\"role\":\"USER\"}";
    }

    @Test
    void inviteLinkWorksOnce() {
        var t = invite("neu@firma.de");

        assertThat(activate(t, PW)).isEqualTo(200);
        assertThat(activate(t, PW)).isEqualTo(410);
        assertThat(browser().signIn("neu@firma.de", PW).status()).isEqualTo(200);
    }

    @Test
    void inviteLinkExpiresAfter72Hours() {
        var t = invite("neu@firma.de");

        clock.plusHours(73);

        assertThat(activate(t, PW)).isEqualTo(410);
    }

    @Test
    void inviteLinkStillWorksBefore72Hours() {
        var t = invite("neu@firma.de");

        clock.plusHours(71);

        assertThat(activate(t, PW)).isEqualTo(200);
    }

    @Test
    void unknownLinkLooksLikeAUsedOne() {
        Res r = browser().post("/api/account/activate", "{\"token\":\"ausgedacht\",\"password\":\"" + PW + "\"}");

        assertThat(r.status()).isEqualTo(410);
        assertThat(r.json("code")).isEqualTo("LINK_INVALID");
    }

    @Test
    void unknownOrExpiredLinkCostsNoPasswordHash() {
        var t = invite("neu@firma.de");
        clock.plusHours(73);
        hasher.reset();

        assertThat(activate("ausgedacht", PW)).isEqualTo(410);
        assertThat(activate(t, PW)).isEqualTo(410);

        assertThat(hasher.calls()).isZero();
    }

    @Test
    void weakPasswordDoesNotUseUpTheLink() {
        var t = invite("neu@firma.de");

        Res weak = browser().post("/api/account/activate", "{\"token\":\"" + t + "\",\"password\":\"passwort12345\"}");

        assertThat(weak.status()).isEqualTo(400);
        assertThat(weak.json("code")).isEqualTo("PASSWORD_TOO_COMMON");
        assertThat(activate(t, PW)).isEqualTo(200);
    }

    @Test
    void tokenIsStoredOnlyHashed() {
        var t = invite("neu@firma.de");

        String newUser = "user_id = (select id from app_user where email = 'neu@firma.de')";
        assertThat(rawColumn("user_token", "token_hash", newUser)).isNotEqualTo(t);
        assertThat(rows("user_token")).noneMatch(r -> r.toString().contains(t));
        assertThat(rows("auth_event")).noneMatch(r -> r.toString().contains(t));
    }

    @Test
    void invitingAnExistingMailIsRefused() {
        Res r = admin.post("/api/admin/users", "{\"email\":\"MARA@firma.de\",\"name\":\"M\",\"role\":\"USER\"}");

        assertThat(r.status()).isEqualTo(409);
        assertThat(r.json("code")).isEqualTo("EMAIL_TAKEN");
    }

    @Test
    void normalUserCannotInvite() {
        Browser user = signInAsUser();

        assertThat(user.post("/api/admin/users", newUser()).status()).isEqualTo(403);
        assertThat(user.get("/api/admin/users").status()).isEqualTo(403);
        assertThat(jdbc.queryForObject("select count(*) from app_user where email = 'neu@firma.de'", Integer.class))
                .isZero();
    }

    @Test
    void adminListsUsersWithoutSecrets() {
        Res r = admin.get("/api/admin/users");

        assertThat(r.status()).isEqualTo(200);
        assertThat(r.body()).contains("mara@firma.de", "chefin@firma.de").doesNotContain("argon2");
        assertThat(r.json("total")).isEqualTo(2);
    }

    @Test
    void adminListsUsersWithGitLabUsernameAndLastLogin() {
        signInAsUser();
        admin.patch("/api/admin/users/" + maraId.value(), "{\"gitlabUsername\":\"mara-gitlab\"}");

        Res r = admin.get("/api/admin/users");
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.body()).contains("mara-gitlab");
        assertThat(r.json("items[1].gitlabUsername")).isEqualTo("mara-gitlab");
        assertThat(r.json("items[1].lastLoginAt")).isNotNull();
    }

    @Test
    void passwordChangeEndsOtherSessions() {
        var other = signInAsUser();
        var current = signInAsUser();
        String sessionBefore = current.sessionCookie();

        Res change = current.put(
                "/api/account/password", "{\"currentPassword\":\"" + PW + "\",\"newPassword\":\"" + NEW_PW + "\"}");

        assertThat(change.status()).isEqualTo(204);
        assertThat(change.cookie("SESSION").getValue()).isNotEqualTo(sessionBefore);
        assertThat(other.get("/api/session").status()).isEqualTo(401);
        assertThat(current.get("/api/session").status()).isEqualTo(200);
        assertThat(browser().signIn("mara@firma.de", PW).status()).isEqualTo(401);
        assertThat(browser().signIn("mara@firma.de", NEW_PW).status()).isEqualTo(200);
    }

    @Test
    void passwordChangeNeedsTheCurrentPassword() {
        var current = signInAsUser();

        Res change = current.put(
                "/api/account/password", "{\"currentPassword\":\"falsch\",\"newPassword\":\"" + NEW_PW + "\"}");

        assertThat(change.status()).isEqualTo(400);
        assertThat(change.json("code")).isEqualTo("CURRENT_PASSWORD_WRONG");
        assertThat(browser().signIn("mara@firma.de", PW).status()).isEqualTo(200);
    }

    @Test
    void deactivationEndsSessionsImmediately() {
        var s = signInAsUser();

        assertThat(deactivate(maraId).status()).isEqualTo(200);

        assertThat(s.get("/api/session").status()).isEqualTo(401);
        assertThat(events(UserDeactivated.class)).hasSize(1);
        assertThat(events(UserDeactivated.class).getFirst().id()).isEqualTo(maraId);
        assertThat(browser().signIn("mara@firma.de", PW).status()).isEqualTo(401);
    }

    @Test
    void reactivatedAccountCanSignInAgain() {
        deactivate(maraId);

        Res r = admin.patch("/api/admin/users/" + maraId.value(), "{\"status\":\"ACTIVE\"}");

        assertThat(r.status()).isEqualTo(200);
        assertThat(r.json("status")).isEqualTo("ACTIVE");
        assertThat(browser().signIn("mara@firma.de", PW).status()).isEqualTo(200);
        assertThat(admin.patch("/api/admin/users/" + maraId.value(), "{\"status\":\"INVITED\"}").json("code"))
                .isEqualTo("STATUS_INVALID");
    }

    @Test
    void deactivationVoidsOpenLinks() {
        Res reset = admin.post("/api/admin/users/" + maraId.value() + "/reset-link", "");
        assertThat(reset.status()).isEqualTo(200);

        deactivate(maraId);

        assertThat(activate(tokenOf(reset.text("link")), NEW_PW)).isEqualTo(410);
    }

    @Test
    void resetLinkSetsNewPasswordAndEndsSessions() {
        var s = signInAsUser();
        Res reset = admin.post("/api/admin/users/" + maraId.value() + "/reset-link", "");

        assertThat(activate(tokenOf(reset.text("link")), NEW_PW)).isEqualTo(200);

        assertThat(s.get("/api/session").status()).isEqualTo(401);
        assertThat(browser().signIn("mara@firma.de", NEW_PW).status()).isEqualTo(200);
    }

    @Test
    void lastAdminCannotBeDeactivated() {
        Res r = deactivate(adminId);

        assertThat(r.status()).isEqualTo(409);
        assertThat(r.json("code")).isEqualTo("LAST_ADMIN");
        assertThat(admin.get("/api/session").status()).isEqualTo(200);
    }

    @Test
    void adminCanBeDeactivatedWhileAnotherAdminRemains() {
        UserId second = createUser("zweite@firma.de", Role.ADMIN, PW);

        assertThat(deactivate(second).status()).isEqualTo(200);
        assertThat(deactivate(adminId).json("code")).isEqualTo("LAST_ADMIN");
    }

    @Test
    void createAdminPrintsOneTimeLink() throws Exception {
        String out = runCli("--create-admin=chef@firma.de");

        assertThat(out).contains("/konto-einrichten?token=");
        String token = out.substring(out.indexOf("token=") + "token=".length()).split("\\s")[0];
        assertThat(activate(token, PW)).isEqualTo(200);
        Browser chef = browser();
        assertThat(chef.signIn("chef@firma.de", PW).status()).isEqualTo(200);
        assertThat(chef.get("/api/session").json("role")).isEqualTo("ADMIN");
    }

    @Test
    void createAdminRefusesExistingMail() throws Exception {
        runCli("--create-admin=chef@firma.de");

        assertThatThrownBy(() -> runCli("--create-admin=chef@firma.de")).hasMessageContaining("existiert");
    }

    @Test
    void withoutTheOptionTheRunnerDoesNothing() throws Exception {
        assertThat(runCli()).isEmpty();
        assertThat(jdbc.queryForObject("select count(*) from app_user", Integer.class)).isEqualTo(2);
    }
}
