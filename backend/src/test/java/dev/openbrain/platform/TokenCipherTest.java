package dev.openbrain.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Base64;
import java.util.Map;
import org.junit.jupiter.api.Test;

class TokenCipherTest {

    private static String key(int fill) {
        byte[] k = new byte[32];
        java.util.Arrays.fill(k, (byte) fill);
        return Base64.getEncoder().encodeToString(k);
    }

    private static TokenCipher cipher(String spec) {
        return TokenCipher.fromEnvironment(Map.of(TokenCipher.ENV_VAR, spec));
    }

    private final TokenCipher c = cipher("k1:" + key(1));

    @Test
    void roundTrip() {
        assertThat(c.decrypt(c.encrypt("glpat-abc"))).isEqualTo("glpat-abc");
    }

    @Test
    void usesFirstKeyAsActive() {
        assertThat(c.encrypt("x").keyId()).isEqualTo("k1");
        assertThat(c.encrypt("x").nonce()).hasSize(12);
    }

    @Test
    void freshNoncePerEncryption() {
        assertThat(c.encrypt("x").nonce()).isNotEqualTo(c.encrypt("x").nonce());
    }

    @Test
    void cipherTextDoesNotContainPlaintext() {
        assertThat(new String(c.encrypt("glpat-secret").cipherText(), java.nio.charset.StandardCharsets.ISO_8859_1))
                .doesNotContain("glpat-secret");
    }

    @Test
    void tamperedCipherFails() {
        EncryptedToken t = c.encrypt("x");
        byte[] bad = t.cipherText().clone();
        bad[0] ^= 1;
        assertThatThrownBy(() -> c.decrypt(new EncryptedToken(t.keyId(), t.nonce(), bad)))
                .isInstanceOf(TokenDecryptException.class);
    }

    @Test
    void decryptsWithOldKeyAfterRotation() {
        TokenCipher old = cipher("k1:" + key(1));
        TokenCipher rotated = cipher("k2:" + key(2) + ",k1:" + key(1));
        EncryptedToken t = old.encrypt("x");
        assertThat(rotated.decrypt(t)).isEqualTo("x");
        assertThat(rotated.encrypt("x").keyId()).isEqualTo("k2");
    }

    @Test
    void unknownKeyIdFails() {
        EncryptedToken t = cipher("k9:" + key(9)).encrypt("x");
        assertThatThrownBy(() -> c.decrypt(t)).isInstanceOf(TokenDecryptException.class);
    }

    @Test
    void missingVariableNamesVariable() {
        assertThatThrownBy(() -> TokenCipher.fromEnvironment(Map.of()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("OPEN_BRAIN_TOKEN_KEYS");
    }

    @Test
    void malformedKeyNamesVariableButNotValue() {
        String shortKey = Base64.getEncoder().encodeToString(new byte[8]);
        assertThatThrownBy(() -> cipher("k1:" + shortKey))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("OPEN_BRAIN_TOKEN_KEYS")
                .hasMessageNotContaining(shortKey);
        assertThatThrownBy(() -> cipher("nocolon")).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("OPEN_BRAIN_TOKEN_KEYS").hasMessageNotContaining("nocolon");
        assertThatThrownBy(() -> cipher("k1:!!!notbase64")).isInstanceOf(IllegalStateException.class)
                .hasMessageNotContaining("notbase64");
    }

    @Test
    void blankKeyIdRejected() {
        assertThatThrownBy(() -> cipher(" :" + key(1))).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void duplicateKeyIdRejected() {
        assertThatThrownBy(() -> cipher("k1:" + key(1) + ",k1:" + key(2)))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void fromKeyRoundTripsAndRejectsInvalidInputs() {
        byte[] raw = new byte[32];
        java.util.Arrays.fill(raw, (byte) 5);
        TokenCipher direct = TokenCipher.fromKey("k1", raw);
        EncryptedToken sealed = direct.encrypt("secret");
        assertThat(sealed.keyId()).isEqualTo("k1");
        assertThat(direct.decrypt(sealed)).isEqualTo("secret");

        assertThatThrownBy(() -> TokenCipher.fromKey(" ", raw))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> TokenCipher.fromKey("k1", new byte[16]))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
