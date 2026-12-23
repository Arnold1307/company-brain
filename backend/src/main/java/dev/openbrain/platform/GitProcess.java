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
 * Runs the native {@code git}. The token reaches git only through a {@code GIT_ASKPASS} script and an environment
 * variable: never in the arguments, never in the remote URL, never in an error message. Global and system git config
 * are ignored, so an {@code insteadOf} rule outside the clone cannot redirect a token-bearing command.
 *
 * <p>{@link #run} is read-only and refuses every subcommand that writes or changes config. {@link #runWrite} is the only
 * write path; it is meant to be called from the Vault proposal publisher alone (see ArchitectureTest).
 */
@Component
public class GitProcess {

    static final String TOKEN_VARIABLE = "OPEN_BRAIN_GIT_TOKEN";
    /**
     * The subcommands {@link #run} accepts, all read-only. {@code config} is deliberately absent: the clone's own config is
     * read through {@link #readLocalConfig}, which takes no caller-supplied arguments and never writes.
     */
    private static final Set<String> ALLOWED_COMMANDS = Set.of(
            "clone", "fetch", "ls-remote", "rev-parse", "ls-tree", "show", "log", "diff", "rev-list", "sparse-checkout");
    private static final List<String> READ_OPTIONS = List.of(
            "-c", "core.quotepath=false", "-c", "credential.helper=", "-c", "gc.auto=0");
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
     * @throws IllegalArgumentException for any other subcommand (including config), options before it, or non-empty push options
     * @throws GitFailedException if git cannot run, exits with an error ({@link GitRejectedException}) or exceeds the time limit
     */
    public String run(Path dir, Optional<String> token, List<String> args, Map<String, String> pushOptions) {
        List<String> command = readCommand(args, pushOptions);
        return execute(dir, token, args.getFirst(), command, Map.of());
    }

    /** Runs a read-only git command and returns raw stdout bytes (e.g. for binary inspection on {@code git show}). */
    public byte[] runBytes(Path dir, Optional<String> token, List<String> args, Map<String, String> pushOptions) {
        List<String> command = readCommand(args, pushOptions);
        return executeBytes(dir, token, args.getFirst(), command, Map.of());
    }

    private List<String> readCommand(List<String> args, Map<String, String> pushOptions) {
        String subcommand = args.isEmpty() ? "" : args.getFirst();
        if (!ALLOWED_COMMANDS.contains(subcommand)) {
            throw new IllegalArgumentException("git " + (subcommand.startsWith("-") ? "with leading options" : subcommand)
                    + " is not allowed for reading");
        }
        if (!pushOptions.isEmpty()) {
            throw new IllegalArgumentException("push options are not allowed for reading");
        }
        List<String> command = new ArrayList<>(gitCommand);
        command.addAll(READ_OPTIONS);
        command.addAll(args);
        return command;
    }

    /** One entry of the clone's own git config. Git lower-cases the section and variable names. */
    public record ConfigEntry(String key, String value) {}

    /**
     * Lists the entries of the clone's own config file (no system, no global, no write). Used to verify the remote before
     * a token-bearing command runs. The values may hold URLs; callers must not log them.
     */
    public List<ConfigEntry> readLocalConfig(Path dir) {
        List<String> command = new ArrayList<>(gitCommand);
        command.addAll(READ_OPTIONS);
        command.addAll(List.of("config", "--local", "--list", "-z"));
        String output = execute(dir, Optional.empty(), "config", command, Map.of());
        List<ConfigEntry> entries = new ArrayList<>();
        for (String record : output.split("\0")) {
            if (record.isEmpty()) {
                continue;
            }
            int newline = record.indexOf('\n');
            entries.add(newline < 0
                    ? new ConfigEntry(record, "")
                    : new ConfigEntry(record.substring(0, newline), record.substring(newline + 1)));
        }
        return List.copyOf(entries);
    }

    /**
     * The guarded Vault proposal write path. Calls are restricted to the small command set the publisher needs. A push goes
     * only to an explicit remote URL (no remote name, so no {@code pushurl} is consulted) and only to a proposal branch.
     * The token is provided only to GIT_ASKPASS via the environment.
     */
    public String runWrite(Path dir, String token, List<String> args, Map<String, String> pushOptions) {
        GitWriteGate.check(args, pushOptions);
        String subcommand = args.getFirst();
        Path hooks;
        try {
            hooks = Files.createTempDirectory("open-brain-no-git-hooks");
        } catch (IOException e) {
            throw new GitFailedException("could not prepare isolated git hook directory");
        }
        try {
            List<String> command = new ArrayList<>(gitCommand);
            command.addAll(READ_OPTIONS);
            command.addAll(List.of("-c", "commit.gpgsign=false", "-c", "core.hooksPath=" + hooks));
            command.add(subcommand);
            if (subcommand.equals("push")) {
                pushOptions.forEach((key, value) -> {
                    command.add("-o");
                    command.add(key + "=" + value);
                });
            }
            command.addAll(args.subList(1, args.size()));
            Map<String, String> identity = subcommand.equals("commit") ? committerEnvironment(args.get(2)) : Map.of();
            return execute(dir, Optional.ofNullable(token).filter(t -> !t.isBlank()), subcommand, command, identity);
        } finally {
            deleteQuietly(hooks);
        }
    }

    /**
     * Global git config is ignored, so the committer identity cannot come from it. The committer is the same person as the
     * author, taken from the already validated {@code --author=Name <email>} argument.
     */
    private static Map<String, String> committerEnvironment(String authorArgument) {
        String value = authorArgument.substring("--author=".length());
        int open = value.lastIndexOf(" <");
        return Map.of(
                "GIT_COMMITTER_NAME", value.substring(0, open),
                "GIT_COMMITTER_EMAIL", value.substring(open + 2, value.length() - 1));
    }

    private String execute(Path dir, Optional<String> token, String label, List<String> command, Map<String, String> extraEnv) {
        return new String(executeBytes(dir, token, label, command, extraEnv), StandardCharsets.UTF_8);
    }

    /** Runs a fully built command and returns stdout bytes. Only {@link #run}, {@link #runBytes}, {@link #readLocalConfig} and {@link #runWrite} call this. */
    private byte[] executeBytes(Path dir, Optional<String> token, String label, List<String> command, Map<String, String> extraEnv) {
        onCommand(List.copyOf(command));
        Path askpass = null;
        Path stdout = null;
        Path stderr = null;
        Path emptyConfig = null;
        Process process = null;
        try {
            stdout = Files.createTempFile("git-stdout", ".out");
            stderr = Files.createTempFile("git-stderr", ".log");
            emptyConfig = Files.createTempFile("open-brain-empty-gitconfig", ".cfg");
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
            // only the clone's own config counts: no system or user-wide insteadOf, pushurl or credential rules
            env.put("GIT_CONFIG_NOSYSTEM", "1");
            env.put("GIT_CONFIG_GLOBAL", emptyConfig.toString().replace('\\', '/'));
            env.putAll(extraEnv);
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
                throw new GitTimeoutException("git " + label + " timed out after " + timeout.toSeconds() + " s");
            }
            if (process.exitValue() != 0) {
                String error = Files.readString(stderr, StandardCharsets.UTF_8);
                throw new GitRejectedException("git " + label + " failed (exit " + process.exitValue() + "): "
                        + scrub(error, token));
            }
            return Files.readAllBytes(stdout);
        } catch (IOException e) {
            throw new GitFailedException("git " + label + " could not run: " + scrub(e.getMessage(), token));
        } catch (InterruptedException e) {
            if (process != null) {
                kill(process);
            }
            Thread.currentThread().interrupt();
            throw new GitFailedException("git " + label + " was interrupted");
        } finally {
            deleteQuietly(askpass);
            deleteQuietly(stdout);
            deleteQuietly(stderr);
            deleteQuietly(emptyConfig);
        }
    }

    /**
     * Ends the git process and its children and waits (bounded) until they have exited, so that
     * file handles are released before the caller cleans up the working directory. On Windows a
     * process that is still shutting down keeps its directory handles open.
     */
    private static void kill(Process process) {
        process.descendants().forEach(ProcessHandle::destroyForcibly);
        process.destroyForcibly();
        try {
            process.waitFor(KILL_WAIT.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static final Duration KILL_WAIT = Duration.ofSeconds(5);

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

    /** Git could not run or did not finish. The message never contains the token. */
    public static class GitFailedException extends RuntimeException {
        public GitFailedException(String message) {
            super(message);
        }
    }

    /** Git ran to completion and exited with an error status, for example a refused push. The message is scrubbed. */
    public static class GitRejectedException extends GitFailedException {
        public GitRejectedException(String message) {
            super(message);
        }
    }

    /** Git exceeded its time limit and was stopped. This is not a refusal by the remote. */
    public static class GitTimeoutException extends GitFailedException {
        public GitTimeoutException(String message) {
            super(message);
        }
    }
}
