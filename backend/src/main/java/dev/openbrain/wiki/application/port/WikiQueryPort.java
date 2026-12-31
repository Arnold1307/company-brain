package dev.openbrain.wiki.application.port;

import dev.openbrain.catalog.SourceId;
import dev.openbrain.identity.AccessScope;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

public interface WikiQueryPort {
    record ProjectMatch(SourceId id, String gitlabPath) {}

    record SnapshotDoc(
            String sha,
            String latestSha,
            String title,
            Map<String, Object> frontmatter,
            List<SectionRow> sections) {}

    record SectionRow(List<String> headingPath, String anchor, String text) {}

    record DocFileEntry(String path, String title, List<SectionRow> sections) {}

    record SnapshotDocs(String sha, List<DocFileEntry> files) {}

    record SectionWrite(
            List<String> headingPath, String anchor, String text, String contentHash, boolean secretMasked) {}

    record UpsertPageCommand(
            String projectPath,
            String canonicalPagePath,
            String sha,
            String title,
            Map<String, Object> frontmatter,
            List<SectionWrite> sections) {}

    record StoredLocalPage(
            long projectId,
            String projectPath,
            String canonicalPagePath,
            String sha,
            String latestSha,
            String title,
            Map<String, Object> frontmatter,
            List<SectionRow> sections) {}

    Optional<ProjectMatch> findReadableProjectById(AccessScope scope, long id);

    Optional<ProjectMatch> findReadableProjectByPath(AccessScope scope, String gitlabPath);

    Optional<SnapshotDoc> findDocumentAtShaOrActive(
            AccessScope scope, SourceId source, String pagePath, String candidateAltPath, @Nullable String requestedSha);

    Optional<SnapshotDocs> findSnapshotDocsAtSha(AccessScope scope, SourceId source, String sha);

    Optional<StoredLocalPage> findPageUnscoped(
            String projectPath, String pagePath, String candidateAltPath, @Nullable String requestedSha);

    StoredLocalPage upsertLocalPage(UpsertPageCommand command);
}
