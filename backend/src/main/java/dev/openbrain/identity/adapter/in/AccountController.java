package dev.openbrain.identity.adapter.in;

import dev.openbrain.identity.CurrentUser;
import dev.openbrain.identity.application.ActivateAccount;
import dev.openbrain.identity.application.ChangePassword;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Setting the password through a one-time link and changing the own password. */
@RestController
@RequestMapping("/api/account")
class AccountController {

    private final ActivateAccount activate;
    private final ChangePassword changePassword;

    AccountController(ActivateAccount activate, ChangePassword changePassword) {
        this.activate = activate;
        this.changePassword = changePassword;
    }

    record ActivateRequest(@NotNull String token, @NotNull String password) {
        @Override
        public String toString() {
            return "ActivateRequest[***]";
        }
    }

    record ChangePasswordRequest(@NotNull String currentPassword, @NotNull String newPassword) {
        @Override
        public String toString() {
            return "ChangePasswordRequest[***]";
        }
    }

    @PostMapping("/activate")
    ResponseEntity<Void> activate(@Valid @RequestBody ActivateRequest body) {
        activate.activate(body.token(), body.password());
        return ResponseEntity.ok().build();
    }

    @PutMapping("/password")
    ResponseEntity<Void> changePassword(
            CurrentUser user, @Valid @RequestBody ChangePasswordRequest body, HttpServletRequest request) {
        HttpSession session = request.getSession();
        changePassword.change(user, session.getId(), body.currentPassword(), body.newPassword());
        // The kept session gets a new id: an id that leaked before the change is worthless afterwards.
        request.changeSessionId();
        return ResponseEntity.noContent().build();
    }
}
