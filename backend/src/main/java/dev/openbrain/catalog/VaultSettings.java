package dev.openbrain.catalog;

import java.util.List;

public record VaultSettings(String mainBranch, List<String> include, List<String> exclude, String proposalFolder) {

    public VaultSettings {
        include = List.copyOf(include);
        exclude = List.copyOf(exclude);
    }
}
