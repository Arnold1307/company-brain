package dev.openbrain.changes.domain;

import dev.openbrain.changes.domain.ChangelogEntry.Category;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

public final class ChangelogParser {

    private static final Pattern VERSION_HEADING = Pattern.compile(
            "^##\\s+\\[([^]]+)](?:\\s+-\\s+(\\d{4}-\\d{2}-\\d{2}))?.*$");
    private static final Pattern BULLET = Pattern.compile("^\\s*[-*+]\\s+(.+?)\\s*$");
    private static final Pattern CATEGORY_HEADING = Pattern.compile("^#{2,6}\\s+(.+?)\\s*#*\\s*$");

    private ChangelogParser() {}

    public static ChangelogParseResult parse(String content) {
        if (content == null || content.isBlank()) {
            return new Unrecognized(content == null ? "" : content);
        }

        Optional<String> version = Optional.empty();
        Optional<LocalDate> date = Optional.empty();
        Category category = Category.OTHER;
        List<ChangelogEntry> entries = new ArrayList<>();
        StringBuilder currentText = null;
        boolean hasStructure = false;

        for (String rawLine : content.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1)) {
            String line = rawLine.stripTrailing();
            Matcher release = VERSION_HEADING.matcher(line.strip());
            if (release.matches()) {
                flush(entries, currentText, version, date, category);
                currentText = null;
                String headingVersion = release.group(1).strip();
                version = headingVersion.equalsIgnoreCase("unreleased")
                        ? Optional.empty()
                        : Optional.of(headingVersion);
                date = parseDate(release.group(2));
                category = Category.OTHER;
                hasStructure = true;
                continue;
            }

            Matcher heading = CATEGORY_HEADING.matcher(line.strip());
            if (heading.matches()) {
                flush(entries, currentText, version, date, category);
                currentText = null;
                category = parseCategory(heading.group(1));
                hasStructure = true;
                continue;
            }

            Matcher bullet = BULLET.matcher(line);
            if (bullet.matches()) {
                flush(entries, currentText, version, date, category);
                currentText = new StringBuilder(bullet.group(1).strip());
                hasStructure = true;
            } else if (currentText != null && !line.isBlank() && Character.isWhitespace(rawLine.charAt(0))) {
                currentText.append(' ').append(line.strip());
            } else if (!line.isBlank() && currentText != null) {
                flush(entries, currentText, version, date, category);
                currentText = null;
            }
        }
        flush(entries, currentText, version, date, category);

        return hasStructure ? new Structured(entries) : new Unrecognized(content);
    }

    private static void flush(
            List<ChangelogEntry> entries,
            @Nullable StringBuilder text,
            Optional<String> version,
            Optional<LocalDate> date,
            Category category) {
        if (text == null || text.isEmpty()) {
            return;
        }
        String value = text.toString().strip();
        entries.add(new ChangelogEntry(version, date, category, value, normalizedKey(category, value)));
    }

    private static Category parseCategory(String heading) {
        return switch (heading.strip().toLowerCase(Locale.ROOT)) {
            case "added", "additions", "features" -> Category.ADDED;
            case "changed", "changes" -> Category.CHANGED;
            case "deprecated", "deprecations" -> Category.DEPRECATED;
            case "removed", "removals" -> Category.REMOVED;
            case "fixed", "fixes", "bug fixes" -> Category.FIXED;
            case "security", "security fixes" -> Category.SECURITY;
            default -> Category.OTHER;
        };
    }

    private static Optional<LocalDate> parseDate(String value) {
        if (value == null || value.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(LocalDate.parse(value));
        } catch (DateTimeParseException ignored) {
            return Optional.empty();
        }
    }

    private static String normalizedKey(Category category, String text) {
        String normalized = text.strip().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest((category.name() + ":" + normalized).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }
}
