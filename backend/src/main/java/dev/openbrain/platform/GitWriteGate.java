package dev.openbrain.platform;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The argument gate in front of {@link GitProcess#runWrite}. Only the small write set the Vault proposal publisher needs
 * passes: worktree add and remove, staging exactly one safe path, a commit with one author argument, and a push to an
 * explicit URL and an Open Brain proposal branch with merge request options.
 *
 * <p>It lives apart from the process runner so its refusals can be tested without calling {@code runWrite}, which
 * ArchitectureTest reserves for the Vault proposal publisher.
 */
public final class GitWriteGate {

    private static final Set<String> ALLOWED_WRITE_COMMANDS = Set.of("worktree", "add", "commit", "push");
    private static final Set<String> PUSH_OPTIONS = Set.of(
            "merge_request.create", "merge_request.target", "merge_request.title", "merge_request.description");

    private GitWriteGate() {}

    /**
     * @param args the full git argument list; the first element must be the write subcommand
     * @throws IllegalArgumentException for any subcommand, argument or push option outside the write set
     */
    public static void check(List<String> args, Map<String, String> pushOptions) {
        String subcommand = args.isEmpty() ? "" : args.getFirst();
        if (!ALLOWED_WRITE_COMMANDS.contains(subcommand)) {
            throw new IllegalArgumentException("git " + subcommand + " is not allowed for writing");
        }
        validateArguments(subcommand, args, pushOptions);
        if (!subcommand.equals("push") && !pushOptions.isEmpty()) {
            throw new IllegalArgumentException("push options are valid only for git push");
        }
        if (subcommand.equals("push") && pushOptions.keySet().stream().anyMatch(k -> !k.matches("merge_request\\.[a-z_]+"))) {
            throw new IllegalArgumentException("unsupported merge request push option");
        }
    }

    private static void validateArguments(String command, List<String> args, Map<String, String> options) {
        switch (command) {
            case "worktree" -> {
                boolean add = args.size() == 5 && args.get(1).equals("add") && args.get(2).equals("--detach");
                boolean remove = args.size() == 4 && args.get(1).equals("remove") && args.get(2).equals("--force");
                if (!add && !remove) throw new IllegalArgumentException("unsupported git worktree write");
                if (!options.isEmpty()) throw new IllegalArgumentException("push options are valid only for git push");
            }
            case "add" -> {
                if (args.size() != 3 || !args.get(1).equals("--") || !safeRelativePath(args.get(2)) || !options.isEmpty()) {
                    throw new IllegalArgumentException("git add may stage exactly one safe path");
                }
            }
            case "commit" -> {
                if (args.size() != 5 || !args.get(1).equals("--no-gpg-sign")
                        || !args.get(2).matches("--author=[^<>\\r\\n]{1,100} <[^<>\\s]+>")
                        || !args.get(3).equals("-m") || args.get(4).contains("\u0000") || !options.isEmpty()) {
                    throw new IllegalArgumentException("unsupported git commit arguments");
                }
            }
            case "push" -> {
                if (args.size() != 3 || !safeRemoteUrl(args.get(1))
                        || !args.get(2).matches("HEAD:refs/heads/open-brain/[a-z0-9][a-z0-9._-]{0,39}/[a-z0-9][a-z0-9._-]{0,79}")) {
                    throw new IllegalArgumentException(
                            "git push is restricted to an explicit remote URL and an Open Brain proposal branch");
                }
                if (!PUSH_OPTIONS.containsAll(options.keySet())
                        || options.values().stream().anyMatch(v -> v.contains("\u0000") || v.contains("\r") || v.contains("\n"))) {
                    throw new IllegalArgumentException("unsupported or unsafe merge request push options");
                }
            }
            default -> throw new IllegalArgumentException("unsupported git write command");
        }
    }

    /**
     * One path as a single argument: no glob or pathspec magic, no traversal, no control characters. The character set is
     * the proposal path policy in ProposalPathRules, so umlaut file names pass.
     */
    private static boolean safeRelativePath(String path) {
        return !path.isBlank() && !path.startsWith("/") && !path.contains("\\") && !path.contains("..")
                && path.matches("[\\p{L}\\p{M}\\p{N}][\\p{L}\\p{M}\\p{N} ._/()&,'+=!#-]{0,239}");
    }

    /** A URL or path as one argument: no option lookalike, no whitespace or control characters, no user info ({@code @}). */
    private static boolean safeRemoteUrl(String url) {
        return !url.startsWith("-") && url.matches("[^\\s@\\p{Cntrl}]{8,512}");
    }
}
