package dev.openbrain.catalog;

import dev.openbrain.catalog.application.LoadCatalog;
import dev.openbrain.catalog.application.SyncSourcesTable;
import dev.openbrain.catalog.application.port.SourceRegistry;
import java.nio.file.Path;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Loads the central configuration from the file named by {@code OPEN_BRAIN_CONFIG} and aligns the {@code source}
 * table with it. An invalid file fails the application start.
 */
@Configuration(proxyBeanMethods = false)
class CatalogConfig {

    @Bean
    SyncSourcesTable syncSourcesTable(SourceRegistry registry) {
        return new SyncSourcesTable(registry);
    }

    @Bean
    @ConditionalOnExpression("!'${open-brain.config:}'.isEmpty()")
    Catalog catalog(@Value("${open-brain.config}") Path file, SyncSourcesTable sync) {
        return sync.sync(new LoadCatalog().load(file, System.getenv()));
    }
}
