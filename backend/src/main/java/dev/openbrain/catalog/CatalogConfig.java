package dev.openbrain.catalog;

import dev.openbrain.catalog.application.LoadCatalog;
import dev.openbrain.catalog.application.SyncSourcesTable;
import dev.openbrain.catalog.application.port.SourceRegistry;
import java.nio.file.Path;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Loads the central configuration from the file named by {@code OPEN_BRAIN_CONFIG} and aligns the {@code source}
 * table with it. A missing or invalid file fails the application start.
 */
@Configuration(proxyBeanMethods = false)
class CatalogConfig {

    @Bean
    SyncSourcesTable syncSourcesTable(SourceRegistry registry) {
        return new SyncSourcesTable(registry);
    }

    @Bean
    Catalog catalog(
            @Value("${open-brain.config:}") String configPath,
            SyncSourcesTable sync,
            ObjectProvider<EnvSource> env) {
        if (configPath.isBlank()) {
            throw new InvalidCatalogException(
                    "Environment variable OPEN_BRAIN_CONFIG is not set: it must name the central configuration file");
        }
        EnvSource source = env.getIfAvailable(() -> System::getenv);
        return sync.sync(new LoadCatalog().load(Path.of(configPath), source.variables()));
    }
}
