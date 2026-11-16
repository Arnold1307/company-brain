package dev.openbrain.identity.adapter.in;

import dev.openbrain.identity.CurrentUser;
import dev.openbrain.catalog.CatalogHolder;
import dev.openbrain.identity.application.ConnectGitLab;
import dev.openbrain.identity.application.DisconnectGitLab;
import dev.openbrain.identity.application.GitLabConnectionView;
import dev.openbrain.identity.application.ShowGitLabConnection;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The person's own GitLab connection: show, connect with a PAT (checked at GitLab), remove. The PAT is never returned. */
@RestController
@RequestMapping("/api/gitlab-connection")
class GitLabConnectionController {

    private final ShowGitLabConnection show;
    private final ConnectGitLab connect;
    private final DisconnectGitLab disconnect;
    private final CatalogHolder catalogHolder;

    GitLabConnectionController(
            ShowGitLabConnection show,
            ConnectGitLab connect,
            DisconnectGitLab disconnect,
            CatalogHolder catalogHolder) {
        this.show = show;
        this.connect = connect;
        this.disconnect = disconnect;
        this.catalogHolder = catalogHolder;
    }

    record PatRequest(@Nullable String pat) {
        @Override
        public String toString() {
            return "PatRequest[***]";
        }
    }

    record ConnectionJson(
            String state,
            @Nullable String username,
            @Nullable String name,
            @Nullable List<String> scopes,
            @Nullable String expiresAt,
            boolean canPropose,
            boolean scopesBroad,
            @Nullable String scopeHint,
            String baseUrl) {

        static ConnectionJson of(GitLabConnectionView v, String baseUrl) {
            return new ConnectionJson(
                    v.state().name(),
                    v.username(),
                    v.name(),
                    v.scopes(),
                    v.expiresAt() == null ? null : v.expiresAt().toString(),
                    v.canPropose(),
                    v.scopesBroad(),
                    v.scopeHint(),
                    baseUrl);
        }
    }

    @GetMapping
    ConnectionJson current(CurrentUser user) {
        return ConnectionJson.of(show.show(user.id()), catalogHolder.require().gitlab().baseUrl());
    }

    @PutMapping
    ConnectionJson connect(CurrentUser user, @RequestBody PatRequest body) {
        String pat = body.pat();
        return ConnectionJson.of(
                connect.connect(user, pat == null ? "" : pat), catalogHolder.require().gitlab().baseUrl());
    }

    @DeleteMapping
    ResponseEntity<Void> disconnect(CurrentUser user) {
        disconnect.disconnect(user.id());
        return ResponseEntity.noContent().build();
    }
}
