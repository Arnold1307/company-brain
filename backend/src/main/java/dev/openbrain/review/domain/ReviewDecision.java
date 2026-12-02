package dev.openbrain.review.domain;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * Turns a model claim into a gate result. A conflict counts only when its quote is a verbatim passage of a
 * retrieved note. A pass without retrieved notes is not produced here.
 */
public final class ReviewDecision {

    public static final int MAX_DIFF_CHARS = 200_000;
    public static final int MAX_PASSAGE_CHARS = 2_000;
    public static final int MIN_QUOTE_CHARS = 12;
    public static final int MAX_CONFLICTS = 5;
    public static final String SPEC_CONFLICT = "SPEC_CONFLICT";
    public static final String UNVERIFIED = "UNVERIFIED";

    private static final int MAX_SEARCH_CHARS = 4_000;
    private static final int MAX_ADDED_CHARS = 1_500;
    private static final Pattern FILE = Pattern.compile("(?m)^diff --git a/\\S+ b/(\\S+)");
    private static final Pattern ADDED = Pattern.compile("(?m)^\\+(?!\\+)(.*)");
    private static final Pattern DELIMITER = Pattern.compile("(?i)<(/?)(diff|passage|passages)\\b");
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    private ReviewDecision() {}

    /** Text used to find specifications and domain notes. File names and added lines outweigh the raw diff. */
    public static String searchText(@Nullable String title, List<String> specRefs, String diff) {
        StringBuilder out = new StringBuilder();
        appendLine(out, title);
        for (String ref : specRefs) {
            appendLine(out, ref);
        }
        Matcher files = FILE.matcher(diff);
        int filesAdded = 0;
        while (files.find() && filesAdded < 40) {
            appendLine(out, files.group(1));
            filesAdded++;
        }
        Matcher added = ADDED.matcher(diff);
        int addedChars = 0;
        while (added.find() && addedChars < MAX_ADDED_CHARS) {
            String line = added.group(1).strip();
            if (line.isEmpty()) {
                continue;
            }
            int room = MAX_ADDED_CHARS - addedChars;
            String piece = line.length() > room ? line.substring(0, room) : line;
            out.append(piece).append('\n');
            addedChars += piece.length();
        }
        String text = out.toString().strip();
        if (text.isEmpty()) {
            return "Spezifikation";
        }
        return text.length() > MAX_SEARCH_CHARS ? text.substring(0, MAX_SEARCH_CHARS) : text;
    }

    public static String neutralise(String text) {
        return DELIMITER.matcher(text).replaceAll("&lt;$1$2");
    }

    public static String attribute(String value) {
        return neutralise(value).replace("\"", "&quot;").replace("\n", " ");
    }

    public static String renderPassages(List<Passage> passages) {
        StringBuilder out = new StringBuilder();
        for (Passage passage : passages) {
            out.append("<passage path=\"").append(attribute(passage.path())).append("\">\n");
            out.append(passage.text()).append("\n</passage>\n");
        }
        return out.toString();
    }

    public static ReviewResult unavailable(List<Passage> passages) {
        return new ReviewResult(false, List.of(new ReviewReason(
                "AI_UNAVAILABLE",
                "Die KI-Prüfung ist gerade nicht erreichbar. Die Änderung ist nicht freigegeben.",
                "",
                "")), paths(passages));
    }

    public static ReviewResult decide(List<Passage> passages, @Nullable UntrustedReview model) {
        List<String> checked = paths(passages);
        if (model == null || model.ok() == null) {
            return unverified(checked);
        }
        List<ReviewReason> verified = verifiedConflicts(passages, model.conflicts());
        if (Boolean.TRUE.equals(model.ok())) {
            if (!verified.isEmpty()) {
                return new ReviewResult(false, verified, checked);
            }
            return new ReviewResult(true, List.of(), checked);
        }
        if (verified.isEmpty()) {
            return unverified(checked);
        }
        return new ReviewResult(false, verified, checked);
    }

    private static List<ReviewReason> verifiedConflicts(List<Passage> passages, @Nullable List<UntrustedConflict> conflicts) {
        List<ReviewReason> verified = new ArrayList<>();
        if (conflicts == null) {
            return verified;
        }
        for (UntrustedConflict conflict : conflicts) {
            if (verified.size() == MAX_CONFLICTS) {
                break;
            }
            ReviewReason reason = verify(passages, conflict);
            if (reason != null) {
                verified.add(reason);
            }
        }
        return verified;
    }

    private static @Nullable ReviewReason verify(List<Passage> passages, @Nullable UntrustedConflict conflict) {
        if (conflict == null || conflict.quote() == null || conflict.specPath() == null) {
            return null;
        }
        String quote = conflict.quote().strip();
        String path = conflict.specPath().strip();
        if (quote.length() < MIN_QUOTE_CHARS || path.isEmpty()) {
            return null;
        }
        String normalisedQuote = normalise(quote);
        for (Passage passage : passages) {
            if (passage.path().equals(path) && normalise(passage.text()).contains(normalisedQuote)) {
                String summary = conflict.summary() == null ? "" : conflict.summary().strip();
                if (summary.isEmpty()) {
                    summary = "Der Diff widerspricht einer gefundenen Spezifikation.";
                }
                if (summary.length() > 500) {
                    summary = summary.substring(0, 500);
                }
                return new ReviewReason(SPEC_CONFLICT, summary, path, quote);
            }
        }
        return null;
    }

    private static ReviewResult unverified(List<String> checked) {
        return new ReviewResult(false, List.of(new ReviewReason(
                UNVERIFIED,
                "Die KI hat keinen belegten Konflikt geliefert, aber auch keine prüfbare Freigabe. Die Änderung ist nicht freigegeben.",
                "",
                "")), checked);
    }

    private static List<String> paths(List<Passage> passages) {
        Set<String> paths = new LinkedHashSet<>();
        for (Passage passage : passages) {
            paths.add(passage.path());
        }
        return List.copyOf(paths);
    }

    private static void appendLine(StringBuilder out, @Nullable String value) {
        if (value == null) {
            return;
        }
        String stripped = value.strip();
        if (!stripped.isEmpty()) {
            out.append(stripped).append('\n');
        }
    }

    private static String normalise(String text) {
        return WHITESPACE.matcher(text).replaceAll(" ").trim();
    }

    /** One retrieved note, already truncated and with delimiter tags neutralised. */
    public record Passage(String path, String text) {}

    /** Raw model JSON. Nothing in here is trusted until {@link #decide} checks the quote. */
    public record UntrustedReview(@Nullable Boolean ok, @Nullable List<UntrustedConflict> conflicts) {}

    /** One model-claimed conflict. */
    public record UntrustedConflict(
            @Nullable String code,
            @Nullable String summary,
            @Nullable String specPath,
            @Nullable String quote) {}
}
