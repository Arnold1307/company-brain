package dev.openbrain.setup.adapter.in;

import dev.openbrain.settings.Setting;
import dev.openbrain.settings.SettingSource;
import dev.openbrain.setup.SetupState;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Exposes the setup status under {@code /api/setup}. */
@RestController
@RequestMapping("/api/setup")
class SetupController {

    private final SetupState setupState;

    SetupController(SetupState setupState) {
        this.setupState = setupState;
    }

    record SetupStatusJson(
            boolean required,
            boolean adminExists,
            List<String> missing,
            boolean vaultChosen,
            Map<String, String> sources) {}

    @GetMapping
    SetupStatusJson status() {
        SetupState.SetupStatus s = setupState.status();
        List<String> missing = s.missing().stream().map(Setting::name).sorted().toList();
        Map<String, String> sources = s.sources().entrySet().stream()
                .collect(Collectors.toMap(e -> e.getKey().name(), e -> e.getValue().name()));
        return new SetupStatusJson(setupState.required(), s.adminExists(), missing, s.vaultChosen(), sources);
    }
}
