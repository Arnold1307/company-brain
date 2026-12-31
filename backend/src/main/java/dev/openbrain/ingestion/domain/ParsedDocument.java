package dev.openbrain.ingestion.domain;

import java.util.List;
import java.util.Map;

/** The structured content of one Markdown note. */
public record ParsedDocument(
        String title, Map<String, Object> frontmatter, List<String> tags, List<RawLink> links, List<Section> sections) {}
