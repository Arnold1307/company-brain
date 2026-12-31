package dev.openbrain.assistant.application;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Replaces the bodies of named sections of an existing Markdown note and keeps every other byte of the note. The result
 * is read back and compared with the original: frontmatter, text before the first heading, the heading structure and
 * every section that was not named must be identical, otherwise the change is rejected.
 */
final class NoteSplicer {

    /** One section the draft may change: the heading text (without the hashes) and the new body below it. */
    record Edit(String heading, String content) {}

    static final class Rejected extends RuntimeException {
        private static final long serialVersionUID = 1L;

        Rejected(String reason) {
            super(reason);
        }
    }

    private static final Pattern HEADING = Pattern.compile("(#{1,6})[ \\t]+(\\S.*?)[ \\t]*");
    private static final Pattern CLOSING_HASHES = Pattern.compile("(.*?)[ \\t]+#+");
    /** Lines that would start a heading in the note; a replacement body must not contain them. */
    private static final Pattern HEADING_LIKE = Pattern.compile("^ {0,3}#{1,6}(?:[ \\t].*)?$");
    private static final Pattern LEADING_HASHES = Pattern.compile("^#{1,6}[ \\t]+");

    private NoteSplicer() {}

    private record Heading(int level, String text, int line) {}

    private record Section(int level, String text, List<String> body) {}

    private record Range(int start, int end, List<String> lines) {}

    /** The heading titles of a note in document order, for the model to choose from; frontmatter is skipped. */
    static List<String> headingTitles(String original) {
        List<String> lines = lines(original);
        List<String> titles = new ArrayList<>();
        for (Heading heading : headings(lines, frontmatterEnd(lines))) {
            titles.add("#".repeat(heading.level()) + " " + heading.text());
        }
        return List.copyOf(titles);
    }

    /**
     * Returns the note with the named section bodies replaced. The original line breaks are kept.
     *
     * @throws Rejected if a section is missing or named twice, a body would create a heading, or the read-back check fails
     */
    static String splice(String original, List<Edit> edits) {
        List<String> lines = lines(original);
        List<Heading> headings = headings(lines, frontmatterEnd(lines));
        Set<String> named = new HashSet<>();
        List<Range> ranges = new ArrayList<>();
        for (Edit edit : edits) {
            if (edit == null || edit.heading() == null || edit.content() == null) throw new Rejected("incomplete section");
            String name = LEADING_HASHES.matcher(edit.heading().strip()).replaceFirst("").strip();
            if (!named.add(name)) throw new Rejected("section named twice");
            int index = uniqueHeading(headings, name);
            ranges.add(bodyRange(lines, headings, index, edit.content()));
        }
        ranges.sort(Comparator.comparingInt(Range::start).reversed());
        List<String> out = new ArrayList<>(lines);
        for (Range range : ranges) {
            out.subList(range.start(), range.end()).clear();
            out.addAll(range.start(), range.lines());
        }
        String updated = String.join("\n", out);
        if (original.contains("\r\n")) updated = updated.replace("\n", "\r\n");
        verify(original, updated, named);
        return updated;
    }

    private static Range bodyRange(List<String> lines, List<Heading> headings, int index, String content) {
        int start = headings.get(index).line() + 1;
        boolean hasNext = index + 1 < headings.size();
        int end = hasNext ? headings.get(index + 1).line() : lines.size();
        // the empty element after a final line break is the file's end marker and stays where it is
        if (!hasNext && end > start && lines.get(end - 1).isEmpty()) end--;
        List<String> body = lines.subList(start, end);
        List<String> replacement = contentLines(content);
        List<String> newBody = new ArrayList<>();
        if (body.stream().allMatch(String::isEmpty)) {
            newBody.add("");
            newBody.addAll(replacement);
            if (hasNext) newBody.add("");
        } else {
            int lead = 0;
            while (body.get(lead).isEmpty()) lead++;
            int trail = 0;
            while (body.get(body.size() - 1 - trail).isEmpty()) trail++;
            newBody.addAll(body.subList(0, lead));
            newBody.addAll(replacement);
            newBody.addAll(body.subList(body.size() - trail, body.size()));
        }
        return new Range(start, end, newBody);
    }

    private static List<String> contentLines(String content) {
        List<String> lines = lines(content.replace('\r', '\n'));
        int first = 0;
        int last = lines.size();
        while (first < last && lines.get(first).isBlank()) first++;
        while (last > first && lines.get(last - 1).isBlank()) last--;
        if (first == last) throw new Rejected("empty section");
        List<String> result = new ArrayList<>(lines.subList(first, last));
        for (String line : result) {
            if (HEADING_LIKE.matcher(line).matches()) throw new Rejected("section body starts a heading");
        }
        return result;
    }

    private static int uniqueHeading(List<Heading> headings, String name) {
        int found = -1;
        int count = 0;
        for (int i = 0; i < headings.size(); i++) {
            if (headings.get(i).text().equals(name)) {
                found = i;
                count++;
            }
        }
        if (count != 1) throw new Rejected("section not found exactly once");
        return found;
    }

    /** Reads both texts back and proves that only the named sections changed. */
    private static void verify(String original, String updated, Set<String> named) {
        List<String> before = lines(original);
        List<String> after = lines(updated);
        int frontBefore = frontmatterEnd(before);
        int frontAfter = frontmatterEnd(after);
        if (frontBefore != frontAfter || !before.subList(0, frontBefore).equals(after.subList(0, frontAfter))) {
            throw new Rejected("frontmatter changed");
        }
        List<Heading> headingsBefore = headings(before, frontBefore);
        List<Heading> headingsAfter = headings(after, frontAfter);
        int preambleBefore = headingsBefore.isEmpty() ? before.size() : headingsBefore.getFirst().line();
        int preambleAfter = headingsAfter.isEmpty() ? after.size() : headingsAfter.getFirst().line();
        if (!before.subList(frontBefore, preambleBefore).equals(after.subList(frontAfter, preambleAfter))) {
            throw new Rejected("text before the first heading changed");
        }
        List<Section> sectionsBefore = sections(before, headingsBefore);
        List<Section> sectionsAfter = sections(after, headingsAfter);
        if (sectionsBefore.size() != sectionsAfter.size()) throw new Rejected("heading structure changed");
        for (int i = 0; i < sectionsBefore.size(); i++) {
            Section was = sectionsBefore.get(i);
            Section now = sectionsAfter.get(i);
            if (was.level() != now.level() || !was.text().equals(now.text())) throw new Rejected("heading structure changed");
            if (!named.contains(was.text()) && !was.body().equals(now.body())) {
                throw new Rejected("an unnamed section changed");
            }
        }
    }

    private static List<Section> sections(List<String> lines, List<Heading> headings) {
        List<Section> sections = new ArrayList<>();
        for (int i = 0; i < headings.size(); i++) {
            Heading heading = headings.get(i);
            int end = i + 1 < headings.size() ? headings.get(i + 1).line() : lines.size();
            sections.add(new Section(heading.level(), heading.text(), lines.subList(heading.line() + 1, end)));
        }
        return sections;
    }

    /** Headings outside fenced code blocks, from {@code from} on. */
    private static List<Heading> headings(List<String> lines, int from) {
        List<Heading> headings = new ArrayList<>();
        boolean fenced = false;
        for (int i = from; i < lines.size(); i++) {
            String line = lines.get(i);
            String trimmed = line.stripLeading();
            if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
                fenced = !fenced;
                continue;
            }
            if (fenced) continue;
            Matcher heading = HEADING.matcher(line);
            if (!heading.matches()) continue;
            String text = heading.group(2);
            Matcher closing = CLOSING_HASHES.matcher(text);
            if (closing.matches()) text = closing.group(1);
            headings.add(new Heading(heading.group(1).length(), text.strip(), i));
        }
        return headings;
    }

    /** Index of the first body line: 0 without frontmatter, otherwise the line after the closing {@code ---}. */
    private static int frontmatterEnd(List<String> lines) {
        if (lines.isEmpty() || !lines.getFirst().stripTrailing().equals("---")) return 0;
        for (int i = 1; i < lines.size(); i++) {
            if (lines.get(i).stripTrailing().equals("---")) return i + 1;
        }
        return 0;
    }

    private static List<String> lines(String text) {
        return new ArrayList<>(List.of(text.replace("\r\n", "\n").split("\n", -1)));
    }
}
