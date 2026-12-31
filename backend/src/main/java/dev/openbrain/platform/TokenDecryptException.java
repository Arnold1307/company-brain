package dev.openbrain.platform;

/** A stored token could not be decrypted (unknown key, wrong key or tampered data). Never carries token material. */
public class TokenDecryptException extends RuntimeException {

    public TokenDecryptException(String message, Throwable cause) {
        super(message, cause);
    }

    public TokenDecryptException(String message) {
        super(message);
    }
}
