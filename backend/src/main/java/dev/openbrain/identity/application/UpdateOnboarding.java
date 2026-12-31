package dev.openbrain.identity.application;

import dev.openbrain.identity.CurrentUser;
import dev.openbrain.identity.GitLabConnectionRequired;
import dev.openbrain.identity.UserSettings;
import dev.openbrain.identity.WorkStyle;
import dev.openbrain.identity.application.port.UserSettingsRepository;
import dev.openbrain.identity.application.IdentityException.Code;
import org.jspecify.annotations.Nullable;

/** Reads and updates a person's onboarding preferences without changing their access scope. */
public class UpdateOnboarding {
    public record Patch(
            @Nullable Integer step,
            @Nullable Boolean completed,
            @Nullable WorkStyle workStyle,
            @Nullable Boolean usesObsidian,
            @Nullable Boolean notifyByEmail) {}

    private final UserSettingsRepository settings;
    private final ShowGitLabConnection gitlab;

    public UpdateOnboarding(UserSettingsRepository settings, ShowGitLabConnection gitlab) {
        this.settings = settings;
        this.gitlab = gitlab;
    }

    public UserSettings get(CurrentUser user) {
        return settings.find(user.id()).orElseGet(() -> defaults(user.id()));
    }

    public UserSettings patch(CurrentUser user, Patch patch) {
        UserSettings old = get(user);
        int step = patch.step() == null ? old.step() : patch.step();
        if (step < 1 || step > 5) {
            throw new IdentityException(Code.STATUS_INVALID);
        }
        boolean connected = gitlab.show(user.id()).isConnected();
        if (step > 2 && !connected) {
            throw new GitLabConnectionRequired();
        }
        boolean completed = patch.completed() == null ? old.completed() : patch.completed();
        if (completed && !connected) {
            throw new GitLabConnectionRequired();
        }
        return settings.save(new UserSettings(
                user.id(), step, completed,
                patch.workStyle() == null ? old.workStyle() : patch.workStyle(),
                patch.usesObsidian() == null ? old.usesObsidian() : patch.usesObsidian(),
                patch.notifyByEmail() == null ? old.notifyByEmail() : patch.notifyByEmail()));
    }

    private static UserSettings defaults(dev.openbrain.identity.UserId user) {
        return new UserSettings(user, 1, false, WorkStyle.BUSINESS, false, false);
    }
}
