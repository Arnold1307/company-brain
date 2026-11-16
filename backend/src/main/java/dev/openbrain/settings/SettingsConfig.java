package dev.openbrain.settings;

import dev.openbrain.catalog.CatalogHolder;
import dev.openbrain.catalog.CatalogSettings;
import dev.openbrain.catalog.EnvSource;
import dev.openbrain.settings.application.SettingsService;
import dev.openbrain.settings.application.port.SettingsStore;
import java.nio.file.Path;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;

@Configuration(proxyBeanMethods = false)
class SettingsConfig {

    @Bean
    EncryptionKeyProvider encryptionKeyProvider(
            ObjectProvider<EnvSource> env, @Value("${open-brain.data-dir:./data}") Path dataDir) {
        return new EncryptionKeyProvider(env.getIfAvailable(() -> System::getenv), dataDir);
    }

    @Bean
    SettingsService settingsService(
            SettingsStore store, ObjectProvider<EnvSource> env, ApplicationEventPublisher events) {
        return new SettingsService(store, env.getIfAvailable(() -> System::getenv), events);
    }

    @Bean
    CatalogSettings catalogSettings(SettingsService settings, SettingsStore store) {
        return new SettingsCatalogBridge(settings, store);
    }

    @Bean
    SettingsCatalogReloader settingsCatalogReloader(ObjectProvider<CatalogHolder> holder) {
        return new SettingsCatalogReloader(holder);
    }

    static final class SettingsCatalogReloader {
        private final ObjectProvider<CatalogHolder> holder;

        SettingsCatalogReloader(ObjectProvider<CatalogHolder> holder) {
            this.holder = holder;
        }

        @EventListener(SettingsChanged.class)
        void onSettingsChanged() {
            holder.ifAvailable(CatalogHolder::reload);
        }
    }
}
