package dev.openbrain.identity.adapter.in;

import dev.openbrain.identity.UserDeactivated;
import dev.openbrain.identity.application.DisconnectGitLab;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * A deactivated account loses its stored PAT at once: the listener runs synchronously inside the deactivation
 * transaction, so both happen together or not at all.
 */
@Component
class GitLabConnectionEvents {

    private final DisconnectGitLab disconnect;

    GitLabConnectionEvents(DisconnectGitLab disconnect) {
        this.disconnect = disconnect;
    }

    @EventListener
    void on(UserDeactivated event) {
        disconnect.disconnect(event.id());
    }
}
