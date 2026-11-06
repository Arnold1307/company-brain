package dev.openbrain.knowledge.application;

import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.knowledge.DocumentType;
import dev.openbrain.knowledge.LinkInput;
import dev.openbrain.knowledge.domain.Freshness;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/** A document of the active snapshot as a reader sees it. {@code commit} is the snapshot's commit. */
public record DocumentView(
        SourceId source,
        String path,
        RefKind ref,
        DocumentType type,
        String title,
        Map<String, Object> frontmatter,
        List<String> tags,
        List<Section> sections,
        List<Link> links,
        String commit,
        String lastCommit,
        String lastAuthor,
        Freshness freshness) {

    public DocumentView {
        frontmatter = Map.copyOf(frontmatter);
        tags = List.copyOf(tags);
        sections = List.copyOf(sections);
        links = List.copyOf(links);
    }

    public record Section(List<String> headingPath, String anchor, String text) {
        public Section {
            headingPath = List.copyOf(headingPath);
        }
    }

    public record Link(
            String target,
            @Nullable String heading,
            @Nullable String alias,
            boolean embed,
            LinkInput.Status status,
            @Nullable String targetPath) {}
}
