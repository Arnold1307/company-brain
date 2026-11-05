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
        List<String> driftIgnorePaths) {

    public ProjectSource {
        docs = List.copyOf(docs);
        vaultPaths = List.copyOf(vaultPaths);
        driftIgnorePaths = List.copyOf(driftIgnorePaths);
    }
}
