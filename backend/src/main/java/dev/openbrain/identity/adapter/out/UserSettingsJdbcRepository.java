package dev.openbrain.identity.adapter.out;

import dev.openbrain.identity.UserId;
import dev.openbrain.identity.UserSettings;
import dev.openbrain.identity.WorkStyle;
import dev.openbrain.identity.application.port.UserSettingsRepository;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class UserSettingsJdbcRepository implements UserSettingsRepository {
    private final JdbcClient jdbc;

    UserSettingsJdbcRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<UserSettings> find(UserId user) {
        return jdbc.sql("select user_id, onboarding_step, onboarding_done, work_style, uses_obsidian, notify_by_email from user_settings where user_id = ?")
                .param(user.value())
                .query((rs, n) -> new UserSettings(
                        new UserId(rs.getLong("user_id")),
                        rs.getInt("onboarding_step"),
                        rs.getBoolean("onboarding_done"),
                        WorkStyle.valueOf(rs.getString("work_style")),
                        rs.getBoolean("uses_obsidian"),
                        rs.getBoolean("notify_by_email")))
                .optional();
    }

    @Override
    public UserSettings save(UserSettings settings) {
        jdbc.sql("""
                        insert into user_settings (user_id, onboarding_step, onboarding_done, work_style, uses_obsidian, notify_by_email)
                        values (?, ?, ?, ?, ?, ?)
                        on conflict (user_id) do update set onboarding_step = excluded.onboarding_step,
                            onboarding_done = excluded.onboarding_done, work_style = excluded.work_style,
                            uses_obsidian = excluded.uses_obsidian, notify_by_email = excluded.notify_by_email
                        """)
                .params(settings.userId().value(), settings.step(), settings.completed(), settings.workStyle().name(),
                        settings.usesObsidian(), settings.notifyByEmail())
                .update();
        return settings;
    }

    @Override
    public boolean notifyByEmail(UserId user) {
        return find(user).map(UserSettings::notifyByEmail).orElse(false);
    }
}
