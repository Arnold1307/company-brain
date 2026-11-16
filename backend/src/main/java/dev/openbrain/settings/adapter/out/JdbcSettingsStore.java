package dev.openbrain.settings.adapter.out;

import dev.openbrain.platform.EncryptedToken;
import dev.openbrain.platform.TokenCipher;
import dev.openbrain.settings.EncryptionKeyProvider;
import dev.openbrain.settings.Setting;
import dev.openbrain.settings.application.port.SettingsStore;
import java.util.Base64;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * {@code app_setting} JDBC repository. Secret settings are sealed with {@link TokenCipher} in the form
 * {@code v1:<keyId>:<base64-nonce>:<base64-ciphertext>} before hitting PostgreSQL.
 */
@Repository
class JdbcSettingsStore implements SettingsStore {

    private static final String FORMAT_PREFIX = "v1:";
    private static final Logger log = LoggerFactory.getLogger(JdbcSettingsStore.class);

    private final JdbcClient jdbc;
    private final TokenCipher cipher;

    @Autowired
    JdbcSettingsStore(JdbcClient jdbc, EncryptionKeyProvider keys) {
        this(jdbc, keys.cipher());
    }

    JdbcSettingsStore(JdbcClient jdbc, TokenCipher cipher) {
        this.jdbc = jdbc;
        this.cipher = cipher;
    }

    @Override
    public Map<Setting, String> loadAll() {
        Map<Setting, String> result = new EnumMap<>(Setting.class);
        jdbc.sql("select key, value, encrypted from app_setting")
                .query(rs -> {
                    String key = Objects.requireNonNull(rs.getString("key"));
                    String stored = Objects.requireNonNull(rs.getString("value"));
                    boolean encrypted = rs.getBoolean("encrypted");
                    Setting setting;
                    try {
                        setting = Setting.valueOf(key);
                    } catch (IllegalArgumentException unknown) {
                        log.warn("Ignoring unknown setting key in app_setting: {}", key);
                        return;
                    }
                    String plain = encrypted ? cipher.decrypt(decode(stored)) : stored;
                    result.put(setting, plain);
                });
        return Map.copyOf(result);
    }

    @Override
    public void upsert(Setting s, String plainValue) {
        boolean encrypted = s.secret();
        String stored = encrypted ? encode(cipher.encrypt(plainValue)) : plainValue;
        jdbc.sql("""
                        insert into app_setting (key, value, encrypted, updated_at)
                        values (?, ?, ?, now())
                        on conflict (key) do update set
                            value = excluded.value,
                            encrypted = excluded.encrypted,
                            updated_at = now()
                        """)
                .params(s.name(), stored, encrypted)
                .update();
    }

    private static String encode(EncryptedToken token) {
        Base64.Encoder b64 = Base64.getEncoder();
        return FORMAT_PREFIX
                + token.keyId()
                + ":"
                + b64.encodeToString(token.nonce())
                + ":"
                + b64.encodeToString(token.cipherText());
    }

    private static EncryptedToken decode(String encoded) {
        if (!encoded.startsWith(FORMAT_PREFIX)) {
            throw new IllegalStateException("Unsupported encrypted setting format");
        }
        String rest = encoded.substring(FORMAT_PREFIX.length());
        int firstColon = rest.indexOf(':');
        int secondColon = firstColon < 0 ? -1 : rest.indexOf(':', firstColon + 1);
        if (firstColon <= 0 || secondColon <= firstColon + 1 || secondColon >= rest.length() - 1) {
            throw new IllegalStateException("Malformed encrypted setting payload");
        }
        Base64.Decoder b64 = Base64.getDecoder();
        String keyId = rest.substring(0, firstColon);
        byte[] nonce = b64.decode(rest.substring(firstColon + 1, secondColon));
        byte[] cipherText = b64.decode(rest.substring(secondColon + 1));
        return new EncryptedToken(keyId, nonce, cipherText);
    }
}
