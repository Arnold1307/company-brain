package dev.openbrain.identity.application;

import dev.openbrain.identity.application.port.GitLabConnections.Connection;
import dev.openbrain.identity.domain.PatRules;
import java.time.LocalDate;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * The GitLab connection as the person sees it. Never the PAT. {@code scopes} and {@code expiresAt} are null when GitLab
 * did not tell them.
 */
public record GitLabConnectionView(
        State state,
        @Nullable String username,
        @Nullable String name,
        @Nullable List<String> scopes,
        @Nullable LocalDate expiresAt,
        boolean canPropose) {

    public enum State {
        NOT_CONNECTED,
        CONNECTED,
        /** A PAT is stored, but its expiry date has passed: the person connects again. */
        EXPIRED
    }

    static GitLabConnectionView notConnected() {
        return new GitLabConnectionView(State.NOT_CONNECTED, null, null, null, null, false);
    }

    static GitLabConnectionView of(Connection c, LocalDate today) {
        State state = PatRules.isExpired(c.expiresAt(), today) ? State.EXPIRED : State.CONNECTED;
        List<String> scopes = c.scopes() == null ? null : c.scopes().stream().sorted().toList();
        return new GitLabConnectionView(state, c.username(), c.name(), scopes, c.expiresAt(), c.canPropose());
    }

    public boolean isConnected() {
        return state == State.CONNECTED;
    }
}
