package dev.openbrain.platform;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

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
