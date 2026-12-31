package dev.openbrain.identity.adapter.in;

import dev.openbrain.catalog.Catalog;
import dev.openbrain.catalog.CatalogHolder;
import dev.openbrain.catalog.ProjectSource;
import dev.openbrain.catalog.SourceKind;
import dev.openbrain.identity.AccessScope;
import dev.openbrain.identity.CurrentUser;
import dev.openbrain.identity.UserSettings;
import dev.openbrain.identity.application.ShowGitLabConnection;
import dev.openbrain.identity.application.UpdateOnboarding;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class OnboardingController {
    record SettingsJson(int step, boolean completed, String workStyle, boolean usesObsidian, boolean notifyByEmail) {
        static SettingsJson of(UserSettings s) {
            return new SettingsJson(s.step(), s.completed(), s.workStyle().name(), s.usesObsidian(), s.notifyByEmail());
        }
    }
    record SourceJson(long id, String name, String kind, boolean canPropose) {}
    record SourcesJson(List<SourceJson> items) {}

    private final UpdateOnboarding onboarding;
    private final CatalogHolder catalogHolder;
    private final ShowGitLabConnection gitlab;

    OnboardingController(UpdateOnboarding onboarding, CatalogHolder catalogHolder, ShowGitLabConnection gitlab) {
        this.onboarding = onboarding;
        this.catalogHolder = catalogHolder;
        this.gitlab = gitlab;
    }

    @GetMapping("/api/onboarding")
    SettingsJson get(CurrentUser user) {
        return SettingsJson.of(onboarding.get(user));
    }

    @PatchMapping("/api/onboarding")
    SettingsJson patch(CurrentUser user, @RequestBody UpdateOnboarding.Patch body) {
        return SettingsJson.of(onboarding.patch(user, body));
    }

    @GetMapping("/api/me/sources")
    SourcesJson sources(CurrentUser user, AccessScope scope) {
        Catalog catalog = catalogHolder.require();
        boolean canPropose = gitlab.show(user.id()).canPropose();
        List<SourceJson> items = new java.util.ArrayList<>();
        var vault = catalog.vault();
        if (scope.canRead(vault.id())) {
            items.add(new SourceJson(vault.id().value(), "Company Vault", SourceKind.VAULT.name(), false));
        }
        for (ProjectSource project : catalog.projects()) {
            if (scope.canRead(project.ref().id())) {
                items.add(new SourceJson(project.ref().id().value(), project.displayName(), SourceKind.PROJECT.name(), canPropose));
            }
        }
        return new SourcesJson(List.copyOf(items));
    }
}
