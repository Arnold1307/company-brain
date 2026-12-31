package dev.openbrain.docgen.domain;

import dev.openbrain.catalog.CommitSha;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/** Pure grouping, hashing, frontmatter formatting, and diff logic for {@code docgen}. */
public final class DocGrouping {

    public static final int MAX_FILES = 400;
    public static final int MAX_TOTAL_BYTES = 2 * 1024 * 1024;
    public static final int MAX_GROUP_BYTES = 40 * 1024;

    private static final Set<String> SKIPPED_SEGMENTS = Set.of(
            "src", "main", "java", "kotlin", "python", "resources", "backend", "frontend", "app", "lib", "pkg",
            "internal", "com", "de", "org", "root");
    private static final Pattern DELIMITER = Pattern.compile("(?i)<(/?)(code-files|summaries|commits|diff|group)\\b");
    private static final Pattern CONTROL = Pattern.compile("[\\p{Cc}]");
    private static final Pattern GENERATED_LINE = Pattern.compile("(?im)^generated\\s*:\\s*true\\s*$");

    private DocGrouping() {}

    public record GroupFile(String path, String content, String contentHash) {}

    public record CodeGroup(String key, String moduleName, List<GroupFile> files, String groupHash) {
        public CodeGroup {
            files = List.copyOf(files);
        }
    }

    public static List<CodeGroup> group(List<GroupFile> files, String model) {
        List<GroupFile> sorted = new ArrayList<>(files);
        sorted.sort(Comparator.comparing(GroupFile::path));
        Map<String, List<GroupFile>> byDir = new LinkedHashMap<>();
        for (GroupFile file : sorted) {
            byDir.computeIfAbsent(directoryOf(file.path()), ignored -> new ArrayList<>()).add(file);
        }
        List<CodeGroup> groups = new ArrayList<>();
        for (Map.Entry<String, List<GroupFile>> entry : byDir.entrySet()) {
            String dirKey = entry.getKey();
            String module = moduleName(dirKey);
            List<GroupFile> current = new ArrayList<>();
            int currentBytes = 0;
            int part = 1;
            for (GroupFile file : entry.getValue()) {
                int fileBytes = file.content().getBytes(StandardCharsets.UTF_8).length;
                if (!current.isEmpty() && currentBytes + fileBytes > MAX_GROUP_BYTES) {
                    String key = part == 1 ? dirKey : dirKey + "#" + part;
                    groups.add(new CodeGroup(key, module, current, groupHash(current, model)));
                    part++;
                    current = new ArrayList<>();
                    currentBytes = 0;
                }
                current.add(file);
                currentBytes += fileBytes;
            }
            if (!current.isEmpty()) {
                String key = part == 1 ? dirKey : dirKey + "#" + part;
                groups.add(new CodeGroup(key, module, current, groupHash(current, model)));
            }
        }
        return List.copyOf(groups);
    }

    public static String groupHash(List<GroupFile> files, String model) {
        List<GroupFile> sorted = new ArrayList<>(files);
        sorted.sort(Comparator.comparing(GroupFile::path));
        StringBuilder sb = new StringBuilder();
        for (GroupFile f : sorted) {
            sb.append(f.path()).append('\0').append(f.contentHash()).append('\n');
        }
        sb.append("\0model:").append(model);
        return sha256(sb.toString());
    }

    public static String sha256(String text) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    public static String neutralise(String text) {
        return DELIMITER.matcher(text).replaceAll("&lt;$1$2");
    }

    public static String directoryOf(String path) {
        int slash = path.lastIndexOf('/');
        return slash <= 0 ? "root" : path.substring(0, slash);
    }

    public static String moduleName(String dirKey) {
        if ("root".equals(dirKey) || dirKey.isBlank()) {
            return "hauptmodul";
        }
        for (String segment : dirKey.split("/")) {
            String lower = slug(segment);
            if (!lower.isEmpty() && !SKIPPED_SEGMENTS.contains(lower)) {
                return lower;
            }
        }
        String last = dirKey.contains("/") ? dirKey.substring(dirKey.lastIndexOf('/') + 1) : dirKey;
        String fallback = slug(last);
        return fallback.isEmpty() ? "hauptmodul" : fallback;
    }

    public static String slug(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        String normalized = Normalizer.normalize(raw, Normalizer.Form.NFKD)
                .replaceAll("\\p{M}+", "")
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("^-+|-+$", "");
        return normalized.substring(0, Math.min(60, normalized.length()));
    }

    public static String normalizeTargetFolder(@Nullable String raw, String projectPath) {
        if (raw == null || raw.isBlank()) {
            String projectSlug = slug(projectPath);
            return "generiert/" + (projectSlug.isEmpty() ? "projekt" : projectSlug) + "/";
        }
        String cleaned = raw.strip().replace('\\', '/');
        if (cleaned.startsWith("/")
                || cleaned.contains("..")
                || cleaned.contains("://")
                || CONTROL.matcher(cleaned).find()) {
            throw new IllegalArgumentException("Ungültiger Zielordner für generierte Dokumentation.");
        }
        while (cleaned.contains("//")) {
            cleaned = cleaned.replace("//", "/");
        }
        if (cleaned.equals("/")) {
            throw new IllegalArgumentException("Ungültiger Zielordner für generierte Dokumentation.");
        }
        return cleaned.endsWith("/") ? cleaned : cleaned + "/";
    }

    public static String safeRelativeDocPath(@Nullable String rawPath, DocTemplate template, String fallbackFile) {
        String candidate = rawPath == null ? "" : rawPath.strip().replace('\\', '/');
        while (candidate.startsWith("/")) {
            candidate = candidate.substring(1);
        }
        if (candidate.isBlank() || candidate.contains("..") || candidate.contains("://") || CONTROL.matcher(candidate).find()) {
            candidate = fallbackFile;
        }
        if (!candidate.startsWith(template.prefix())) {
            int slash = candidate.lastIndexOf('/');
            String filePart = slash >= 0 ? candidate.substring(slash + 1) : candidate;
            if (filePart.isBlank()) {
                filePart = fallbackFile;
            }
            candidate = template.prefix() + filePart;
        }
        if (!candidate.toLowerCase(Locale.ROOT).endsWith(".md")) {
            candidate = candidate + ".md";
        }
        return candidate;
    }

    public static String ensureFrontmatterAndSources(
            String rawContent,
            String projectPath,
            CommitSha commit,
            DocTemplate template,
            List<String> sourcePaths) {
        String body = stripFrontmatter(rawContent).strip();
        if (!sourcePaths.isEmpty() && !body.contains("Quellen:")) {
            StringBuilder sourcesLine = new StringBuilder("\n\nQuellen: ");
            for (int i = 0; i < sourcePaths.size(); i++) {
                if (i > 0) {
                    sourcesLine.append(", ");
                }
                sourcesLine.append('`').append(sourcePaths.get(i)).append('`');
            }
            body = body + sourcesLine;
        }
        return "---\n"
                + "generated: true\n"
                + "source: " + projectPath + "\n"
                + "commit: " + commit.value() + "\n"
                + "template: " + template.name() + "\n"
                + "---\n\n"
                + body
                + "\n";
    }

    public static boolean isGeneratedMarkdown(String content) {
        String text = content.replace("\r\n", "\n").replace('\r', '\n');
        if (text.startsWith("\uFEFF")) {
            text = text.substring(1);
        }
        if (!text.startsWith("---\n")) {
            return false;
        }
        int end = findFrontmatterEnd(text);
        if (end < 0) {
            return false;
        }
        String yaml = text.substring(4, end);
        return GENERATED_LINE.matcher(yaml).find();
    }

    public static DocDiff computeDiff(@Nullable DocRun base, DocRun head, List<String> codeCommits) {
        Map<String, DocFile> beforeMap = new LinkedHashMap<>();
        if (base != null) {
            for (DocFile f : base.files()) {
                beforeMap.put(f.path(), f);
            }
        }
        Map<String, DocFile> afterMap = new LinkedHashMap<>();
        for (DocFile f : head.files()) {
            afterMap.put(f.path(), f);
        }
        TreeSet<String> allPaths = new TreeSet<>(beforeMap.keySet());
        allPaths.addAll(afterMap.keySet());

        List<DocDiff.FileChange> changes = new ArrayList<>();
        for (String path : allPaths) {
            DocFile before = beforeMap.get(path);
            DocFile after = afterMap.get(path);
            if (before == null && after != null) {
                changes.add(new DocDiff.FileChange(path, DocDiff.ChangeKind.ADDED, "", after.content()));
            } else if (before != null && after == null) {
                changes.add(new DocDiff.FileChange(path, DocDiff.ChangeKind.REMOVED, before.content(), ""));
            } else if (before != null && after != null) {
                DocDiff.ChangeKind kind = before.contentHash().equals(after.contentHash())
                        ? DocDiff.ChangeKind.UNCHANGED
                        : DocDiff.ChangeKind.CHANGED;
                changes.add(new DocDiff.FileChange(path, kind, before.content(), after.content()));
            }
        }
        return new DocDiff(
                base == null ? null : base.id(),
                head.id(),
                base == null ? null : base.commit(),
                head.commit(),
                codeCommits,
                changes);
    }

    private static String stripFrontmatter(String raw) {
        String text = raw.replace("\r\n", "\n").replace('\r', '\n');
        if (text.startsWith("\uFEFF")) {
            text = text.substring(1);
        }
        int end = findFrontmatterEnd(text);
        if (end < 0) {
            return text;
        }
        int nextLine = text.indexOf('\n', end);
        return nextLine < 0 ? "" : text.substring(nextLine + 1);
    }

    private static int findFrontmatterEnd(String text) {
        if (!text.startsWith("---\n")) {
            return -1;
        }
        int pos = 4;
        while (pos <= text.length()) {
            int eol = text.indexOf('\n', pos);
            String line = text.substring(pos, eol < 0 ? text.length() : eol).stripTrailing();
            if (line.equals("---") || line.equals("...")) {
                return pos;
            }
            if (eol < 0) {
                return -1;
            }
            pos = eol + 1;
        }
        return -1;
    }
}
