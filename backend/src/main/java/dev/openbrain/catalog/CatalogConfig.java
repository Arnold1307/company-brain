package dev.openbrain.catalog;

import dev.openbrain.catalog.application.BuildCatalog;
import dev.openbrain.catalog.application.LoadCatalog;
import dev.openbrain.catalog.application.SyncSourcesTable;
import dev.openbrain.catalog.application.port.SourceRegistry;
import java.nio.file.Path;
import java.util.Optional;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Provides the runtime {@link CatalogHolder} built from settings and {@code source} rows. When {@code OPEN_BRAIN_CONFIG}
 * is set on an empty installation, imports its sources and non-environment settings once on startup.
 */
@Configuration(proxyBeanMethods = false)
class CatalogConfig {

    @Bean
    SyncSourcesTable syncSourcesTable(SourceRegistry registry) {
        return new SyncSourcesTable(registry);
    }

    @Bean
    dev.openbrain.catalog.application.SaveSources saveSources(SourceRegistry registry, CatalogHolder catalogHolder) {
        return new dev.openbrain.catalog.application.SaveSources(registry, catalogHolder);
    }

    @Bean
    CatalogHolder catalogHolder(
            @Value("${open-brain.config:}") String configPath,
            SyncSourcesTable sync,
            SourceRegistry registry,
            ObjectProvider<EnvSource> env,
            ObjectProvider<CatalogSettings> settingsProvider,
            ApplicationEventPublisher events) {
        EnvSource source = env.getIfAvailable(() -> System::getenv);
        CatalogSettings settings = settingsProvider.getIfAvailable();
        if (!configPath.isBlank()) {
            Catalog yaml = new LoadCatalog().load(Path.of(configPath), source.variables());
            if (settings == null) {
                Catalog synced = sync.sync(yaml);
                CatalogHolder holder = new CatalogHolder(() -> Optional.of(synced), events::publishEvent);
                holder.initSilently();
                return holder;
            }
            settings.applyAuthOverride(yaml.auth().localEnabled());
            if (settings.isDatabaseEmpty() && registry.listActive().isEmpty()) {
                sync.sync(yaml);
            }
            if (settings.isDatabaseEmpty()) {
                settings.importInitialFrom(yaml);
            }
        }
        if (settings == null) {
            return new CatalogHolder(Optional::empty, events::publishEvent);
        }
        BuildCatalog builder = new BuildCatalog();
        CatalogHolder holder =
                new CatalogHolder(() -> builder.build(settings, registry.listActive()), events::publishEvent);
        holder.initSilently();
        return holder;
    }
}
