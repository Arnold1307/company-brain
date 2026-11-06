package dev.openbrain.catalog;

import java.util.List;

public record VaultSettings(
        String mainBranch, List<String> include, List<String> exclude, String proposalFolder, List<String> defaultOwners) {

    public VaultSettings {
        include = List.copyOf(include);
        exclude = List.copyOf(exclude);
        defaultOwners = List.copyOf(defaultOwners);
    }

    public VaultSettings(String mainBranch, List<String> include, List<String> exclude, String proposalFolder) {
        this(mainBranch, include, exclude, proposalFolder, List.of());
    }
}
