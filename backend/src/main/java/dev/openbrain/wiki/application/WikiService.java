package dev.openbrain.wiki.application;

import dev.openbrain.identity.AccessScope;
import dev.openbrain.wiki.application.port.WikiQueryPort;
import dev.openbrain.wiki.application.port.WikiQueryPort.DocFileEntry;
import dev.openbrain.wiki.application.port.WikiQueryPort.ProjectMatch;
import dev.openbrain.wiki.application.port.WikiQueryPort.SectionRow;
import dev.openbrain.wiki.application.port.WikiQueryPort.SnapshotDoc;
import dev.openbrain.wiki.application.port.WikiQueryPort.SnapshotDocs;
import dev.openbrain.wiki.domain.WikiRefRules;
import dev.openbrain.wiki.domain.WikiRefRules.InvalidWikiRef;
import dev.openbrain.wiki.domain.WikiRefRules.ParsedRef;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.zip.GZIPOutputStream;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

/**
 * Resolves commit-pinned Wiki-Refs ({@code /api/ref}, {@code /api/projects/{id}/ref}) and builds deterministic
 * {@code .tar.gz} context archives ({@code /api/projects/{id}/context?sha=...}) strictly within the caller's
 * {@link AccessScope}.
 */
@Service
public class WikiService {
    private final WikiQueryPort wiki;

    public WikiService(WikiQueryPort wiki) {
        this.wiki = wiki;
    }

    public record ResolvedWikiRef(
            String ref,
            long projectId,
            String projectPath,
            String page,
            @Nullable String anchor,
            String sha,
            String latestSha,
            String content,
            boolean changedSince) {}

    public ResolvedWikiRef resolveByProjectId(
            AccessScope scope, long projectId, @Nullable String rawRef, @Nullable String since) {
        if (rawRef == null || rawRef.isBlank()) {
            throw new InvalidWikiRef("Pass ?ref=<reference>.", 400);
        }
        ParsedRef parsed = WikiRefRules.parse(rawRef);
        ProjectMatch project = wiki.findReadableProjectById(scope, projectId)
                .orElseThrow(() -> new InvalidWikiRef("Project not found for reference: " + rawRef, 404));
        return resolveForProject(scope, project, parsed, since);
    }

    public ResolvedWikiRef resolveGlobal(
            AccessScope scope, @Nullable String rawRef, @Nullable String projectParam, @Nullable String since) {
        if (rawRef == null || rawRef.isBlank()) {
            throw new InvalidWikiRef("Pass ?ref=<reference>.", 400);
        }
        ParsedRef parsed = WikiRefRules.parse(rawRef);
        String candidate = projectParam != null && !projectParam.isBlank() ? projectParam.strip() : parsed.projectPath();
        if (candidate == null || candidate.isBlank()) {
            throw new InvalidWikiRef("Project not found for reference: " + rawRef + ". Specify a project path or id.", 404);
        }
        Optional<ProjectMatch> project = candidate.matches("^\\d+$")
                ? wiki.findReadableProjectById(scope, Long.parseLong(candidate))
                : wiki.findReadableProjectByPath(scope, candidate);
        return resolveForProject(
                scope,
                project.orElseThrow(() -> new InvalidWikiRef("Project not found for reference: " + rawRef, 404)),
                parsed,
                since);
    }

    public byte[] buildContextArchive(AccessScope scope, long projectId, @Nullable String rawSha) {
        String sha = rawSha == null ? "" : rawSha.strip();
        if (sha.isEmpty()) {
            throw new InvalidWikiRef("Pass ?sha=<commit>.", 400);
        }
        ProjectMatch project = wiki.findReadableProjectById(scope, projectId)
                .orElseThrow(() -> new InvalidWikiRef("Unknown project.", 404));
        SnapshotDocs docs = wiki.findSnapshotDocsAtSha(scope, project.id(), sha)
                .orElseThrow(() -> new InvalidWikiRef(
                        "Commit " + sha + " is not synced as a wiki for this project.", 404));
        return toDeterministicTarGz(docs.files());
    }

    private ResolvedWikiRef resolveForProject(
            AccessScope scope, ProjectMatch project, ParsedRef parsed, @Nullable String since) {
        String altPath = parsed.page().startsWith(WikiRefRules.WIKI_DIR)
                ? parsed.page().substring(WikiRefRules.WIKI_DIR.length())
                : parsed.page();
        SnapshotDoc doc = wiki.findDocumentAtShaOrActive(scope, project.id(), parsed.page(), altPath, parsed.sha())
                .orElseThrow(() -> new InvalidWikiRef("Page \"" + parsed.page() + "\" not found in snapshot.", 404));

        String content = extractContent(doc, parsed.page(), parsed.anchor());
        String compareSha = since != null && !since.isBlank()
                ? since.strip()
                : (parsed.sha() != null ? doc.latestSha() : null);

        boolean changedSince = false;
        if (compareSha != null && !compareSha.equals(doc.sha())) {
            Optional<SnapshotDoc> baseline =
                    wiki.findDocumentAtShaOrActive(scope, project.id(), parsed.page(), altPath, compareSha);
            if (baseline.isEmpty()) {
                changedSince = true;
            } else {
                try {
                    String compareContent = extractContent(baseline.get(), parsed.page(), parsed.anchor());
                    changedSince = !content.equals(compareContent);
                } catch (InvalidWikiRef missingAnchor) {
                    changedSince = true;
                }
            }
        }

        return new ResolvedWikiRef(
                parsed.raw(),
                project.id().value(),
                project.gitlabPath(),
                parsed.page(),
                parsed.anchor(),
                doc.sha(),
                doc.latestSha(),
                content,
                changedSince);
    }

    private static String extractContent(SnapshotDoc doc, String page, @Nullable String anchor) {
        if (anchor != null) {
            for (SectionRow s : doc.sections()) {
                if (s.anchor().equalsIgnoreCase(anchor)) {
                    return renderSection(s);
                }
            }
            throw new InvalidWikiRef("Anchor \"" + anchor + "\" not found in page \"" + page + "\".", 404);
        }
        StringBuilder full = new StringBuilder();
        for (SectionRow s : doc.sections()) {
            if (!full.isEmpty()) full.append("\n\n");
            full.append(renderSection(s));
        }
        return full.toString();
    }

    private static String renderSection(SectionRow s) {
        if (s.headingPath().isEmpty()) {
            return s.text();
        }
        String heading = s.headingPath().getLast();
        int level = Math.min(6, Math.max(1, s.headingPath().size()));
        return "#".repeat(level) + " " + heading + "\n\n" + s.text();
    }

    /** Writes a portable, deterministic POSIX ustar {@code .tar.gz} archive (mtime 0, uid/gid 0) under {@code wiki/}. */
    static byte[] toDeterministicTarGz(List<DocFileEntry> files) {
        try {
            ByteArrayOutputStream raw = new ByteArrayOutputStream();
            for (DocFileEntry file : files) {
                String entryName = file.path().startsWith(WikiRefRules.WIKI_DIR) ? file.path() : WikiRefRules.WIKI_DIR + file.path();
                StringBuilder md = new StringBuilder();
                for (SectionRow s : file.sections()) {
                    if (!md.isEmpty()) md.append("\n\n");
                    md.append(renderSection(s));
                }
                byte[] data = md.toString().getBytes(StandardCharsets.UTF_8);
                writeTarHeader(raw, entryName, data.length);
                raw.write(data);
                int pad = (512 - (data.length % 512)) % 512;
                if (pad > 0) raw.write(new byte[pad]);
            }
            // Two 512-byte zero blocks mark end-of-archive.
            raw.write(new byte[1024]);

            ByteArrayOutputStream gzOut = new ByteArrayOutputStream();
            try (GZIPOutputStream gzip = new GZIPOutputStream(gzOut)) {
                gzip.write(raw.toByteArray());
            }
            return gzOut.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void writeTarHeader(ByteArrayOutputStream out, String name, int size) throws IOException {
        byte[] header = new byte[512];
        putAscii(header, 0, 100, name);
        putOctal(header, 100, 8, 0644);
        putOctal(header, 108, 8, 0);
        putOctal(header, 116, 8, 0);
        putOctal(header, 124, 12, size);
        putOctal(header, 136, 12, 0);
        for (int i = 148; i < 156; i++) header[i] = ' ';
        header[156] = '0';
        putAscii(header, 257, 6, "ustar");
        putAscii(header, 263, 2, "00");
        int sum = 0;
        for (byte b : header) sum += (b & 0xFF);
        putOctal(header, 148, 7, sum);
        header[155] = ' ';
        out.write(header);
    }

    private static void putAscii(byte[] buf, int offset, int length, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        System.arraycopy(bytes, 0, buf, offset, Math.min(bytes.length, length));
    }

    private static void putOctal(byte[] buf, int offset, int length, long value) {
        String octal = Long.toOctalString(value);
        int digits = length - 1;
        String padded = "0".repeat(Math.max(0, digits - octal.length())) + octal;
        putAscii(buf, offset, digits, padded);
        buf[offset + digits] = 0;
    }
}
