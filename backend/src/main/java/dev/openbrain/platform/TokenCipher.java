package dev.openbrain.platform;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Encrypts access tokens with AES-256-GCM and a fresh 12-byte nonce per call.
 * Keys come from {@value #ENV_VAR} as {@code id:base64,id:base64}; the first key encrypts, all keys decrypt.
 */
public final class TokenCipher {

    public static final String ENV_VAR = "OPEN_BRAIN_TOKEN_KEYS";

    private static final int NONCE_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final int KEY_BYTES = 32;

    private final SecureRandom random = new SecureRandom();
    private final String activeId;
    private final Map<String, SecretKeySpec> keys;

    private TokenCipher(String activeId, Map<String, SecretKeySpec> keys) {
        this.activeId = activeId;
        this.keys = keys;
    }

    public static TokenCipher fromEnvironment(Map<String, String> env) {
        String spec = env.get(ENV_VAR);
        if (spec == null || spec.isBlank()) {
            throw new IllegalStateException("Environment variable " + ENV_VAR + " is not set");
        }
        Map<String, SecretKeySpec> keys = new LinkedHashMap<>();
        for (String entry : spec.split(",")) {
            int colon = entry.indexOf(':');
            if (colon <= 0 || entry.substring(0, colon).isBlank()) {
                throw invalid("an entry is not in the form id:base64");
            }
            String id = entry.substring(0, colon).trim();
            byte[] raw;
            try {
                raw = Base64.getDecoder().decode(entry.substring(colon + 1).trim());
            } catch (IllegalArgumentException e) {
                throw invalid("key '" + id + "' is not valid base64");
            }
            if (raw.length != KEY_BYTES) {
                throw invalid("key '" + id + "' must be 32 bytes (AES-256)");
            }
            if (keys.put(id, new SecretKeySpec(raw, "AES")) != null) {
                throw invalid("key id '" + id + "' appears twice");
            }
        }
        return new TokenCipher(keys.keySet().iterator().next(), Map.copyOf(keys));
    }

    public static TokenCipher fromKey(String id, byte[] key) {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("Key id must not be blank");
        }
        if (key == null || key.length != KEY_BYTES) {
            throw new IllegalArgumentException("Encryption key '" + id + "' must be 32 bytes (AES-256)");
        }
        String cleanId = id.trim();
        return new TokenCipher(cleanId, Map.of(cleanId, new SecretKeySpec(key.clone(), "AES")));
    }

    private static IllegalStateException invalid(String reason) {
        return new IllegalStateException("Environment variable " + ENV_VAR + " is invalid: " + reason);
    }

    public EncryptedToken encrypt(String plaintext) {
        byte[] nonce = new byte[NONCE_BYTES];
        random.nextBytes(nonce);
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, keys.get(activeId), new GCMParameterSpec(TAG_BITS, nonce));
            cipher.updateAAD(activeId.getBytes(StandardCharsets.UTF_8));
            return new EncryptedToken(activeId, nonce, cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Token encryption failed", e);
        }
    }

    public String decrypt(EncryptedToken token) {
        SecretKeySpec key = keys.get(token.keyId());
        if (key == null) {
            throw new TokenDecryptException("No key with id '" + token.keyId() + "' configured in " + ENV_VAR);
        }
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, token.nonce()));
            cipher.updateAAD(token.keyId().getBytes(StandardCharsets.UTF_8));
            return new String(cipher.doFinal(token.cipherText()), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException e) {
            throw new TokenDecryptException("Token could not be decrypted (wrong key or tampered data)", e);
        }
    }
}
