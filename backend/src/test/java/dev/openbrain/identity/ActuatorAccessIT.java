package dev.openbrain.identity;

import static org.assertj.core.api.Assertions.assertThat;

import dev.openbrain.identity.IdentityTestSupport.Browser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** SLO metrics are for admins only; every other actuator endpoint except health stays closed. Needs Docker. */
class ActuatorAccessIT extends IdentityTestBase {

    @BeforeEach
    void createAccounts() {
        createUser("chefin@firma.de", Role.ADMIN, PW);
        createUser("mara@firma.de", Role.USER, PW);
    }

    private Browser signedIn(String email) {
        Browser b = browser();
        assertThat(b.signIn(email, PW).status()).isEqualTo(200);
        return b;
    }

    @Test
    void prometheusNeedsAnAdminSession() {
        assertThat(browser().get("/actuator/prometheus").status()).isEqualTo(401);
        assertThat(signedIn("mara@firma.de").get("/actuator/prometheus").status()).isEqualTo(403);

        var admin = signedIn("chefin@firma.de").get("/actuator/prometheus");
        assertThat(admin.status()).isEqualTo(200);
        assertThat(admin.body()).contains("http_server_requests_seconds");
    }

    @Test
    void otherActuatorEndpointsStayClosedForAdmins() {
        assertThat(signedIn("chefin@firma.de").get("/actuator/env").status()).isEqualTo(403);
    }
}
