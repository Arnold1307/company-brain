package dev.openbrain.settings;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.openbrain.platform.EncryptedToken;
import dev.openbrain.platform.TokenCipher;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class EncryptionKeyProviderTest {

    @TempDir
    Path tempDir;

    private static String keyBase64(int fill) {
        byte[] raw = new byte[32];
        java.util.Arrays.fill(raw, (byte) fill);
        return Base64.getEncoder().encodeToString(raw);
    }

    @Test
    void generatesKeyFileWhenEnvUnsetAndReusesItOnNextCall() {
        Path keyFile = tempDir.resolve("data").resolve("encryption.key");
        var first = new EncryptionKeyProvider(() -> Map.of(), tempDir.resolve("data"));
        TokenCipher firstCipher = first.cipher();
        assertThat(Files.exists(keyFile)).isTrue();

        EncryptedToken sealed = firstCipher.encrypt("glpat-secret");

        var second = new EncryptionKeyProvider(() -> Map.of(), tempDir.resolve("data"));
        assertThat(second.cipher().decrypt(sealed)).isEqualTo("glpat-secret");
    }

    @Test
    void usesEncryptionKeyFromEnvWithoutCreatingFile() {
        Path dataDir = tempDir.resolve("env-data");
        String b64 = keyBase64(7);
        var provider = new EncryptionKeyProvider(() -> Map.of("ENCRYPTION_KEY", b64), dataDir);
        TokenCipher cipher = provider.cipher();

        assertThat(Files.exists(dataDir.resolve("encryption.key"))).isFalse();
        EncryptedToken sealed = cipher.encrypt("token-1");
        assertThat(cipher.decrypt(sealed)).isEqualTo("token-1");
    }

    @Test
    void fallsBackToLegacyOpenBrainTokenKeys() {
        Path dataDir = tempDir.resolve("legacy-data");
        var provider = new EncryptionKeyProvider(
                () -> Map.of(TokenCipher.ENV_VAR, "legacy-k1:" + keyBase64(3)), dataDir);
        TokenCipher cipher = provider.cipher();

        assertThat(Files.exists(dataDir.resolve("encryption.key"))).isFalse();
        assertThat(cipher.decrypt(cipher.encrypt("token-2"))).isEqualTo("token-2");
    }

    @Test
    void rejectsInvalidEncryptionKeyWithoutLeakingKeyValue() {
        String badShort = Base64.getEncoder().encodeToString(new byte[8]);
        var provider = new EncryptionKeyProvider(() -> Map.of("ENCRYPTION_KEY", badShort), tempDir);
        assertThatThrownBy(provider::cipher)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ENCRYPTION_KEY")
                .hasMessageNotContaining(badShort);
    }

    @Test
    void prodModeFailsFastWhenEncryptionKeyMissingAndAcceptsValidEnvKey() {
        Path prodDir = tempDir.resolve("prod-data");
        var missing = new EncryptionKeyProvider(() -> Map.of(), prodDir, true);
        assertThatThrownBy(missing::cipher)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ENCRYPTION_KEY");
        assertThat(Files.exists(prodDir.resolve("encryption.key"))).isFalse();

        var configured = new EncryptionKeyProvider(() -> Map.of("ENCRYPTION_KEY", keyBase64(9)), prodDir, true);
        TokenCipher cipher = configured.cipher();
        assertThat(cipher.decrypt(cipher.encrypt("prod-token"))).isEqualTo("prod-token");
    }
}
