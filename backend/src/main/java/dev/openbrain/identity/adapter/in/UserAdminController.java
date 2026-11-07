package dev.openbrain.identity.adapter.in;

import dev.openbrain.identity.CurrentUser;
import dev.openbrain.identity.Role;
import dev.openbrain.identity.UserId;
import dev.openbrain.identity.application.AssignGitLabUsername;
import dev.openbrain.identity.application.IdentityException;
import dev.openbrain.identity.application.Invitation;
import dev.openbrain.identity.application.InviteUser;
import dev.openbrain.identity.application.IssueResetLink;
import dev.openbrain.identity.application.ListUsers;
import dev.openbrain.identity.application.SetAccountStatus;
import dev.openbrain.identity.application.UserPage;
import dev.openbrain.identity.application.UserView;
import dev.openbrain.identity.domain.Account;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Account management for administrators: list, invite, deactivate or reactivate, assign the GitLab username, reset
 * link.
 */
@RestController
@RequestMapping("/api/admin/users")
class UserAdminController {

    private final ListUsers listUsers;
    private final InviteUser inviteUser;
    private final SetAccountStatus setStatus;
    private final IssueResetLink resetLink;
    private final AssignGitLabUsername assignUsername;

    UserAdminController(
            ListUsers listUsers,
            InviteUser inviteUser,
            SetAccountStatus setStatus,
            IssueResetLink resetLink,
            AssignGitLabUsername assignUsername) {
        this.listUsers = listUsers;
        this.inviteUser = inviteUser;
        this.setStatus = setStatus;
        this.resetLink = resetLink;
        this.assignUsername = assignUsername;
    }

    record UserJson(
            long id,
            String email,
            String name,
            String role,
            String status,
            @Nullable String gitlabUsername,
            @Nullable Instant lastLoginAt) {
        static UserJson of(UserView v) {
            return new UserJson(
                    v.id().value(),
                    v.email(),
                    v.name(),
                    v.role().name(),
                    v.status().name(),
                    v.gitlabUsername(),
                    v.lastLoginAt());
        }
    }

    record UserPageJson(List<UserJson> items, int page, int size, long total) {}

    record InviteRequest(@NotNull String email, @NotNull String name, @NotNull Role role) {}

    /** The link is handed over by the administrator. It is a secret until used. */
    record InvitationJson(long id, String email, String name, String role, String status, String link) {}

    /** Exactly one change per call: the status, or the GitLab username (empty removes it). */
    record UpdateRequest(Account.@Nullable Status status, @Nullable String gitlabUsername) {}

    record LinkJson(String link) {}

    @GetMapping
    UserPageJson list(
            CurrentUser user,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        UserPage result = listUsers.list(user, page, size);
        return new UserPageJson(
                result.items().stream().map(UserJson::of).toList(), result.page(), result.size(), result.total());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    InvitationJson invite(CurrentUser user, @Valid @RequestBody InviteRequest body) {
        Invitation invitation = inviteUser.invite(user, body.email(), body.name(), body.role());
        UserJson u = UserJson.of(invitation.user());
        return new InvitationJson(u.id(), u.email(), u.name(), u.role(), u.status(), invitation.link());
    }

    @PatchMapping("/{id}")
    UserJson update(CurrentUser user, @PathVariable long id, @RequestBody UpdateRequest body) {
        Account.Status status = body.status();
        String gitlabUsername = body.gitlabUsername();
        if (status != null && gitlabUsername == null) {
            return UserJson.of(setStatus.set(user, new UserId(id), status));
        }
        if (status == null && gitlabUsername != null) {
            return UserJson.of(assignUsername.assign(user, new UserId(id), gitlabUsername));
        }
        throw new IdentityException(IdentityException.Code.STATUS_INVALID);
    }

    @PostMapping("/{id}/reset-link")
    LinkJson resetLink(CurrentUser user, @PathVariable long id) {
        return new LinkJson(resetLink.issue(user, new UserId(id)));
    }
}
