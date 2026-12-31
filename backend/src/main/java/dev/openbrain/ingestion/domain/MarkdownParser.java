package dev.openbrain.ingestion.domain;

import com.vladsch.flexmark.ast.Code;
import com.vladsch.flexmark.ast.FencedCodeBlock;
import com.vladsch.flexmark.ast.Heading;
import com.vladsch.flexmark.ast.IndentedCodeBlock;
import com.vladsch.flexmark.parser.Parser;
import com.vladsch.flexmark.util.ast.Document;
import com.vladsch.flexmark.util.ast.Node;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/** Parses an Obsidian note: frontmatter, wikilinks, tags and heading-delimited sections. Never throws on bad input. */
public final class MarkdownParser {

    private static final Pattern WIKILINK = Pattern.compile("(!?)\\[\\[([^\\[\\]\\n]+?)\\]\\]");
    private static final Pattern TAG = Pattern.compile(
            "(?<![\\p{L}\\p{N}_/&#\\\\])#([\\p{L}\\p{N}_\\-/]*[\\p{L}_\\-/][\\p{L}\\p{N}_\\-/]*)");
    private static final Parser PARSER = Parser.builder().build();

    private MarkdownParser() {}

    public static ParsedDocument parse(String path, String content) {
        String text = content.replace("\r\n", "\n").replace('\r', '\n');
        if (text.startsWith("\uFEFF")) {
            text = text.substring(1);
        }
        Map<String, Object> frontmatter = new LinkedHashMap<>();
        String body = text;
        int yamlEnd = yamlEnd(text);
        if (yamlEnd > 0) {
            frontmatter = parseYaml(text.substring(4, yamlEnd));
            int next = text.indexOf('\n', yamlEnd);
            body = next < 0 ? "" : text.substring(next + 1);
        }

        Document document = PARSER.parse(body);
        String masked = maskCode(body, document);
        List<Heading> headings = headings(document);
        return new ParsedDocument(
                title(path, headings), frontmatter, tags(frontmatter, masked), links(masked), sections(body, headings));
    }

    // ---- frontmatter -------------------------------------------------------------------------

    /** Offset of the line holding the closing delimiter of a leading frontmatter block, or -1 when there is none. */
    private static int yamlEnd(String text) {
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

    private static Map<String, Object> parseYaml(String yaml) {
        try {
            LoaderOptions options = new LoaderOptions();
            options.setMaxAliasesForCollections(10);
            Object loaded = new Yaml(new SafeConstructor(options)).load(yaml);
            Map<String, Object> result = new LinkedHashMap<>();
            if (loaded instanceof Map<?, ?> map) {
                for (Map.Entry<?, ?> e : map.entrySet()) {
                    if (e.getKey() != null) {
                        result.put(String.valueOf(e.getKey()), e.getValue() == null ? "" : e.getValue());
                    }
                }
            }
            return result;
        } catch (RuntimeException broken) {
            return new LinkedHashMap<>();
        }
    }

    // ---- code masking, links, tags -------------------------------------------------------------

    private static String maskCode(String body, Document document) {
        char[] chars = body.toCharArray();
        mask(document, chars);
        return new String(chars);
    }

    private static void mask(Node node, char[] chars) {
        for (Node child = node.getFirstChild(); child != null; child = child.getNext()) {
            if (child instanceof FencedCodeBlock || child instanceof IndentedCodeBlock || child instanceof Code) {
                int end = Math.min(child.getEndOffset(), chars.length);
                for (int i = Math.max(child.getStartOffset(), 0); i < end; i++) {
                    if (chars[i] != '\n') {
                        chars[i] = ' ';
                    }
                }
            } else {
                mask(child, chars);
            }
        }
    }

    private static List<RawLink> links(String masked) {
        List<RawLink> links = new ArrayList<>();
        Matcher m = WIKILINK.matcher(masked);
        while (m.find()) {
            String inner = m.group(2).replace("\\|", "|");
            String alias = null;
            int bar = inner.indexOf('|');
            if (bar >= 0) {
                alias = blankToNull(inner.substring(bar + 1));
                inner = inner.substring(0, bar);
            }
            String heading = null;
            int hash = inner.indexOf('#');
            if (hash >= 0) {
                heading = blankToNull(inner.substring(hash + 1));
                inner = inner.substring(0, hash);
            }
            links.add(new RawLink(inner.strip(), heading, alias, !m.group(1).isEmpty()));
        }
        return links;
    }

    private static List<String> tags(Map<String, Object> frontmatter, String masked) {
        Set<String> tags = new LinkedHashSet<>();
        Object fm = frontmatter.get("tags");
        if (fm == null) {
            fm = frontmatter.get("tag");
        }
        if (fm instanceof Collection<?> items) {
            items.forEach(i -> addTag(tags, String.valueOf(i)));
        } else if (fm instanceof String s) {
            for (String part : s.split("[,\\s]+")) {
                addTag(tags, part);
            }
        }
        String withoutLinks = WIKILINK.matcher(masked).replaceAll(r -> " ".repeat(r.group().length()));
        Matcher m = TAG.matcher(withoutLinks);
        while (m.find()) {
            tags.add(m.group(1));
        }
        return List.copyOf(tags);
    }

    private static void addTag(Set<String> tags, String raw) {
        String tag = raw.strip();
        if (tag.startsWith("#")) {
            tag = tag.substring(1);
        }
        if (!tag.isEmpty()) {
            tags.add(tag);
        }
    }

    // ---- headings, title, sections -------------------------------------------------------------

    private static List<Heading> headings(Document document) {
        List<Heading> headings = new ArrayList<>();
        for (Node child = document.getFirstChild(); child != null; child = child.getNext()) {
            if (child instanceof Heading heading) {
                headings.add(heading);
            }
        }
        return headings;
    }

    private static String headingText(Heading heading) {
        return heading.getText().toString().strip();
    }

    private static String title(String path, List<Heading> headings) {
        for (Heading h : headings) {
            if (h.getLevel() == 1 && !headingText(h).isEmpty()) {
                return headingText(h);
            }
        }
        String name = path.replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1);
        return name.endsWith(".md") ? name.substring(0, name.length() - 3) : name;
    }

    private static List<Section> sections(String body, List<Heading> headings) {
        List<Section> sections = new ArrayList<>();
        int firstHeading = headings.isEmpty() ? body.length() : headings.get(0).getStartOffset();
        addSection(sections, List.of(), "", body.substring(0, firstHeading));

        List<Heading> stack = new ArrayList<>();
        for (int i = 0; i < headings.size(); i++) {
            Heading h = headings.get(i);
            while (!stack.isEmpty() && stack.get(stack.size() - 1).getLevel() >= h.getLevel()) {
                stack.remove(stack.size() - 1);
            }
            stack.add(h);
            int end = i + 1 < headings.size() ? headings.get(i + 1).getStartOffset() : body.length();
            addSection(
                    sections,
                    stack.stream().map(MarkdownParser::headingText).toList(),
                    headingText(h),
                    body.substring(Math.min(h.getEndOffset(), end), end));
        }
        return sections;
    }

    private static void addSection(List<Section> sections, List<String> path, String anchor, String raw) {
        String text = raw.strip();
        if (!text.isEmpty()) {
            sections.add(new Section(path, anchor, text, sha256(normalise(text))));
        }
    }

    private static String normalise(String text) {
        List<String> lines = new ArrayList<>();
        text.lines().map(l -> l.strip().replaceAll("[ \\t]+", " ")).forEach(l -> {
            if (!l.isEmpty() || lines.isEmpty() || !lines.get(lines.size() - 1).isEmpty()) {
                lines.add(l);
            }
        });
        return String.join("\n", lines);
    }

    private static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static @Nullable String blankToNull(String value) {
        String v = value.strip();
        return v.isEmpty() ? null : v;
    }
}
