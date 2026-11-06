package dev.openbrain.drift.domain;

import dev.openbrain.catalog.SourceId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * Everything a verdict may cite: the change itself, the vault sections that were shown to the model (several
 * sections of one note are kept side by side under the same key) and the vault area that was actually searched.
 */
public final class EvidenceSources {
    private final SourceRefKey change;
    private final @Nullable SourceId searchedSource;
    private final List<String> searchedPaths;
    private final Map<SourceRefKey, Text> texts = new LinkedHashMap<>();

    public EvidenceSources(SourceRefKey change, String changeCommit, String changeText,
            @Nullable SourceId searchedSource, List<String> searchedPaths) {
        this.change = change;
        this.searchedSource = searchedSource;
        this.searchedPaths = List.copyOf(searchedPaths);
        add(change, changeCommit, changeText);
    }

    /** Adds one section; sections of the same source/path/ref are all kept, none overwrites another. */
    public EvidenceSources add(SourceRefKey key, String commit, String text) {
        Text existing = texts.get(key);
        if (existing == null) {
            texts.put(key, new Text(commit, new ArrayList<>(List.of(text))));
        } else {
            existing.sections().add(text);
        }
        return this;
    }

    public SourceRefKey change() { return change; }
    public @Nullable SourceId searchedSource() { return searchedSource; }
    public List<String> searchedPaths() { return searchedPaths; }
    @Nullable Text text(SourceRefKey key) { return texts.get(key); }

    record Text(String commit, List<String> sections) {}
}
