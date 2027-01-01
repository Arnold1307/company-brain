package dev.openbrain.wiki.domain;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * Pure parser and validation rules for commit-pinned Wiki-Refs ({@code [project/]wiki/<page>.md[#anchor][@sha]}),
 * local service page upserts ({@code /api/local/pages}), and {@code wiki.updated} event envelopes.
 */
public final class WikiRefRules {
    private static final Pattern VALID_SHA = Pattern.compile("^[a-zA-Z0-9_.-]+$");
    private static final Pattern UNSAFE_SEGMENT = Pattern.compile("(^|/+)(\\.\\.?)(/|$)");
    private static final Pattern TRACE_ID_HEX = Pattern.compile("^[0-9a-f]{32}$");
    private static final Pattern HEADING_LINE = Pattern.compile("^(#{1,6})\\s+(.+?)\\s*$");

    /** Directory that holds the code-wiki pages inside a repository. */
    public static final String WIKI_DIR = "wiki/";

    private WikiRefRules() {}

    /** Index of the first {@code wiki/} path segment (start of string or after a slash), or -1. */
    private static int wikiSegmentIndex(String path) {
        if (path.startsWith(WIKI_DIR)) {
            return 0;
        }
        int idx = path.indexOf("/" + WIKI_DIR);
        return idx < 0 ? -1 : idx + 1;
    }

    public record ParsedRef(
            String raw,
            @Nullable String projectPath,
            String page,
            @Nullable String anchor,
            @Nullable String sha) {}

    public record SpecRef(String ref, String version, String checksum) {}

    public record ParsedSection(List<String> headingPath, String anchor, String text, String contentHash) {}

    public static ParsedRef parse(@Nullable String rawRef) {
        String trimmed = rawRef == null ? "" : rawRef.strip();
        if (trimmed.isEmpty()) {
            throw new InvalidWikiRef("Reference string cannot be empty.", 400);
        }

        String remainder = trimmed;
        String sha = null;
        String anchor = null;

        int atIdx = remainder.lastIndexOf('@');
        if (atIdx != -1) {
            String candidateSha = remainder.substring(atIdx + 1).strip();
            if (candidateSha.isEmpty() || !VALID_SHA.matcher(candidateSha).matches()) {
                throw new InvalidWikiRef("Invalid commit SHA in reference: \"" + candidateSha + "\".", 400);
            }
            sha = candidateSha;
            remainder = remainder.substring(0, atIdx).strip();
        }

        int hashIdx = remainder.indexOf('#');
        if (hashIdx != -1) {
            String candidateAnchor = remainder.substring(hashIdx + 1).strip();
            if (candidateAnchor.isEmpty()) {
                throw new InvalidWikiRef("Empty anchor in reference.", 400);
            }
            anchor = candidateAnchor.toLowerCase(Locale.ROOT);
            remainder = remainder.substring(0, hashIdx).strip();
        }

        String projectPath = null;
        String page = remainder;
        int wikiIdx = wikiSegmentIndex(remainder);
        if (wikiIdx > 0) {
            projectPath = remainder.substring(0, wikiIdx).replaceAll("/+$", "");
            page = remainder.substring(wikiIdx);
        } else if (wikiIdx == 0) {
            page = remainder;
        } else {
            page = WIKI_DIR + remainder.replaceAll("^/+", "");
        }

        if (!page.endsWith(".md") && !page.endsWith(".markdown")) {
            page = page + ".md";
        }
        checkPagePath(page);

        return new ParsedRef(
                trimmed,
                projectPath == null || projectPath.isEmpty() ? null : projectPath,
                page,
                anchor,
                sha);
    }

    public static String normalizePagePath(@Nullable String rawPage) {
        if (rawPage == null || rawPage.isBlank()) {
            throw new InvalidWikiRef("Page path cannot be empty.", 400);
        }
        String clean = rawPage.strip().replace('\\', '/').replaceAll("^/+", "");
        if (clean.startsWith(WIKI_DIR)) {
            clean = clean.substring(WIKI_DIR.length());
        }
        if (clean.isEmpty() || !clean.endsWith(".md") || UNSAFE_SEGMENT.matcher(clean).find() || clean.contains("\0")) {
            throw new InvalidWikiRef("Page path must be a relative .md path under wiki/.", 400);
        }
        return clean;
    }

    public static void checkPagePath(String canonicalPage) {
        String clean = canonicalPage.replace('\\', '/');
        if (!clean.startsWith(WIKI_DIR)
                || UNSAFE_SEGMENT.matcher(clean).find()
                || clean.contains("\0")
                || clean.equals(WIKI_DIR + ".md")) {
            throw new InvalidWikiRef("Invalid page path in reference.", 400);
        }
    }

    public static String validateProjectPath(@Nullable String rawProjectPath) {
        if (rawProjectPath == null || rawProjectPath.isBlank()) {
            throw new InvalidWikiRef("projectPath cannot be empty.", 400);
        }
        String clean = rawProjectPath.strip().replace('\\', '/').replaceAll("^/+|/+$", "");
        if (clean.isEmpty() || UNSAFE_SEGMENT.matcher(clean).find() || clean.contains("\0")) {
            throw new InvalidWikiRef("Invalid projectPath.", 400);
        }
        return clean;
    }

    public static String validateSha(@Nullable String rawSha) {
        if (rawSha == null || rawSha.isBlank()) {
            throw new InvalidWikiRef("sha cannot be empty.", 400);
        }
        String clean = rawSha.strip();
        if (!VALID_SHA.matcher(clean).matches()) {
            throw new InvalidWikiRef("Invalid commit SHA: \"" + clean + "\".", 400);
        }
        return clean;
    }

    public static SpecRef validateSpecRef(
            @Nullable String ref, @Nullable String version, @Nullable String checksum) {
        if (ref == null || ref.isBlank()) {
            throw new InvalidWikiRef("spec_ref.ref is required.", 400);
        }
        if (version == null || version.isBlank()) {
            throw new InvalidWikiRef("spec_ref.version is required.", 400);
        }
        if (checksum == null || checksum.isBlank()) {
            throw new InvalidWikiRef("spec_ref.checksum is required.", 400);
        }
        parseSpecVersion(version.strip());
        return new SpecRef(ref.strip(), version.strip(), checksum.strip());
    }

    public static int parseSpecVersion(String version) {
        try {
            int parsed = Integer.parseInt(version.strip());
            if (parsed < 1) {
                throw new InvalidWikiRef("spec_ref.version must be >= 1.", 400);
            }
            return parsed;
        } catch (NumberFormatException e) {
            throw new InvalidWikiRef("spec_ref.version must be a positive integer.", 400);
        }
    }

    public static String renderPageWithSpecRef(String title, @Nullable String body, SpecRef specRef) {
        String cleanTitle = title.strip().replace("\"", "\\\"");
        String cleanBody = stripDuplicateTitleHeading(title.strip(), body);
        return "---\n"
                + "title: \"" + cleanTitle + "\"\n"
                + "spec_ref:\n"
                + "  ref: " + specRef.ref().strip() + "\n"
                + "  version: \"" + specRef.version().strip() + "\"\n"
                + "  checksum: " + specRef.checksum().strip() + "\n"
                + "---\n\n"
                + "# " + title.strip() + "\n\n"
                + cleanBody + "\n";
    }

    public static List<ParsedSection> parseSections(String title, @Nullable String body) {
        String cleanTitle = title.strip();
        String cleanBody = stripDuplicateTitleHeading(cleanTitle, body);
        String fullBody = "# " + cleanTitle + "\n\n" + cleanBody;

        List<ParsedSection> sections = new ArrayList<>();
        List<String> headingStack = new ArrayList<>();
        List<Integer> levelStack = new ArrayList<>();
        StringBuilder currentText = new StringBuilder();

        for (String line : fullBody.split("\n", -1)) {
            Matcher m = HEADING_LINE.matcher(line);
            if (m.matches()) {
                flushSection(sections, headingStack, currentText);
                int level = m.group(1).length();
                String heading = m.group(2).strip();
                while (!levelStack.isEmpty() && levelStack.getLast() >= level) {
                    levelStack.removeLast();
                    headingStack.removeLast();
                }
                levelStack.add(level);
                headingStack.add(heading);
            } else {
                if (!currentText.isEmpty() || !line.isBlank()) {
                    if (!currentText.isEmpty()) {
                        currentText.append('\n');
                    }
                    currentText.append(line);
                }
            }
        }
        flushSection(sections, headingStack, currentText);
        if (sections.isEmpty()) {
            sections.add(new ParsedSection(
                    List.of(cleanTitle),
                    slugAnchor(cleanTitle),
                    cleanTitle,
                    sha256(cleanTitle)));
        }
        return List.copyOf(sections);
    }

    private static void flushSection(
            List<ParsedSection> sections, List<String> headingStack, StringBuilder currentText) {
        String text = currentText.toString().strip();
        currentText.setLength(0);
        if (text.isEmpty() || headingStack.isEmpty()) {
            return;
        }
        String anchor = slugAnchor(headingStack.getLast());
        sections.add(new ParsedSection(List.copyOf(headingStack), anchor, text, sha256(text)));
    }

    public static String slugAnchor(String heading) {
        String slug = heading.strip().toLowerCase(Locale.ROOT)
                .replaceAll("[^\\p{L}\\p{N}]+", "-")
                .replaceAll("^-+|-+$", "");
        return slug.isEmpty() ? "section" : slug;
    }

    private static String stripDuplicateTitleHeading(String cleanTitle, @Nullable String body) {
        if (body == null) {
            return "";
        }
        String cleanBody = body.replace("\r\n", "\n").replace('\r', '\n').strip();
        String prefix = "# " + cleanTitle;
        if (cleanBody.equals(prefix)) {
            return "";
        }
        if (cleanBody.startsWith(prefix + "\n")) {
            return cleanBody.substring((prefix + "\n").length()).strip();
        }
        return cleanBody;
    }

    public static String resolveTraceId(@Nullable String traceIdHeader, @Nullable String traceparentHeader) {
        if (traceIdHeader != null) {
            String candidate = traceIdHeader.strip().toLowerCase(Locale.ROOT);
            if (TRACE_ID_HEX.matcher(candidate).matches()) {
                return candidate;
            }
        }
        if (traceparentHeader != null) {
            String[] parts = traceparentHeader.strip().split("-");
            if (parts.length >= 2) {
                String candidate = parts[1].toLowerCase(Locale.ROOT);
                if (TRACE_ID_HEX.matcher(candidate).matches()) {
                    return candidate;
                }
            }
        }
        return UUID.randomUUID().toString().replace("-", "");
    }

    public static Map<String, Object> buildWikiUpdatedEvent(
            String eventId,
            String traceId,
            Instant occurredAt,
            String page,
            String revision,
            SpecRef specRef) {
        int versionInt = parseSpecVersion(specRef.version());
        Map<String, Object> specRefMap = new LinkedHashMap<>();
        specRefMap.put("ref", specRef.ref());
        specRefMap.put("version", versionInt);
        specRefMap.put("checksum", specRef.checksum());

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("page", page);
        payload.put("revision", revision);
        payload.put("spec_ref", specRefMap);

        Map<String, Object> source = new LinkedHashMap<>();
        source.put("system", "company-brain");
        source.put("instance", "wiki");

        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("event_id", eventId);
        envelope.put("event_type", "wiki.updated");
        envelope.put("occurred_at", occurredAt.toString());
        envelope.put("trace_id", traceId);
        envelope.put("source", source);
        envelope.put("spec_ref", specRefMap);
        envelope.put("payload", payload);
        return envelope;
    }

    public static @Nullable SpecRef extractSpecRef(@Nullable Map<String, Object> frontmatter) {
        if (frontmatter == null) {
            return null;
        }
        Object raw = frontmatter.get("spec_ref");
        if (!(raw instanceof Map<?, ?> map)) {
            return null;
        }
        Object ref = map.get("ref");
        Object version = map.get("version");
        Object checksum = map.get("checksum");
        if (ref == null || version == null || checksum == null) {
            return null;
        }
        String refStr = String.valueOf(ref).strip();
        String verStr = String.valueOf(version).strip();
        String chkStr = String.valueOf(checksum).strip();
        if (refStr.isEmpty() || verStr.isEmpty() || chkStr.isEmpty()) {
            return null;
        }
        return new SpecRef(refStr, verStr, chkStr);
    }

    public static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    public static final class InvalidWikiRef extends IllegalArgumentException {
        private final int statusCode;

        public InvalidWikiRef(String message, int statusCode) {
            super(message);
            this.statusCode = statusCode;
        }

        public int statusCode() {
            return statusCode;
        }
    }
}
