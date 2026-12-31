package dev.openbrain.knowledge;

import dev.openbrain.catalog.CommitSha;
import dev.openbrain.catalog.SourceId;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.jdbc.core.JdbcTemplate;

/** Builds documents for the knowledge tests and looks up the ids of the example configuration's sources. */
final class KnowledgeTestData {

    static final Instant CHANGED_AT = Instant.parse("2026-08-01T10:00:00Z");

    private KnowledgeTestData() {}

    static CommitSha sha(int n) {
        return new CommitSha(String.format("%040x", n));
    }

    static SourceId sourceId(JdbcTemplate jdbc, String gitlabPath) {
        Long id = jdbc.queryForObject("select id from source where gitlab_path = ?", Long.class, gitlabPath);
        return new SourceId(Objects.requireNonNull(id));
    }

    static SectionInput section(String heading, String text) {
        return new SectionInput(List.of(heading), heading.toLowerCase(java.util.Locale.ROOT), text, "hash-" + text.hashCode());
    }

    static DocumentInput doc(String path, DocumentType type, String text) {
        return new DocumentInput(
                path, type, title(path), Map.of(), List.of(), List.of(), List.of(section("Start", text)), sha(1),
                CHANGED_AT, "Tina Lang");
    }

    static DocumentInput note(String path, Map<String, Object> frontmatter, List<LinkInput> links) {
        return new DocumentInput(
                path, DocumentType.NOTE, title(path), frontmatter, List.of("fachlich"), links,
                List.of(section("Start", "Inhalt von " + path)), sha(1), CHANGED_AT, "Mara Weber");
    }

    static LinkInput linkTo(String targetPath) {
        return new LinkInput(title(targetPath), null, null, false, LinkInput.Status.RESOLVED, targetPath);
    }

    static LinkInput deadLink(String target) {
        return new LinkInput(target, null, null, false, LinkInput.Status.DEAD, null);
    }

    private static String title(String path) {
        String name = path.substring(path.lastIndexOf('/') + 1);
        return name.endsWith(".md") ? name.substring(0, name.length() - 3) : name;
    }
}
