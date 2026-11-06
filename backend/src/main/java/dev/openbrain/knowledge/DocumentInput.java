package dev.openbrain.knowledge;

import dev.openbrain.catalog.CommitSha;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * One document to store in a snapshot. Lives in the root package of {@code knowledge} so that {@code ingestion} can
 * fill it from its parsed document and repository file without a dependency cycle.
 */
public record DocumentInput(
        String path,
        DocumentType type,
        String title,
        Map<String, Object> frontmatter,
        List<String> tags,
        List<LinkInput> links,
        List<SectionInput> sections,
        CommitSha lastCommit,
        Instant lastChangedAt,
        String lastAuthor) {

    public DocumentInput {
        frontmatter = Map.copyOf(frontmatter);
        tags = List.copyOf(tags);
        links = List.copyOf(links);
        sections = List.copyOf(sections);
    }
}
