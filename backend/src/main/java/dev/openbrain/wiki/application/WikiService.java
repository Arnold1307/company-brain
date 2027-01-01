package dev.openbrain.wiki.application;

import dev.openbrain.identity.AccessScope;
import dev.openbrain.platform.SecretScanner;
import dev.openbrain.wiki.application.port.WikiEventPort;
import dev.openbrain.wiki.application.port.WikiQueryPort;
import dev.openbrain.wiki.application.port.WikiQueryPort.DocFileEntry;
import dev.openbrain.wiki.application.port.WikiQueryPort.ProjectMatch;
import dev.openbrain.wiki.application.port.WikiQueryPort.SectionRow;
import dev.openbrain.wiki.application.port.WikiQueryPort.SectionWrite;
import dev.openbrain.wiki.application.port.WikiQueryPort.SnapshotDoc;
import dev.openbrain.wiki.application.port.WikiQueryPort.SnapshotDocs;
import dev.openbrain.wiki.application.port.WikiQueryPort.StoredLocalPage;
import dev.openbrain.wiki.application.port.WikiQueryPort.UpsertPageCommand;
import dev.openbrain.wiki.domain.WikiRefRules;
import dev.openbrain.wiki.domain.WikiRefRules.InvalidWikiRef;
import dev.openbrain.wiki.domain.WikiRefRules.ParsedRef;
import dev.openbrain.wiki.domain.WikiRefRules.ParsedSection;
import dev.openbrain.wiki.domain.WikiRefRules.SpecRef;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.zip.GZIPOutputStream;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Resolves commit-pinned Wiki-Refs ({@code /api/ref}, {@code /api/projects/{id}/ref}), builds deterministic
 * {@code .tar.gz} context archives ({@code /api/projects/{id}/context?sha=...}) strictly within the caller's
 * {@link AccessScope}, and handles service-token-authenticated local page upserts ({@code /api/local/pages}) with
 * {@code spec_ref} and {@code wiki.updated} event emission.
 */
@Service
public class WikiService {
    private static final SecretScanner SECRET_SCANNER = new SecretScanner();
    private static final int TAR_NAME_BYTES = 100;

    private final WikiQueryPort wiki;
    private final WikiEventPort events;
    private final String configuredServiceToken;

    @Autowired
    public WikiService(
            WikiQueryPort wiki,
            WikiEventPort events,
            @Value("${open-brain.service-token:}") String configuredServiceToken) {
        this.wiki = wiki;
        this.events = events;
        this.configuredServiceToken = configuredServiceToken == null ? "" : configuredServiceToken.strip();
    }

    public WikiService(WikiQueryPort wiki) {
        this(wiki, envelope -> { }, "");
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
            boolean changedSince,
            @Nullable SpecRef spec_ref) {

        public ResolvedWikiRef(
                String ref,
                long projectId,
                String projectPath,
                String page,
                @Nullable String anchor,
                String sha,
                String latestSha,
                String content,
                boolean changedSince) {
            this(ref, projectId, projectPath, page, anchor, sha, latestSha, content, changedSince, null);
        }
    }

    public record LocalPageWriteInput(
            @Nullable String projectPath,
            @Nullable String page,
            @Nullable String sha,
            @Nullable String title,
            @Nullable String body,
            @Nullable SpecRef specRef,
            @Nullable String changedSince) {}

    public record ReceiptView(
            String eventId,
            String receiver,
            String status,
            @Nullable String reason,
            String receivedAt,
            String traceId) {}

    public record LocalPageUpsertResult(
            long projectId,
            String projectPath,
            String path,
            String page,
            String sha,
            String title,
            boolean changedSince,
            SpecRef spec_ref,
            String markdown,
            Map<String, Object> event,
            String eventDelivery,
            ReceiptView receipt) {}

    public record LocalPageResolvedView(
            String ref,
            long projectId,
            String projectPath,
            String page,
            @Nullable String anchor,
            String sha,
            String latestSha,
            String title,
            String content,
            String markdown,
            @Nullable SpecRef spec_ref,
            boolean changedSince) {}

    public void verifyServiceToken(@Nullable String presentedToken) {
        if (configuredServiceToken.isEmpty() || presentedToken == null || presentedToken.isBlank()) {
            throw new InvalidWikiRef("Dienst-Token fehlt oder ist ungültig.", 401);
        }
        byte[] expected = configuredServiceToken.getBytes(StandardCharsets.UTF_8);
        byte[] actual = presentedToken.getBytes(StandardCharsets.UTF_8);
        if (!MessageDigest.isEqual(expected, actual)) {
            throw new InvalidWikiRef("Dienst-Token fehlt oder ist ungültig.", 401);
        }
    }

    /**
     * Schreibt die Seite und reiht {@code wiki.updated} in derselben Transaktion ein (WS-25 T4). Bricht der
     * Schreibvorgang ab, bleibt auch das Ereignis aus.
     */
    @Transactional
    public LocalPageUpsertResult upsertLocalPage(
            @Nullable String serviceToken,
            LocalPageWriteInput input,
            @Nullable String eventIdHeader,
            @Nullable String traceIdHeader,
            @Nullable String traceparentHeader) {
        verifyServiceToken(serviceToken);

        String projectPath = WikiRefRules.validateProjectPath(input.projectPath());
        String relativePage = WikiRefRules.normalizePagePath(input.page());
        String canonicalPagePath = WikiRefRules.WIKI_DIR + relativePage;
        String sha = WikiRefRules.validateSha(input.sha());
        String rawTitle = input.title() == null ? "" : input.title().strip();
        if (rawTitle.isEmpty()) {
            throw new InvalidWikiRef("title cannot be empty.", 400);
        }
        if (input.specRef() == null) {
            throw new InvalidWikiRef("spec_ref is required.", 400);
        }
        SpecRef specRef = WikiRefRules.validateSpecRef(
                input.specRef().ref(), input.specRef().version(), input.specRef().checksum());

        String safeBody = SECRET_SCANNER.mask(input.body() == null ? "" : input.body());
        String renderedMarkdown = WikiRefRules.renderPageWithSpecRef(rawTitle, safeBody, specRef);
        List<ParsedSection> parsedSections = WikiRefRules.parseSections(rawTitle, safeBody);
        List<SectionWrite> sectionWrites = new ArrayList<>();
        for (ParsedSection s : parsedSections) {
            String maskedText = SECRET_SCANNER.mask(s.text());
            boolean masked = !maskedText.equals(s.text());
            sectionWrites.add(new SectionWrite(
                    s.headingPath(),
                    s.anchor(),
                    maskedText,
                    masked ? WikiRefRules.sha256(maskedText) : s.contentHash(),
                    masked));
        }

        String compareSha = input.changedSince() != null && !input.changedSince().isBlank()
                ? input.changedSince().strip()
                : null;
        boolean changedSince = computeChangedSinceOnWrite(
                projectPath, canonicalPagePath, relativePage, compareSha, specRef, sectionWrites);

        Map<String, Object> frontmatter = new LinkedHashMap<>();
        frontmatter.put("title", rawTitle);
        Map<String, Object> specRefMap = new LinkedHashMap<>();
        specRefMap.put("ref", specRef.ref());
        specRefMap.put("version", specRef.version());
        specRefMap.put("checksum", specRef.checksum());
        frontmatter.put("spec_ref", specRefMap);

        StoredLocalPage stored = wiki.upsertLocalPage(new UpsertPageCommand(
                projectPath, canonicalPagePath, sha, rawTitle, frontmatter, sectionWrites));

        String eventId = normalizeEventId(eventIdHeader);
        String traceId = WikiRefRules.resolveTraceId(traceIdHeader, traceparentHeader);
        Instant now = Instant.now();
        Map<String, Object> eventEnvelope = WikiRefRules.buildWikiUpdatedEvent(
                eventId, traceId, now, relativePage, sha, specRef);
        events.enqueueWikiUpdated(eventEnvelope);
        String delivery = "queued";

        ReceiptView receipt = new ReceiptView(
                eventId,
                "company-brain",
                "accepted",
                null,
                now.toString(),
                traceId);

        return new LocalPageUpsertResult(
                stored.projectId(),
                stored.projectPath(),
                canonicalPagePath,
                relativePage,
                sha,
                rawTitle,
                changedSince,
                specRef,
                renderedMarkdown,
                eventEnvelope,
                delivery,
                receipt);
    }

    public LocalPageResolvedView resolveLocalPage(
            @Nullable String serviceToken,
            @Nullable String rawRef,
            @Nullable String projectParam,
            @Nullable String since) {
        verifyServiceToken(serviceToken);
        if (rawRef == null || rawRef.isBlank()) {
            throw new InvalidWikiRef("Pass ?ref=<reference>.", 400);
        }
        ParsedRef parsed = WikiRefRules.parse(rawRef);
        String projectPath = projectParam != null && !projectParam.isBlank()
                ? projectParam.strip()
                : parsed.projectPath();
        if (projectPath == null || projectPath.isBlank()) {
            throw new InvalidWikiRef(
                    "Project not found for reference: " + rawRef + ". Specify a project path.", 404);
        }
        String altPath = parsed.page().startsWith(WikiRefRules.WIKI_DIR)
                ? parsed.page().substring(WikiRefRules.WIKI_DIR.length())
                : parsed.page();
        StoredLocalPage doc = wiki.findPageUnscoped(projectPath, parsed.page(), altPath, parsed.sha())
                .orElseThrow(() -> new InvalidWikiRef("Page \"" + parsed.page() + "\" not found in snapshot.", 404));

        String content = extractSectionsContent(doc.sections(), parsed.page(), parsed.anchor());
        SpecRef specRef = WikiRefRules.extractSpecRef(doc.frontmatter());
        String markdown = specRef != null
                ? WikiRefRules.renderPageWithSpecRef(doc.title(), content, specRef)
                : content;

        String compareSha = since != null && !since.isBlank()
                ? since.strip()
                : (parsed.sha() != null ? doc.latestSha() : null);
        boolean changedSince = false;
        if (compareSha != null && !compareSha.equals(doc.sha())) {
            Optional<StoredLocalPage> baseline =
                    wiki.findPageUnscoped(projectPath, parsed.page(), altPath, compareSha);
            if (baseline.isEmpty()) {
                changedSince = true;
            } else {
                try {
                    String compareContent =
                            extractSectionsContent(baseline.get().sections(), parsed.page(), parsed.anchor());
                    SpecRef baselineSpec = WikiRefRules.extractSpecRef(baseline.get().frontmatter());
                    changedSince = !content.equals(compareContent)
                            || (specRef != null && !specRef.equals(baselineSpec));
                } catch (InvalidWikiRef missingAnchor) {
                    changedSince = true;
                }
            }
        }

        return new LocalPageResolvedView(
                parsed.raw(),
                doc.projectId(),
                doc.projectPath(),
                parsed.page(),
                parsed.anchor(),
                doc.sha(),
                doc.latestSha(),
                doc.title(),
                content,
                markdown,
                specRef,
                changedSince);
    }

    private boolean computeChangedSinceOnWrite(
            String projectPath,
            String canonicalPagePath,
            String relativePage,
            @Nullable String compareSha,
            SpecRef newSpecRef,
            List<SectionWrite> newSections) {
        Optional<StoredLocalPage> baseline =
                wiki.findPageUnscoped(projectPath, canonicalPagePath, relativePage, compareSha);
        if (baseline.isEmpty()) {
            return true;
        }
        SpecRef oldSpec = WikiRefRules.extractSpecRef(baseline.get().frontmatter());
        if (!newSpecRef.equals(oldSpec)) {
            return true;
        }
        List<SectionRow> expectedRows = newSections.stream()
                .map(s -> new SectionRow(s.headingPath(), s.anchor(), s.text()))
                .toList();
        return !expectedRows.equals(baseline.get().sections());
    }

    private static String normalizeEventId(@Nullable String rawEventId) {
        if (rawEventId != null && !rawEventId.isBlank()) {
            try {
                return UUID.fromString(rawEventId.strip()).toString();
            } catch (IllegalArgumentException ignored) {
                // fall back to fresh UUID
            }
        }
        return UUID.randomUUID().toString();
    }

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
        Optional<ProjectMatch> project = candidate.matches("^\\d{1,18}$")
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
                changedSince,
                WikiRefRules.extractSpecRef(doc.frontmatter()));
    }

    private static String extractContent(SnapshotDoc doc, String page, @Nullable String anchor) {
        return extractSectionsContent(doc.sections(), page, anchor);
    }

    private static String extractSectionsContent(List<SectionRow> sections, String page, @Nullable String anchor) {
        if (anchor != null) {
            for (SectionRow s : sections) {
                if (s.anchor().equalsIgnoreCase(anchor)) {
                    return renderSection(s);
                }
            }
            throw new InvalidWikiRef("Anchor \"" + anchor + "\" not found in page \"" + page + "\".", 404);
        }
        StringBuilder full = new StringBuilder();
        for (SectionRow s : sections) {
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
                byte[] nameBytes = entryName.getBytes(StandardCharsets.UTF_8);
                if (nameBytes.length > TAR_NAME_BYTES) {
                    byte[] pax = paxPathRecord(nameBytes);
                    writeTarHeader(raw, "PaxHeaders/path", pax.length, 'x');
                    writePadded(raw, pax);
                }
                writeTarHeader(raw, entryName, data.length, '0');
                writePadded(raw, data);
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

    private static void writePadded(ByteArrayOutputStream out, byte[] data) throws IOException {
        out.write(data);
        out.write(new byte[(512 - (data.length % 512)) % 512]);
    }

    /** The ustar name field holds 100 bytes; a longer path goes into a PAX record, whose length counts itself. */
    private static byte[] paxPathRecord(byte[] name) {
        int payload = " path=".length() + name.length + 1;
        int length = payload + Integer.toString(payload).length();
        length = payload + Integer.toString(length).length();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes((length + " path=").getBytes(StandardCharsets.UTF_8));
        out.writeBytes(name);
        out.write('\n');
        return out.toByteArray();
    }

    private static void writeTarHeader(ByteArrayOutputStream out, String name, int size, char type) throws IOException {
        byte[] header = new byte[512];
        putAscii(header, 0, TAR_NAME_BYTES, name);
        putOctal(header, 100, 8, 0644);
        putOctal(header, 108, 8, 0);
        putOctal(header, 116, 8, 0);
        putOctal(header, 124, 12, size);
        putOctal(header, 136, 12, 0);
        for (int i = 148; i < 156; i++) header[i] = ' ';
        header[156] = (byte) type;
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
