package dev.openbrain.catalog.application;

import dev.openbrain.catalog.Catalog;
import dev.openbrain.catalog.ProjectSource;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.catalog.SourceKind;
import dev.openbrain.catalog.VaultSettings;
import dev.openbrain.catalog.application.port.SourceRegistry;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Aligns the {@code source} table with the configuration: upsert by GitLab path. Sources removed from the
 * configuration become inactive and therefore drop out of every access scope.
 */
public class SyncSourcesTable {

    private final SourceRegistry registry;

    public SyncSourcesTable(SourceRegistry registry) {
        this.registry = registry;
    }

    /** Synchronizes the table and returns the catalog carrying the stored ids. */
    public Catalog sync(Catalog catalog) {
        Map<String, SourceId> ids = new LinkedHashMap<>();
        VaultSettings vault = catalog.vaultSettings();
        String vaultPath = catalog.vault().project();
        Map<String, Object> vaultConfig = new LinkedHashMap<>();
        vaultConfig.put("mainBranch", vault.mainBranch());
        vaultConfig.put("include", vault.include());
        vaultConfig.put("exclude", vault.exclude());
        vaultConfig.put("proposalFolder", vault.proposalFolder());
        vaultConfig.put("defaultOwners", vault.defaultOwners());
        ids.put(vaultPath, registry.upsert(new SourceRegistry.Entry(SourceKind.VAULT, vaultPath, vaultPath, vaultConfig)));
        for (ProjectSource p : catalog.projects()) {
            ids.put(
                    p.ref().project(),
                    registry.upsert(new SourceRegistry.Entry(
                            SourceKind.PROJECT, p.ref().project(), p.displayName(), projectConfig(p))));
        }
        registry.deactivateAllExcept(ids.keySet());
        return catalog.withIds(ids);
    }

    private static Map<String, Object> projectConfig(ProjectSource p) {
        Map<String, Object> config = new LinkedHashMap<>();
        config.put("developBranch", p.developBranch());
        config.put("liveBranch", p.liveBranch());
        config.put("changelog", p.changelog());
        config.put("readme", p.readme());
        config.put("docs", p.docs());
        config.put("vaultPaths", p.vaultPaths());
        config.put("driftIgnorePaths", p.driftIgnorePaths());
        config.put("owners", p.owners());
        config.put("codePaths", p.codePaths());
        return config;
    }
}
