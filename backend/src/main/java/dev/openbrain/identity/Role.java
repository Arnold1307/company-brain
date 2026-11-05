package dev.openbrain.identity;

/** What an account may do in the system. ADMIN manages accounts; it never grants access to content or other PATs. */
public enum Role {
    USER,
    ADMIN
}
