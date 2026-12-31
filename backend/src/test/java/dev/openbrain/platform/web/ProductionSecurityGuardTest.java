package dev.openbrain.platform.web;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class ProductionSecurityGuardTest {

    @Test
    void allowsDefaultPasswordOutsideProd() {
        MockEnvironment env = new MockEnvironment()
                .withProperty("spring.datasource.password", "openbrain");
        env.setActiveProfiles("standalone");

        assertThatCode(() -> new ProductionSecurityGuard(env).verify()).doesNotThrowAnyException();
    }

    @Test
    void rejectsDefaultPasswordInProd() {
        MockEnvironment env = new MockEnvironment()
                .withProperty("spring.datasource.password", "openbrain")
                .withProperty("ENCRYPTION_KEY", "test-base64-key");
        env.setActiveProfiles("prod");

        assertThatThrownBy(() -> new ProductionSecurityGuard(env).verify())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("openbrain");
    }

    @Test
    void rejectsMissingEncryptionKeyInProd() {
        MockEnvironment env = new MockEnvironment()
                .withProperty("spring.datasource.password", "strong-random-db-pass");
        env.setActiveProfiles("prod");

        assertThatThrownBy(() -> new ProductionSecurityGuard(env).verify())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ENCRYPTION_KEY");
    }

    @Test
    void allowsProdWithStrongPasswordAndEncryptionKey() {
        MockEnvironment env = new MockEnvironment()
                .withProperty("spring.datasource.password", "strong-random-db-pass")
                .withProperty("ENCRYPTION_KEY", "test-base64-key");
        env.setActiveProfiles("production");

        assertThatCode(() -> new ProductionSecurityGuard(env).verify()).doesNotThrowAnyException();
    }
}
