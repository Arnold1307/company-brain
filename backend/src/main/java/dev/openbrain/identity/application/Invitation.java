package dev.openbrain.identity.application;

/** A new account and its one-time link. The link is a secret: hand it over, never log it. */
public record Invitation(UserView user, String link) {

    @Override
    public String toString() {
        return "Invitation[user=" + user.id().value() + ", link=***]";
    }
}
