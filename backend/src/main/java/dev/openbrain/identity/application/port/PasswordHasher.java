package dev.openbrain.identity.application.port;

/** Hashes passwords with Argon2id. Inputs are normalized by the caller (see PasswordPolicy.normalize). */
public interface PasswordHasher {

    String hash(String password);

    boolean matches(String password, String hash);
}
