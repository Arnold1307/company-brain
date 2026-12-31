package dev.openbrain.demo;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * Builds deterministic bare Git repositories under {@code <root>/demo/<name>.git} from {@code classpath:demo/<name>/commits/**}.
 * Every commit directory {@code commits/NN-<message>/} is played onto {@code main} with a fixed author and timestamp
 * ({@code 2026-10-01T10:00:00Z + NN days}); a {@code BRANCH} file containing {@code prod} points the {@code prod}
 * branch at that commit.
 */
public final class DemoRepos {

    public static final List<String> PROJECTS = List.of("demo/wissen", "demo/shop-backend", "demo/billing");
    private static final OffsetDateTime BASE_DATE =
            OffsetDateTime.of(2026, 10, 1, 10, 0, 0, 0, ZoneOffset.UTC);

    private final Path root;

    public DemoRepos(Path root) {
        this.root = root.toAbsolutePath().normalize();
    }

    public Path root() {
        return root;
    }

    public synchronized void ensure() {
        for (String project : PROJECTS) {
            String shortName = project.substring("demo/".length());
            ensureRepo(project, shortName);
        }
    }

    public String remoteUrl(String project) {
        Path bare = bareDir(project);
        return bare.toUri().toString();
    }

    public Path bareDir(String project) {
        return root.resolve(project + ".git");
    }

    private void ensureRepo(String project, String shortName) {
        Path bare = bareDir(project);
        if (Files.isDirectory(bare.resolve("objects")) && hasMainRef(bare)) {
            return;
        }
        Path work = null;
        try {
            deleteRecursively(bare);
            Files.createDirectories(bare);
            runGit(bare, Map.of(), List.of("init", "--bare", "--initial-branch=main"));
            runGit(bare, Map.of(), List.of("--git-dir=" + bare, "config", "uploadpack.allowFilter", "true"));

            work = Files.createTempDirectory("open-brain-demo-work-" + shortName + "-");
            runGit(work, Map.of(), List.of("init", "--initial-branch=main"));

            Map<String, Map<String, byte[]>> commits = loadCommitsFromClasspath(shortName);
            String prodCommitSha = null;

            for (Map.Entry<String, Map<String, byte[]>> commitEntry : commits.entrySet()) {
                String commitDirName = commitEntry.getKey();
                int dayOffset = parseDayOffset(commitDirName);
                String message = parseCommitMessage(commitDirName);
                Map<String, byte[]> files = commitEntry.getValue();

                boolean markProd = false;
                for (Map.Entry<String, byte[]> fileEntry : files.entrySet()) {
                    String relPath = fileEntry.getKey();
                    if (relPath.equals("BRANCH")) {
                        String branchText = new String(fileEntry.getValue(), StandardCharsets.UTF_8).strip();
                        if (branchText.equals("prod")) {
                            markProd = true;
                        }
                        continue;
                    }
                    Path target = work.resolve(relPath);
                    Path parent = target.getParent();
                    if (parent != null) {
                        Files.createDirectories(parent);
                    }
                    Files.write(target, fileEntry.getValue());
                }

                String isoDate = BASE_DATE.plusDays(dayOffset).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
                Map<String, String> env = Map.of(
                        "GIT_AUTHOR_NAME", "Demo",
                        "GIT_AUTHOR_EMAIL", "demo@openbrain.local",
                        "GIT_AUTHOR_DATE", isoDate,
                        "GIT_COMMITTER_NAME", "Demo",
                        "GIT_COMMITTER_EMAIL", "demo@openbrain.local",
                        "GIT_COMMITTER_DATE", isoDate);

                runGit(work, env, List.of("add", "-A"));
                runGit(work, env, List.of("-c", "commit.gpgsign=false", "commit", "--allow-empty", "-m", message));
                if (markProd) {
                    prodCommitSha = runGit(work, Map.of(), List.of("rev-parse", "HEAD")).strip();
                }
            }

            runGit(work, Map.of(), List.of("push", bare.toString(), "HEAD:refs/heads/main"));
            if (prodCommitSha != null) {
                runGit(work, Map.of(), List.of("push", bare.toString(), prodCommitSha + ":refs/heads/prod"));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally {
            if (work != null) {
                try {
                    deleteRecursively(work);
                } catch (IOException ignored) {
                }
            }
        }
    }

    private static boolean hasMainRef(Path bare) {
        try {
            String out = runGit(
                            bare,
                            Map.of(),
                            List.of("--git-dir=" + bare, "rev-parse", "--verify", "refs/heads/main"))
                    .strip();
            return !out.isEmpty();
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static Map<String, Map<String, byte[]>> loadCommitsFromClasspath(String shortName) throws IOException {
        PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
        String prefix = "demo/" + shortName + "/commits/";
        Resource[] resources = resolver.getResources("classpath*:" + prefix + "**/*");
        Map<String, Map<String, byte[]>> commits = new TreeMap<>();
        for (Resource res : resources) {
            if (!res.isReadable()) {
                continue;
            }
            String uri = res.getURL().toString().replace('\\', '/');
            int idx = uri.indexOf(prefix);
            if (idx < 0) {
                continue;
            }
            String sub = uri.substring(idx + prefix.length());
            int slash = sub.indexOf('/');
            if (slash <= 0 || slash == sub.length() - 1) {
                continue;
            }
            String commitFolder = sub.substring(0, slash);
            String fileRelPath = sub.substring(slash + 1);
            try (InputStream in = res.getInputStream()) {
                byte[] bytes = in.readAllBytes();
                commits.computeIfAbsent(commitFolder, k -> new LinkedHashMap<>()).put(fileRelPath, bytes);
            }
        }
        return commits;
    }

    private static int parseDayOffset(String folderName) {
        int dash = folderName.indexOf('-');
        String prefix = dash > 0 ? folderName.substring(0, dash) : folderName;
        try {
            return Integer.parseInt(prefix);
        } catch (NumberFormatException e) {
            return 1;
        }
    }

    private static String parseCommitMessage(String folderName) {
        int dash = folderName.indexOf('-');
        String raw = dash > 0 ? folderName.substring(dash + 1) : folderName;
        return raw.replace('-', ' ');
    }

    private static String runGit(Path dir, Map<String, String> extraEnv, List<String> args) {
        @org.jspecify.annotations.Nullable Path stdout = null;
        @org.jspecify.annotations.Nullable Path stderr = null;
        @org.jspecify.annotations.Nullable Path emptyCfg = null;
        try {
            stdout = Files.createTempFile("demo-git-out", ".txt");
            stderr = Files.createTempFile("demo-git-err", ".txt");
            emptyCfg = Files.createTempFile("demo-git-cfg", ".cfg");
            var cmd = new java.util.ArrayList<String>();
            cmd.add("git");
            cmd.addAll(List.of("-c", "core.quotepath=false", "-c", "gc.auto=0"));
            cmd.addAll(args);
            ProcessBuilder pb = new ProcessBuilder(cmd)
                    .directory(dir.toFile())
                    .redirectOutput(stdout.toFile())
                    .redirectError(stderr.toFile());
            Map<String, String> env = pb.environment();
            env.put("GIT_TERMINAL_PROMPT", "0");
            env.put("LC_ALL", "C");
            env.put("GIT_CONFIG_NOSYSTEM", "1");
            env.put("GIT_CONFIG_GLOBAL", emptyCfg.toString().replace('\\', '/'));
            env.putAll(extraEnv);
            Process p = pb.start();
            p.getOutputStream().close();
            if (!p.waitFor(60, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                throw new IllegalStateException("git timed out in DemoRepos");
            }
            if (p.exitValue() != 0) {
                throw new IllegalStateException(
                        "git failed in DemoRepos: " + Files.readString(stderr, StandardCharsets.UTF_8));
            }
            return Files.readString(stdout, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while building demo repo", e);
        } finally {
            deleteQuietly(stdout);
            deleteQuietly(stderr);
            deleteQuietly(emptyCfg);
        }
    }

    private static void deleteQuietly(@org.jspecify.annotations.Nullable Path p) {
        if (p != null) {
            try {
                Files.deleteIfExists(p);
            } catch (IOException ignored) {
            }
        }
    }

    private static void deleteRecursively(Path dir) throws IOException {
        if (Files.exists(dir)) {
            try (Stream<Path> walk = Files.walk(dir)) {
                for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) {
                    p.toFile().setWritable(true);
                    Files.delete(p);
                }
            }
        }
    }
}
