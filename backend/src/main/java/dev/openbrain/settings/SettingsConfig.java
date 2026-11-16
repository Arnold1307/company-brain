package dev.openbrain.settings;

import dev.openbrain.catalog.EnvSource;
import dev.openbrain.settings.application.SettingsService;
import dev.openbrain.settings.application.port.SettingsStore;
import java.nio.file.Path;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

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
}
