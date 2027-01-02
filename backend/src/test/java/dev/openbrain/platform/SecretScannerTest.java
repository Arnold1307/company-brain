package dev.openbrain.platform;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class SecretScannerTest {

    private final SecretScanner scanner = new SecretScanner();

    @Test
    void scannerFindsPat() {
        var hits = scanner.scan("t=glpat-abcdefghij1234567890");
        assertThat(hits).hasSize(1);
        assertThat(hits.getFirst().type()).isEqualTo("gitlab-pat");
    }

    @Test
    void scannerFindsPrivateKey() {
        String pem = "x\n-----BEGIN RSA PRIVATE KEY-----\nMIIabc\n-----END RSA PRIVATE KEY-----\ny";
        assertThat(scanner.scan(pem)).hasSize(1);
        assertThat(scanner.mask(pem)).doesNotContain("MIIabc").startsWith("x").endsWith("y");
    }

    @Test
    void scannerFindsAwsKeyAndBearer() {
        assertThat(scanner.scan("AKIAABCDEFGHIJKLMNOP")).hasSize(1);
        assertThat(scanner.scan("Authorization: Bearer abcdefghijklmnop1234")).hasSize(1);
    }

    /** The samples are put together here so that no secret scanner mistakes this file for a leak. */
    @ParameterizedTest
    @CsvSource({
        "github-token, ghp_, 36", "github-token, gho_, 36", "github-token, github_pat_, 40",
        "gitlab-token, glrt-, 20", "gitlab-token, gldt-, 20",
        "ai-api-key, sk-or-v1-, 64", "ai-api-key, sk-ant-api03-, 40", "ai-api-key, sk-proj-, 40", "ai-api-key, sk-, 48",
        "google-api-key, AIza, 35", "slack-token, xoxb-, 24"
    })
    void scannerFindsProviderKeys(String type, String prefix, int length) {
        String secret = prefix + "a1B2".repeat(length / 4 + 1).substring(0, length);
        assertThat(scanner.scan("KEY=" + secret)).singleElement().extracting(SecretHit::type).isEqualTo(type);
        assertThat(scanner.mask("KEY=" + secret + " ende")).isEqualTo("KEY=[REDACTED] ende");
    }

    @Test
    void scannerFindsJwtAndTheWholeRoutableGitLabToken() {
        String jwt = "eyJ" + "a1B2".repeat(5) + ".eyJ" + "c3D4".repeat(5) + "." + "e5F6".repeat(5);
        assertThat(scanner.mask("t=" + jwt)).isEqualTo("t=[REDACTED]");
        String routable = "glpat-" + "a1B2".repeat(7) + ".01." + "a1b2c3d4e";
        assertThat(scanner.mask(routable + ".")).isEqualTo("[REDACTED].");
    }

    @Test
    void scannerIgnoresWordsThatOnlyLookLikeKeys() {
        assertThat(scanner.scan("task-force-fuer-die-neue-dokumentation-im-team")).isEmpty();
        assertThat(scanner.scan("class sk-navigation-eintrag-mit-langem-namen")).isEmpty();
        assertThat(scanner.scan("ghp_kurz und eyJhbGciOiJIUzI1NiJ9 allein")).isEmpty();
    }

    @Test
    void scannerIgnoresNormalProse() {
        assertThat(scanner.scan("Retouren sind 14 Tage möglich.")).isEmpty();
    }

    @Test
    void maskReplacesOnlyTheSecret() {
        assertThat(scanner.mask("a glpat-abcdefghij1234567890 b")).isEqualTo("a [REDACTED] b");
        assertThat(scanner.mask("nothing here")).isEqualTo("nothing here");
    }
}
