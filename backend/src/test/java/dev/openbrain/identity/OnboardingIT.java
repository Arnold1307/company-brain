package dev.openbrain.identity;

import static org.assertj.core.api.Assertions.assertThat;

import dev.openbrain.identity.IdentityTestSupport.Browser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class OnboardingIT extends IdentityTestBase {

    private static final String MARA = "mara@firma.de";

    private Browser mara;

    @BeforeEach
    void setUp() {
        createUser(MARA, Role.USER, PW);
        mara = browser();
        assertThat(mara.signIn(MARA, PW).status()).isEqualTo(200);
    }

    @Test
    void newUserStartsAtStepOne() {
        var response = mara.get("/api/onboarding");
        assertThat(response.status()).isEqualTo(200);
        assertThat(response.json("step")).isEqualTo(1);
        assertThat(response.json("completed")).isEqualTo(false);
    }

    @Test
    void progressSurvivesSignOut() {
        assertThat(mara.patch("/api/onboarding", "{\"step\":2}").status()).isEqualTo(200);
        assertThat(mara.delete("/api/session").status()).isEqualTo(204);
        assertThat(mara.signIn(MARA, PW).status()).isEqualTo(200);
        assertThat(mara.get("/api/onboarding").json("step")).isEqualTo(2);
    }

    @Test
    void cannotCompleteWithoutConnection() {
        var response = mara.patch("/api/onboarding", "{\"step\":5,\"completed\":true}");
        assertThat(response.status()).isEqualTo(403);
        assertThat(response.text("code")).isEqualTo("GITLAB_CONNECTION_REQUIRED");
    }

    @Test
    void rejectsUnknownWorkStyle() {
        var response = mara.patch("/api/onboarding", "{\"workStyle\":\"ROOT\"}");
        assertThat(response.status()).isBetween(400, 499);
    }
}
