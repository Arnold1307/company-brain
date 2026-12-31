package dev.openbrain.ingestion;

import dev.openbrain.catalog.CommitSha;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/** A bare "GitLab" repository plus a working copy that pushes to it; the default branch is {@code main}. */
final class SyncTestRemote {

    final Path bare;
    final Path work;
    private int n;

    SyncTestRemote(Path root, String name) throws Exception {
        this.bare = root.resolve(name + ".git");
        this.work = root.resolve(name + "-work");
        Files.createDirectories(bare);
        Files.createDirectories(work);
        git(bare, "init", "--bare", "-b", "main");
        git(bare, "config", "uploadpack.allowFilter", "true");
        git(bare, "config", "uploadpack.allowAnySHA1InWant", "true");
        git(work, "init", "-b", "main");
        git(work, "remote", "add", "origin", bare.toString());
    }

    /** A repository without any commit. */
    static SyncTestRemote empty(Path root, String name) throws Exception {
        return new SyncTestRemote(root, name);
    }

    SyncTestRemote commit(String path, String content) throws Exception {
        return commit(path, content, null);
    }

    SyncTestRemote commit(String path, String content, @Nullable Instant at) throws Exception {
        Path file = work.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content, StandardCharsets.UTF_8);
        git(work, "add", "-A");
        String message = "change " + (++n);
        if (at == null) {
            git(work, "commit", "-m", message);
        } else {
            git(work, Map.of("GIT_AUTHOR_DATE", at.toString(), "GIT_COMMITTER_DATE", at.toString()), "commit", "-m", message);
        }
        git(work, "push", "origin", "main");
        return this;
    }

    SyncTestRemote delete(String path) throws Exception {
        git(work, "rm", path);
        git(work, "commit", "-m", "remove " + path);
        git(work, "push", "origin", "main");
        return this;
    }

    /** Creates or moves the branch to the current head of {@code main}. */
    SyncTestRemote publish(String branch) throws Exception {
        git(work, "push", "--force", "origin", "main:refs/heads/" + branch);
        return this;
    }

    SyncTestRemote commitOnBranch(String targetBranch, String path, String content) throws Exception {
        String workBranch = "task-test-" + targetBranch;
        git(work, "checkout", "-b", workBranch);
        Path file = work.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content, StandardCharsets.UTF_8);
        git(work, "add", "-A");
        git(work, "commit", "-m", "hotfix " + (++n));
        git(work, "push", "origin", "HEAD:refs/heads/" + targetBranch);
        git(work, "checkout", "main");
        return this;
    }

    SyncTestRemote deleteBranch(String branch) throws Exception {
        git(bare, "branch", "-D", branch);
        return this;
    }

    /** Rewrites the last commit of {@code main} and force-pushes it. */
    SyncTestRemote forcePush() throws Exception {
        git(work, "commit", "--amend", "-m", "rewritten", "--allow-empty");
        git(work, "push", "--force", "origin", "main");
        return this;
    }

    CommitSha head() throws Exception {
        return new CommitSha(git(work, "rev-parse", "HEAD").trim());
    }

    private static String git(Path dir, String... args) throws IOException, InterruptedException {
        return git(dir, Map.of(), args);
    }

    private static String git(Path dir, Map<String, String> environment, String... args) throws IOException, InterruptedException {
        List<String> cmd = new ArrayList<>(List.of(
                "git", "-c", "user.name=Tester", "-c", "user.email=t@example.com", "-c", "commit.gpgsign=false"));
        if (Files.isDirectory(dir.resolve("objects")) && Files.isRegularFile(dir.resolve("HEAD"))) {
            cmd.add("--git-dir=" + dir.toAbsolutePath());
        }
        cmd.addAll(List.of(args));
        ProcessBuilder builder = new ProcessBuilder(cmd).directory(dir.toFile()).redirectErrorStream(true);
        builder.environment().putAll(environment);
        Process p = builder.start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (p.waitFor() != 0) {
            throw new IllegalStateException("git " + String.join(" ", args) + " failed: " + out);
        }
        return out;
    }
}
