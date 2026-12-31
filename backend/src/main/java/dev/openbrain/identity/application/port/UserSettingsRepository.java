package dev.openbrain.identity.application.port;

import dev.openbrain.identity.UserId;
import dev.openbrain.identity.UserSettings;
import java.util.Optional;

public interface UserSettingsRepository {
    Optional<UserSettings> find(UserId user);

    UserSettings save(UserSettings settings);

    boolean notifyByEmail(UserId user);
}
