package dev.openbrain.drift.application;

import dev.openbrain.catalog.Catalog;
import dev.openbrain.catalog.CatalogHolder;
import dev.openbrain.catalog.ProjectSource;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.identity.AccessScopeResolver;
import dev.openbrain.knowledge.application.DocumentView;
import dev.openbrain.knowledge.application.ReadDocument;
import dev.openbrain.platform.StatusContributor;
import dev.openbrain.platform.StatusNote;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/** Resolves explicit note owners and configured project defaults without changing source access rules. */
@Component
public final class ResolveOwners implements StatusContributor {
    private static final Pattern USERNAME = Pattern.compile("[A-Za-z0-9_.-]{1,100}");
    private final CatalogHolder catalogHolder;
    private final ReadDocument documents;
    private final AccessScopeResolver scopes;

    public ResolveOwners(CatalogHolder catalogHolder, ReadDocument documents, AccessScopeResolver scopes) {
        this.catalogHolder = catalogHolder;
        this.documents = documents;
        this.scopes = scopes;
    }

    public Set<String> forSources(Collection<SourceFile> files) {
        Set<String> owners = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (SourceFile file : files) {
            owners.addAll(resolve(file));
        }
        return Collections.unmodifiableSet(owners);
    }

    @Override
    public List<StatusNote> notes() {
        Optional<Catalog> maybe = catalogHolder.current();
        if (maybe.isEmpty()) return List.of();
        Catalog catalog = maybe.get();
        List<StatusNote> notes = new ArrayList<>();
        notes.addAll(noOwnerNotes(catalog.vault().id(), catalog.vaultSettings().defaultOwners()));
        for (ProjectSource project : catalog.projects()) {
            notes.addAll(noOwnerNotes(project.ref().id(), project.owners()));
        }
        return List.copyOf(notes);
    }

    private List<String> resolve(SourceFile file) {
        Catalog catalog = catalogHolder.current().orElse(null);
        if (catalog == null) return List.of();
        if (file.source().equals(catalog.vault().id())) {
            if (file.path() != null && !file.path().isBlank()) {
                try {
                    DocumentView view = documents.read(scopes.forVault(catalog.vault().id()),
                            file.source(), file.path(), null);
                    List<String> noteOwners = frontmatterOwners(view.frontmatter());
                    if (!noteOwners.isEmpty()) {
                        return noteOwners;
                    }
                } catch (RuntimeException ignored) {
                    // Fall back to vault defaults if note cannot be read
                }
            }
            return clean(catalog.vaultSettings().defaultOwners());
        }
        return catalog.projects().stream()
                .filter(p -> p.ref().id().equals(file.source()))
                .findFirst()
                .map(p -> clean(p.owners()))
                .orElse(List.of());
    }

    private static List<String> frontmatterOwners(Map<String, Object> frontmatter) {
        if (frontmatter == null) {
            return List.of();
        }
        Object value = frontmatter.get("owner");
        if (value instanceof String s) {
            return valid(s) ? List.of(s.trim()) : List.of();
        }
        if (value instanceof List<?> list && !list.isEmpty()) {
            List<String> validOwners = new ArrayList<>();
            for (Object item : list) {
                if (item instanceof String s && valid(s)) {
                    validOwners.add(s.trim());
                } else {
                    return List.of(); // Invalid entry falls back to default
                }
            }
            return validOwners;
        }
        return List.of();
    }

    private static boolean valid(String value) {
        return value != null && USERNAME.matcher(value.trim()).matches();
    }

    private static List<String> clean(List<String> values) {
        if (values == null) return List.of();
        return values.stream().filter(ResolveOwners::valid).map(String::trim).toList();
    }

    private static List<StatusNote> noOwnerNotes(SourceId source, List<String> owners) {
        return clean(owners).isEmpty()
                ? List.of(new StatusNote(source, "drift", "Keine Verantwortlichen konfiguriert"))
                : List.of();
    }
}

