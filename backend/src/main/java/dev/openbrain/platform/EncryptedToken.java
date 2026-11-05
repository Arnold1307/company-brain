package dev.openbrain.platform;

/** A token encrypted with AES-256-GCM; {@code keyId} names the key that sealed it. */
public record EncryptedToken(String keyId, byte[] nonce, byte[] cipherText) {}
