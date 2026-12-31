package dev.openbrain.catalog.application;

import dev.openbrain.catalog.CatalogHolder;
import dev.openbrain.catalog.SourceKind;
import dev.openbrain.catalog.StoredSource;
import dev.openbrain.catalog.application.port.SourceRegistry;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * Validates and persists the knowledge base (VAULT) and code project sources in the {@code source} table, deactivating
 * removed sources and reloading {@link CatalogHolder}.
 */
public class SaveSources {

    public record VaultInput(String path, @Nullable String mainBranch, @Nullable List<String> defaultOwners) {
        public VaultInput(String path, @Nullable String mainBranch) {
            this(path, mainBranch, null);
        }
    }

    public record ProjectInput(
            String path,
            @Nullable String displayName,
            @Nullable String developBranch,
            String liveBranch,
            @Nullable List<String> docs,
            @Nullable String changelog,
            @Nullable String readme,
            @Nullable List<String> codePaths,
            @Nullable List<String> owners) {

        public ProjectInput(
                String path,
                @Nullable String displayName,
                @Nullable String developBranch,
                String liveBranch,
                @Nullable List<String> docs,
                @Nullable String changelog,
                @Nullable String readme,
                @Nullable List<String> codePaths) {
            this(path, displayName, developBranch, liveBranch, docs, changelog, readme, codePaths, null);
        }

        public ProjectInput(
                String path,
                @Nullable String displayName,
                @Nullable String developBranch,
                String liveBranch,
                @Nullable List<String> docs,
                @Nullable String changelog,
                @Nullable String readme) {
            this(path, displayName, developBranch, liveBranch, docs, changelog, readme, null, null);
        }
    }

    private final SourceRegistry registry;
    private final CatalogHolder catalogHolder;

    public SaveSources(SourceRegistry registry, CatalogHolder catalogHolder) {
        this.registry = registry;
        this.catalogHolder = catalogHolder;
    }

    public void save(@Nullable VaultInput vault, @Nullable List<ProjectInput> projects) {
        if (vault == null || vault.path() == null || vault.path().isBlank()) {
            throw new IllegalArgumentException("Es muss genau eine Wissensbasis gewählt werden.");
        }
        String vaultPath = vault.path().strip();
        String mainBranch =
                vault.mainBranch() == null || vault.mainBranch().isBlank() ? "main" : vault.mainBranch().strip();
        List<StoredSource> existingSources = registry.listActive();

        List<ProjectInput> safeProjects = projects == null ? List.of() : projects;
        for (ProjectInput p : safeProjects) {
            if (p.path() == null || p.path().isBlank()) {
                throw new IllegalArgumentException("Jedes Code-Projekt benötigt einen GitLab-Pfad.");
            }
            if (p.path().strip().equals(vaultPath)) {
                throw new IllegalArgumentException(
                        "Die Wissensbasis kann nicht gleichzeitig als Code-Projekt gewählt werden.");
            }
            String dev =
                    p.developBranch() == null || p.developBranch().isBlank() ? "main" : p.developBranch().strip();
            String live = p.liveBranch() == null ? "" : p.liveBranch().strip();
            if (live.isEmpty()) {
                throw new IllegalArgumentException(
                        "Für Projekt " + p.path().strip() + " muss ein Live-Branch angegeben werden.");
            }
            if (live.equals(dev)) {
                throw new IllegalArgumentException(
                        "Für Projekt " + p.path().strip() + " müssen Entwicklungs- und Live-Branch verschieden sein.");
            }
        }

        List<String> activePaths = new ArrayList<>();
        activePaths.add(vaultPath);
        StoredSource existingVault = findSource(existingSources, SourceKind.VAULT, vaultPath);
        Map<String, Object> vaultConfig = new LinkedHashMap<>();
        vaultConfig.put("mainBranch", mainBranch);
        vaultConfig.put("defaultOwners", configuredOwners(vault.defaultOwners(), existingVault, "defaultOwners"));
        registry.upsert(new SourceRegistry.Entry(SourceKind.VAULT, vaultPath, vaultPath, vaultConfig));

        for (ProjectInput p : safeProjects) {
            String path = p.path().strip();
            activePaths.add(path);
            StoredSource existingProject = findSource(existingSources, SourceKind.PROJECT, path);
            String dev =
                    p.developBranch() == null || p.developBranch().isBlank() ? "main" : p.developBranch().strip();
            String live = p.liveBranch().strip();
            Map<String, Object> cfg = new LinkedHashMap<>();
            cfg.put("developBranch", dev);
            cfg.put("liveBranch", live);
            cfg.put(
                    "docs",
                    p.docs() == null || p.docs().isEmpty() ? List.of("docs/**/*.md") : List.copyOf(p.docs()));
            cfg.put("changelog", p.changelog() == null || p.changelog().isBlank() ? "CHANGELOG.md" : p.changelog().strip());
            cfg.put("readme", p.readme() == null || p.readme().isBlank() ? "README.md" : p.readme().strip());
            List<String> codePaths = p.codePaths() == null
                    ? List.of()
                    : p.codePaths().stream()
                            .filter(s -> s != null && !s.isBlank())
                            .map(String::strip)
                            .toList();
            cfg.put("codePaths", codePaths);
            cfg.put("owners", configuredOwners(p.owners(), existingProject, "owners"));
            String displayName = p.displayName() == null || p.displayName().isBlank() ? path : p.displayName().strip();
            registry.upsert(new SourceRegistry.Entry(SourceKind.PROJECT, path, displayName, cfg));
        }

        registry.deactivateAllExcept(activePaths);
        catalogHolder.reload();
    }

    private static @Nullable StoredSource findSource(List<StoredSource> sources, SourceKind kind, String path) {
        return sources.stream()
                .filter(source -> source.kind() == kind && source.gitlabPath().equals(path))
                .findFirst()
                .orElse(null);
    }

    private static List<String> configuredOwners(
            @Nullable List<String> requested, @Nullable StoredSource existing, String configKey) {
        Object value = requested;
        if (value == null && existing != null) {
            value = existing.config().get(configKey);
        }
        if (!(value instanceof List<?> owners)) {
            return List.of();
        }
        return owners.stream()
                .filter(String.class::isInstance)
                .map(String.class::cast)
                .map(String::strip)
                .filter(owner -> !owner.isEmpty())
                .toList();
    }

    public List<StoredSource> listActive() {
        return registry.listActive();
    }
}
