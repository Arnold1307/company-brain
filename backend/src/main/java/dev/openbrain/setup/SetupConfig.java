package dev.openbrain.setup;

import dev.openbrain.catalog.CatalogHolder;
import dev.openbrain.identity.application.port.AccountRepository;
import dev.openbrain.settings.Setting;
import dev.openbrain.settings.Settings;
import java.time.Clock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;

/**
 * Wires {@link SetupState} and {@link SetupCode} and prints the one-time setup code to stdout on startup when setup is
 * required.
 */
@Configuration(proxyBeanMethods = false)
class SetupConfig {

    @Bean
    SetupState setupState(
            Settings settings,
            AccountRepository accounts,
            CatalogHolder catalogHolder,
            @Value("${open-brain.config:}") String configPath) {
        return new SetupState(settings, accounts, catalogHolder, !configPath.isBlank());
    }

    @Bean
    SetupCode setupCode(Clock clock) {
        return new SetupCode(clock);
    }

    @Bean
    dev.openbrain.setup.application.CompleteSetup completeSetup(
            SetupCode setupCode,
            dev.openbrain.identity.application.CreateFirstAdmin createFirstAdmin,
            dev.openbrain.catalog.application.SaveSources saveSources) {
        return new dev.openbrain.setup.application.CompleteSetup(setupCode, createFirstAdmin, saveSources);
    }

    @Bean
    dev.openbrain.setup.application.ListGitLabProjects listGitLabProjects(
            dev.openbrain.identity.application.port.PatGateway gitlab,
            dev.openbrain.settings.application.SettingsService settings,
            Clock clock) {
        return new dev.openbrain.setup.application.ListGitLabProjects(gitlab, settings, clock);
    }

    @Bean
    dev.openbrain.setup.application.ProbeAi probeAi(
            tools.jackson.databind.json.JsonMapper json,
            dev.openbrain.settings.application.SettingsService settings,
            SetupState setupState,
            SetupCode setupCode,
            dev.openbrain.platform.ai.OpenBrainGatewayHeaders gatewayHeaders) {
        return new dev.openbrain.setup.application.ProbeAi(
                json, settings, setupState, setupCode, gatewayHeaders);
    }

    @Bean
    SetupStartupBanner setupStartupBanner(SetupState setupState, SetupCode setupCode, Settings settings) {
        return new SetupStartupBanner(setupState, setupCode, settings);
    }

    static class SetupStartupBanner {
        private final SetupState setupState;
        private final SetupCode setupCode;
        private final Settings settings;

        SetupStartupBanner(SetupState setupState, SetupCode setupCode, Settings settings) {
            this.setupState = setupState;
            this.setupCode = setupCode;
            this.settings = settings;
        }

        @EventListener(ApplicationReadyEvent.class)
        @SuppressWarnings("SystemOut")
        public void onReady() {
            if (setupState.required()) {
                String baseUrl = settings.value(Setting.PUBLIC_URL)
                        .filter(u -> !u.isBlank())
                        .orElse("http://localhost:8080");
                if (baseUrl.endsWith("/")) {
                    baseUrl = baseUrl.substring(0, baseUrl.length() - 1);
                }
                System.out.println("Einrichtungscode: " + setupCode.formatted() + " – öffne " + baseUrl + "/einrichtung");
            }
        }
    }
}
