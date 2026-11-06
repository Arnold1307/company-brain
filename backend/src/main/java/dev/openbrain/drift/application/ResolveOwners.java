package dev.openbrain.drift.application;

import dev.openbrain.catalog.Catalog;
import dev.openbrain.catalog.ProjectSource;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.identity.AccessScopeResolver;
import dev.openbrain.knowledge.application.DocumentView;
import dev.openbrain.knowledge.application.ReadDocument;
import dev.openbrain.platform.StatusContributor;
import dev.openbrain.platform.StatusNote;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;

/** Resolves explicit note owners and configured project defaults without changing source access rules. */
@Component
public final class ResolveOwners implements StatusContributor {
    private static final Pattern USERNAME = Pattern.compile("[A-Za-z0-9_.-]{1,100}");
    private static final AntPathMatcher PATHS = new AntPathMatcher();
    private final Catalog catalog;
    private final ReadDocument documents;
    private final AccessScopeResolver scopes;

    public ResolveOwners(Catalog catalog, ReadDocument documents, AccessScopeResolver scopes) {
        this.catalog = catalog;
        this.documents = documents;
        this.scopes = scopes;
    }

    public List<String> forSources(Collection<SourceFile> files) {
        Set<String> owners = new LinkedHashSet<>();
        for (SourceFile file : files) owners.addAll(resolve(file));
        return owners.stream().sorted(String.CASE_INSENSITIVE_ORDER).toList();
    }

    @Override
    public List<StatusNote> notes() {
        List<StatusNote> notes = new ArrayList<>();
        notes.addAll(noOwnerNotes(catalog.vault().id(), catalog.vaultSettings().defaultOwners()));
        for (ProjectSource project : catalog.projects()) notes.addAll(noOwnerNotes(project.ref().id(), project.owners()));
        return List.copyOf(notes);
    }

    private List<String> resolve(SourceFile file) {
        if (file.source().equals(catalog.vault().id())) {
            ProjectSource project = projectForVaultPath(file.path());
            List<String> owners = new ArrayList<>();
            if (project != null) owners.addAll(clean(project.owners()));
            if (project == null) {
                owners.addAll(clean(catalog.vaultSettings().defaultOwners()));
                return dedupe(owners);
            }
            try {
                DocumentView view = documents.read(scopes.forBackgroundDrift(project.ref().id(), catalog.vault().id()),
                        file.source(), file.path(), null);
                List<String> noteOwners = frontmatterOwners(view.frontmatter());
                owners.addAll(noteOwners.isEmpty() ? clean(catalog.vaultSettings().defaultOwners()) : noteOwners);
            } catch (RuntimeException ignored) {
                // An unavailable note falls back to configured defaults without broadening read scope.
                owners.addAll(clean(catalog.vaultSettings().defaultOwners()));
            }
            return dedupe(owners);
        }
        return catalog.projects().stream().filter(p -> p.ref().id().equals(file.source()))
                .findFirst().map(p -> dedupe(clean(p.owners()))).orElse(List.of());
    }

    private @Nullable ProjectSource projectForVaultPath(String path) {
        String normalized = path.replace('\\', '/');
        return catalog.projects().stream().filter(project -> project.vaultPaths().stream()
                .map(prefix -> prefix.replace('\\', '/'))
                .anyMatch(pattern -> PATHS.match(pattern, normalized)
                        || (!pattern.contains("*") && !pattern.contains("?") && !pattern.contains("[")
                                && PATHS.match(pattern.endsWith("/") ? pattern + "**" : pattern + "/**", normalized))))
                .findFirst().orElse(null);
    }

    private static List<String> frontmatterOwners(Map<String, Object> frontmatter) {
        Object value = frontmatter.get("owner");
        if (value instanceof String s) return valid(s) ? List.of(s.trim()) : List.of();
        if (value instanceof List<?> list && !list.isEmpty() && list.stream().allMatch(v -> v instanceof String s && valid(s)))
            return list.stream().map(String.class::cast).map(String::trim).toList();
        return List.of();
    }

    private static boolean valid(String value) {
        return USERNAME.matcher(value.trim()).matches();
    }

    private static List<String> clean(List<String> values) {
        return values.stream().filter(ResolveOwners::valid).map(String::trim).toList();
    }

    private static List<String> dedupe(List<String> values) {
        Map<String, String> unique = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        values.forEach(value -> unique.putIfAbsent(value, value));
        return List.copyOf(unique.values());
    }

    private static List<StatusNote> noOwnerNotes(SourceId source, List<String> owners) {
        return clean(owners).isEmpty()
                ? List.of(new StatusNote(source, "drift", "Keine Verantwortlichen konfiguriert"))
                : List.of();
    }
}
