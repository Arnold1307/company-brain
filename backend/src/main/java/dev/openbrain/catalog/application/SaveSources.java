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

    public record VaultInput(String path, @Nullable String mainBranch) {}

    public record ProjectInput(
            String path,
            @Nullable String displayName,
            @Nullable String developBranch,
            String liveBranch,
            @Nullable List<String> docs,
            @Nullable String changelog,
            @Nullable String readme,
            @Nullable List<String> codePaths) {

        public ProjectInput(
                String path,
                @Nullable String displayName,
                @Nullable String developBranch,
                String liveBranch,
                @Nullable List<String> docs,
                @Nullable String changelog,
                @Nullable String readme) {
            this(path, displayName, developBranch, liveBranch, docs, changelog, readme, null);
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
        registry.upsert(new SourceRegistry.Entry(
                SourceKind.VAULT, vaultPath, vaultPath, Map.of("mainBranch", mainBranch)));

        for (ProjectInput p : safeProjects) {
            String path = p.path().strip();
            activePaths.add(path);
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
            String displayName = p.displayName() == null || p.displayName().isBlank() ? path : p.displayName().strip();
            registry.upsert(new SourceRegistry.Entry(SourceKind.PROJECT, path, displayName, cfg));
        }

        registry.deactivateAllExcept(activePaths);
        catalogHolder.reload();
    }

    public List<StoredSource> listActive() {
        return registry.listActive();
    }
}
