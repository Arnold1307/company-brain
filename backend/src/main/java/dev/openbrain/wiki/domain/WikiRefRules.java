package dev.openbrain.wiki.domain;

import java.util.Locale;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * Pure parser and validation rules for commit-pinned Wiki-Refs ({@code [project/]wiki/<page>.md[#anchor][@sha]})
 * and local demo page upserts.
 */
public final class WikiRefRules {
    private static final Pattern VALID_SHA = Pattern.compile("^[a-zA-Z0-9_.-]+$");
    private static final Pattern UNSAFE_SEGMENT = Pattern.compile("(^|/+)(\\.\\.?)(/|$)");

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

    public static String renderPageWithSpecRef(String title, String body, SpecRef specRef) {
        String cleanTitle = title.strip().replace("\"", "\\\"");
        String cleanBody = body == null ? "" : body.replace("\r\n", "\n").strip();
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

    public static final class InvalidWikiRef extends RuntimeException {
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
