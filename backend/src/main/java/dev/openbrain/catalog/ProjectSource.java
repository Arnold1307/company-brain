package dev.openbrain.catalog;

import java.util.List;

public record ProjectSource(
        SourceRef ref,
        String displayName,
        String developBranch,
        String liveBranch,
        String changelog,
        String readme,
        List<String> docs,
        List<String> vaultPaths,
        List<String> driftIgnorePaths,
        List<String> owners,
        List<String> codePaths) {

    public ProjectSource {
        docs = List.copyOf(docs);
        vaultPaths = List.copyOf(vaultPaths);
        driftIgnorePaths = List.copyOf(driftIgnorePaths);
        owners = List.copyOf(owners);
        codePaths = List.copyOf(codePaths);
    }

    public ProjectSource(
            SourceRef ref,
            String displayName,
            String developBranch,
            String liveBranch,
            String changelog,
            String readme,
            List<String> docs,
            List<String> vaultPaths,
            List<String> driftIgnorePaths,
            List<String> owners) {
        this(ref, displayName, developBranch, liveBranch, changelog, readme, docs, vaultPaths, driftIgnorePaths, owners, List.of());
    }

    public ProjectSource(
            SourceRef ref,
            String displayName,
            String developBranch,
            String liveBranch,
            String changelog,
            String readme,
            List<String> docs,
            List<String> vaultPaths,
            List<String> driftIgnorePaths) {
        this(ref, displayName, developBranch, liveBranch, changelog, readme, docs, vaultPaths, driftIgnorePaths, List.of(), List.of());
    }
}
