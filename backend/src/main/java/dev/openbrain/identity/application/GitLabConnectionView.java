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
        boolean canPropose,
        boolean scopesBroad,
        @Nullable String scopeHint) {

    /** Shown when the PAT has the full {@code api} scope. */
    public static final String BROAD_SCOPE_HINT = "Der Zugang hat mehr Rechte als nötig";

    public enum State {
        NOT_CONNECTED,
        CONNECTED,
        /** A PAT is stored, but its expiry date has passed: the person connects again. */
        EXPIRED
    }

    static GitLabConnectionView notConnected() {
        return new GitLabConnectionView(State.NOT_CONNECTED, null, null, null, null, false, false, null);
    }

    static GitLabConnectionView of(Connection c, LocalDate today) {
        State state = PatRules.isExpired(c.expiresAt(), today) ? State.EXPIRED : State.CONNECTED;
        List<String> scopes = c.scopes() == null ? null : c.scopes().stream().sorted().toList();
        boolean broad = PatRules.isBroad(c.scopes());
        return new GitLabConnectionView(
                state,
                c.username(),
                c.name(),
                scopes,
                c.expiresAt(),
                c.canPropose(),
                broad,
                broad ? BROAD_SCOPE_HINT : null);
    }

    public boolean isConnected() {
        return state == State.CONNECTED;
    }
}
