package dev.openbrain.platform;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Runs the native {@code git} for reading. The token reaches git only through a {@code GIT_ASKPASS} script and an
 * environment variable: never in the arguments, never in the remote URL, never in an error message.
 *
 * <p>Only read-only subcommands run here (allowlist); the publisher gets its own write method (Task 30).
 */
@Component
public class GitProcess {

    static final String TOKEN_VARIABLE = "OPEN_BRAIN_GIT_TOKEN";
    /** The only subcommands this class runs: all read-only (sparse-checkout and config change only the local clone). */
    private static final Set<String> ALLOWED_COMMANDS = Set.of(
            "clone", "fetch", "ls-remote", "rev-parse", "ls-tree", "show", "log", "diff", "rev-list",
            "sparse-checkout", "config");
    private static final Duration DEFAULT_TIMEOUT = Duration.ofMinutes(15);

    private final List<String> gitCommand;
    private final Duration timeout;

    public GitProcess() {
        this(List.of("git"), DEFAULT_TIMEOUT);
    }

    /** @param gitCommand the git executable (a test can point it at a stand-in); @param timeout limit per call */
    public GitProcess(List<String> gitCommand, Duration timeout) {
        this.gitCommand = List.copyOf(gitCommand);
        this.timeout = timeout;
    }

    /** Hook called with the full command before it starts; does nothing here (tests override it). */
    protected void onCommand(List<String> command) {}

    /**
     * Runs {@code git <args>} in {@code dir} and returns its standard output. The first argument must be an allowed
     * read-only subcommand: options before it ({@code -c alias.x=push}, {@code --config-env}) could smuggle a write.
     *
     * @param pushOptions only meaningful for a push, which this method refuses; it must be empty
     * @throws IllegalArgumentException for any other subcommand, options before it, or non-empty push options
     * @throws GitFailedException if git exits with an error or exceeds the time limit
     */
    public String run(Path dir, Optional<String> token, List<String> args, Map<String, String> pushOptions) {
        String subcommand = args.isEmpty() ? "" : args.getFirst();
        if (!ALLOWED_COMMANDS.contains(subcommand)) {
            throw new IllegalArgumentException("git " + (subcommand.startsWith("-") ? "with leading options" : subcommand)
                    + " is not allowed for reading");
        }
        if (!pushOptions.isEmpty()) {
            throw new IllegalArgumentException("push options are not allowed for reading");
        }
        List<String> command = new ArrayList<>(gitCommand);
        command.addAll(List.of("-c", "core.quotepath=false", "-c", "credential.helper=", "-c", "gc.auto=0"));
        command.addAll(args);
        onCommand(List.copyOf(command));

        Path askpass = null;
        Path stderr = null;
        Process process = null;
        try {
            stderr = Files.createTempFile("git-stderr", ".log");
            Path stdout = Files.createTempFile("git-stdout", ".out");
            try {
                ProcessBuilder builder = new ProcessBuilder(command)
                        .directory(dir.toFile())
                        .redirectOutput(stdout.toFile())
                        .redirectError(stderr.toFile());
                Map<String, String> env = builder.environment();
                env.put("GIT_TERMINAL_PROMPT", "0");
                env.put("LC_ALL", "C");
                // a stalled transfer (below 1 kB/s for 60 s) fails instead of hanging
                env.put("GIT_HTTP_LOW_SPEED_LIMIT", "1000");
                env.put("GIT_HTTP_LOW_SPEED_TIME", "60");
                env.remove("GIT_ASKPASS");
                env.remove(TOKEN_VARIABLE);
                if (token.isPresent()) {
                    askpass = writeAskpassScript();
                    env.put("GIT_ASKPASS", askpass.toString().replace('\\', '/'));
                    env.put(TOKEN_VARIABLE, token.get());
                }
                process = builder.start();
                process.getOutputStream().close();
                if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                    kill(process);
                    throw new GitFailedException("git " + subcommand + " timed out after " + timeout.toSeconds() + " s");
                }
                if (process.exitValue() != 0) {
                    String error = Files.readString(stderr, StandardCharsets.UTF_8);
                    throw new GitFailedException("git " + subcommand + " failed (exit " + process.exitValue() + "): "
                            + scrub(error, token));
                }
                return Files.readString(stdout, StandardCharsets.UTF_8);
            } finally {
                deleteQuietly(stdout);
            }
        } catch (IOException e) {
            throw new GitFailedException("git " + subcommand + " could not run: " + scrub(e.getMessage(), token));
        } catch (InterruptedException e) {
            if (process != null) {
                kill(process);
            }
            Thread.currentThread().interrupt();
            throw new GitFailedException("git " + subcommand + " was interrupted");
        } finally {
            deleteQuietly(askpass);
            deleteQuietly(stderr);
        }
    }

    private static void kill(Process process) {
        process.descendants().forEach(ProcessHandle::destroyForcibly);
        process.destroyForcibly();
    }

    /** The script holds no secret: it answers the user-name prompt with a fixed name and the password from the environment. */
    private static Path writeAskpassScript() throws IOException {
        Path script = Files.createTempFile("open-brain-askpass", ".sh");
        Files.writeString(
                script,
                "#!/bin/sh\ncase \"$1\" in\n  *sername*) echo oauth2 ;;\n  *) printf '%s\\n' \"$" + TOKEN_VARIABLE + "\" ;;\nesac\n",
                StandardCharsets.UTF_8);
        script.toFile().setExecutable(true, true);
        return script;
    }

    private static String scrub(@Nullable String text, Optional<String> token) {
        String cleaned = LogSanitizer.clean(text == null ? "" : text.strip());
        if (token.isPresent() && !token.get().isEmpty()) {
            cleaned = cleaned.replace(token.get(), "***");
        }
        return cleaned;
    }

    private static void deleteQuietly(@Nullable Path path) {
        if (path != null) {
            try {
                Files.deleteIfExists(path);
            } catch (IOException ignored) {
                // a leftover temp file holds no secret
            }
        }
    }

    /** Git exited with an error. The message never contains the token. */
    public static class GitFailedException extends RuntimeException {
        public GitFailedException(String message) {
            super(message);
        }
    }
}
