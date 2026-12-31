package dev.openbrain.identity.adapter.in;

/** Names of what the identity module keeps in the session, besides the Spring Security context. */
final class SessionAttributes {

    static final String USER_ID = "identity.userId";
    static final String ROLE = "identity.role";
    static final String SIGNED_IN_AT = "identity.signedInAt";
    static final String LAST_SEEN_AT = "identity.lastSeenAt";

    /** Request attribute holding the {@link dev.openbrain.identity.CurrentUser} checked by the session filter. */
    static final String CURRENT_USER = "identity.currentUser";

    private SessionAttributes() {}
}
