package dev.openbrain.platform;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Runs the native {@code git} for reading. The token reaches git only through a {@code GIT_ASKPASS} script and an
 * environment variable: never in the arguments, never in the remote URL, never in an error message.
 *
 * <p>This class refuses {@code push}, {@code commit} and {@code merge}; the publisher gets its own write method
 * (Task 30).
 */
@Component
public class GitProcess {

    static final String TOKEN_VARIABLE = "OPEN_BRAIN_GIT_TOKEN";
    private static final Set<String> WRITING_COMMANDS = Set.of("push", "commit", "merge");
    /** Global git options that take the next argument as their value. */
    private static final Set<String> OPTIONS_WITH_VALUE = Set.of("-c", "-C", "--git-dir", "--work-tree", "--namespace");
    private static final long TIMEOUT_MINUTES = 15;

    private final List<String> recordedArgs = new CopyOnWriteArrayList<>();

    /** Every argument handed to git so far (for tests that prove the token is not among them). */
    public List<String> recordedArgs() {
        return List.copyOf(recordedArgs);
    }

    /**
     * Runs {@code git <args>} in {@code dir} and returns its standard output.
     *
     * @param pushOptions only meaningful for a push, which this method refuses; it must be empty
     * @throws IllegalArgumentException for {@code push}, {@code commit}, {@code merge} or non-empty push options
     * @throws GitFailedException if git exits with an error
     */
    public String run(Path dir, Optional<String> token, List<String> args, Map<String, String> pushOptions) {
        String subcommand = subcommandOf(args);
        if (WRITING_COMMANDS.contains(subcommand)) {
            throw new IllegalArgumentException("git " + subcommand + " is not allowed for reading");
        }
        if (!pushOptions.isEmpty()) {
            throw new IllegalArgumentException("push options are not allowed for reading");
        }
        List<String> command = new ArrayList<>(
                List.of("git", "-c", "core.quotepath=false", "-c", "credential.helper=", "-c", "gc.auto=0"));
        command.addAll(args);
        recordedArgs.addAll(command);

        @Nullable Path askpass = null;
        @Nullable Path stderr = null;
        try {
            stderr = Files.createTempFile("git-stderr", ".log");
            ProcessBuilder builder = new ProcessBuilder(command)
                    .directory(dir.toFile())
                    .redirectError(stderr.toFile());
            Map<String, String> env = builder.environment();
            env.put("GIT_TERMINAL_PROMPT", "0");
            env.put("LC_ALL", "C");
            env.remove("GIT_ASKPASS");
            env.remove(TOKEN_VARIABLE);
            if (token.isPresent()) {
                askpass = writeAskpassScript();
                env.put("GIT_ASKPASS", askpass.toString().replace('\\', '/'));
                env.put(TOKEN_VARIABLE, token.get());
            }
            Process process = builder.start();
            process.getOutputStream().close();
            byte[] stdout = process.getInputStream().readAllBytes();
            if (!process.waitFor(TIMEOUT_MINUTES, TimeUnit.MINUTES)) {
                process.destroyForcibly();
                throw new GitFailedException("git " + subcommand + " timed out");
            }
            if (process.exitValue() != 0) {
                String error = Files.readString(stderr, StandardCharsets.UTF_8);
                throw new GitFailedException("git " + subcommand + " failed (exit " + process.exitValue() + "): "
                        + scrub(error, token));
            }
            return new String(stdout, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new GitFailedException("git " + subcommand + " could not run: " + scrub(e.getMessage(), token));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new GitFailedException("git " + subcommand + " was interrupted");
        } finally {
            deleteQuietly(askpass);
            deleteQuietly(stderr);
        }
    }

    private static String subcommandOf(List<String> args) {
        for (int i = 0; i < args.size(); i++) {
            String arg = args.get(i);
            if (OPTIONS_WITH_VALUE.contains(arg)) {
                i++;
            } else if (!arg.startsWith("-")) {
                return arg;
            }
        }
        return "";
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
