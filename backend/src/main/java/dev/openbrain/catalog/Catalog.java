package dev.openbrain.catalog;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** The sources and settings from the central configuration. Immutable. */
public record Catalog(
        SourceRef vault,
        VaultSettings vaultSettings,
        List<ProjectSource> projects,
        AiSettings ai,
        GitLabSettings gitlab,
        AuthSettings auth) {

    public Catalog {
        projects = List.copyOf(projects);
    }

    public Optional<SourceRef> byGitlabPath(String path) {
        return allRefs().stream().filter(ref -> ref.project().equals(path)).findFirst();
    }

    public Optional<SourceRef> byId(SourceId id) {
        return allRefs().stream().filter(ref -> ref.id().equals(id)).findFirst();
    }

    /** Returns a copy whose sources carry the stored ids, keyed by GitLab path. */
    public Catalog withIds(Map<String, SourceId> idsByPath) {
        List<ProjectSource> updated = new ArrayList<>();
        for (ProjectSource p : projects) {
            updated.add(new ProjectSource(
                    withId(p.ref(), idsByPath),
                    p.displayName(),
                    p.developBranch(),
                    p.liveBranch(),
                    p.changelog(),
                    p.readme(),
                    p.docs(),
                    p.vaultPaths(),
                    p.driftIgnorePaths(),
                    p.owners(),
                    p.codePaths()));
        }
        return new Catalog(withId(vault, idsByPath), vaultSettings, updated, ai, gitlab, auth);
    }

    private static SourceRef withId(SourceRef ref, Map<String, SourceId> idsByPath) {
        SourceId id = idsByPath.get(ref.project());
        return id == null ? ref : new SourceRef(id, ref.kind(), ref.project());
    }

    private List<SourceRef> allRefs() {
        List<SourceRef> refs = new ArrayList<>();
        refs.add(vault);
        projects.forEach(p -> refs.add(p.ref()));
        return refs;
    }
}
