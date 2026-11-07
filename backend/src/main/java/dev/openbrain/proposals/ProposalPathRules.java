package dev.openbrain.proposals;

import java.text.Normalizer;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Lexical allowlist for paths that may be proposed into the configured vault. It is the single source of truth for the
 * path policy: the application, the publisher and the controller all ask here. Any Markdown note outside the forbidden
 * folders may be proposed; creating a new note is limited to the proposal folder by the application.
 */
public final class ProposalPathRules {

    /** Letters and digits in any script (umlauts included), combining marks, space and a few punctuation marks. */
    private static final Pattern ALLOWED_PATH = Pattern.compile(
            "[\\p{L}\\p{M}\\p{N}][\\p{L}\\p{M}\\p{N} ._/()&,'+=!#-]{0,239}");
    private static final Set<String> FORBIDDEN_SEGMENTS = Set.of(
            ".git", ".obsidian", ".github", ".gitlab", ".vscode", "node_modules");

    private ProposalPathRules() {}

    public record Result(boolean allowed, String reason) {}

    public static Result check(String rawPath) {
        if (rawPath == null || rawPath.isBlank() || rawPath.length() > 240) {
            return denied("Path is empty or too long");
        }
        String path = Normalizer.normalize(rawPath, Normalizer.Form.NFC);
        if (path.startsWith("/") || path.startsWith("\\") || path.matches("^[A-Za-z]:.*")) {
            return denied("Absolute paths are forbidden");
        }
        if (path.indexOf('\\') >= 0 || path.contains("://")) {
            return denied("Path contains a forbidden separator or character");
        }
        if (!ALLOWED_PATH.matcher(path).matches()) {
            return denied("Path contains a character that is not allowed");
        }
        String[] segments = path.split("/", -1);
        for (String segment : segments) {
            String normalized = segment.toLowerCase(Locale.ROOT);
            if (segment.isBlank() || segment.equals(".") || segment.equals("..") || FORBIDDEN_SEGMENTS.contains(normalized)) {
                return denied("Path contains a forbidden segment");
            }
            if (normalized.endsWith(".exe") || normalized.endsWith(".dll") || normalized.endsWith(".sh")
                    || normalized.endsWith(".bat") || normalized.endsWith(".cmd")) {
                return denied("Executable files are forbidden");
            }
        }
        if (!path.toLowerCase(Locale.ROOT).endsWith(".md")) {
            return denied("Only Markdown notes may be proposed");
        }
        return new Result(true, "");
    }

    private static Result denied(String reason) {
        return new Result(false, reason);
    }
}
