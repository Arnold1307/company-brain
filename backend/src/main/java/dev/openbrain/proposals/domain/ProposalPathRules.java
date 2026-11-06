package dev.openbrain.proposals.domain;

import java.text.Normalizer;
import java.util.Locale;
import java.util.Set;

/** Lexical allowlist for paths that may be proposed into the configured vault. */
public final class ProposalPathRules {

    private static final Set<String> FORBIDDEN_SEGMENTS = Set.of(
            ".git", ".obsidian", ".github", ".gitlab", ".vscode", "node_modules");

    private ProposalPathRules() {}

    public record Result(boolean allowed, String reason) {}

    public static Result check(String rawPath) {
        if (rawPath == null || rawPath.isBlank() || rawPath.length() > 512) {
            return denied("Path is empty or too long");
        }
        String path = Normalizer.normalize(rawPath, Normalizer.Form.NFC);
        if (path.startsWith("/") || path.startsWith("\\") || path.matches("^[A-Za-z]:.*")) {
            return denied("Absolute paths are forbidden");
        }
        if (path.indexOf('\\') >= 0 || path.indexOf('\0') >= 0 || path.contains("://")) {
            return denied("Path contains a forbidden separator or character");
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
