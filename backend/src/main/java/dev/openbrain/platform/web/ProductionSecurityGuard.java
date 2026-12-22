package dev.openbrain.platform.web;

import jakarta.annotation.PostConstruct;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

/**
 * Verhindert den Produktionsstart ({@code prod}/{@code production}) mit Standard-Datenbankpasswort
 * ({@code openbrain}) oder fehlendem {@code ENCRYPTION_KEY}.
 */
@Component
class ProductionSecurityGuard {

    static final String DEFAULT_DEV_PASSWORD = "openbrain";

    private final Environment environment;

    ProductionSecurityGuard(Environment environment) {
        this.environment = environment;
    }

    @PostConstruct
    void verify() {
        if (!environment.acceptsProfiles(Profiles.of("prod", "production"))) {
            return;
        }
        String dbPassword = environment.getProperty("spring.datasource.password");
        String trimmedPassword = dbPassword == null ? "" : dbPassword.trim();
        if (trimmedPassword.isEmpty() || DEFAULT_DEV_PASSWORD.equalsIgnoreCase(trimmedPassword)) {
            throw new IllegalStateException(
                    "Produktionsbetrieb (prod) verbietet ein leeres DB_PASSWORD oder den Standardwert 'openbrain'.");
        }
        String encryptionKey = environment.getProperty("ENCRYPTION_KEY");
        if (encryptionKey == null || encryptionKey.isBlank()) {
            throw new IllegalStateException(
                    "Produktionsbetrieb (prod) erfordert einen gesetzten ENCRYPTION_KEY.");
        }
    }
}
