package dev.openbrain.identity;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class OpenApiSchemaExportIT extends IdentityTestBase {
    @Test
    void export() throws Exception {
        createUser("openapi@example.test", Role.ADMIN, PW);
        var browser = browser();
        browser.signIn("openapi@example.test", PW);
        var response = browser.get("/v3/api-docs");
        if (response.status() != 200) throw new AssertionError(response.body());
        Files.writeString(Path.of("target/openapi-export.json"), response.body());
    }
}
