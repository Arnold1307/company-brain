package dev.openbrain.ingestion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.openbrain.catalog.CommitSha;
import dev.openbrain.catalog.ProjectSource;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.catalog.SourceKind;
import dev.openbrain.catalog.SourceRef;
import dev.openbrain.ingestion.adapter.out.GitCliReader;
import dev.openbrain.platform.GitProcess;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GitCliReaderIT {

    private static final String TOKEN = "glpat-SECRETTOKEN1234567890";

    @TempDir Path tmp;
    TestRepo repo;
    RecordingGitProcess process;
    GitCliReader reader;
    ProjectSource cfg;
    Path dataDir;

    @BeforeEach
    void setUp() throws Exception {
        repo = new TestRepo(tmp.resolve("remote.git"), tmp.resolve("work"));
        dataDir = tmp.resolve("data");
        process = new RecordingGitProcess();
        reader = new GitCliReader(dataDir, process, ref -> repo.bare.toUri().toString(), Optional.of(TOKEN));
        cfg = new ProjectSource(
                new SourceRef(new SourceId(7), SourceKind.PROJECT, "shop/backend"),
                "Shop", "develop", "live", "CHANGELOG.md", "README.md",
                List.of("docs/**/*.md"), List.of(), List.of());
    }

    private List<RepoFile> readDocs() {
        CommitSha head = reader.fetch(cfg, "develop").orElseThrow();
        return reader.readDocs(cfg, head);
    }

    private List<String> paths(List<RepoFile> files) {
        return files.stream().map(RepoFile::path).toList();
    }

    private Path cloneDir() {
        return dataDir.resolve("clones").resolve("7");
    }

    @Test
    void readsOnlyConfiguredDocs() throws Exception {
        repo.commit("README.md", "a").commit("src/Secret.java", "b").commit("docs/x.md", "c");
        assertThat(paths(readDocs())).containsExactlyInAnyOrder("README.md", "docs/x.md");
    }

    @Test
    void readsContentAndLastCommitMetadata() throws Exception {
        repo.commit("README.md", "first").commit("docs/x.md", "c").commit("README.md", "second");
        List<RepoFile> files = readDocs();
        RepoFile readme = files.stream().filter(f -> f.path().equals("README.md")).findFirst().orElseThrow();
        assertThat(readme.content()).isEqualTo("second");
        assertThat(readme.lastAuthor()).isEqualTo("Tester");
        assertThat(readme.lastCommit()).isNotEqualTo(files.stream()
                .filter(f -> f.path().equals("docs/x.md")).findFirst().orElseThrow().lastCommit());
        assertThat(readme.lastCommit()).isEqualTo(repo.head());
        assertThat(readme.lastChangedAt()).isBefore(Instant.now().plusSeconds(5));
    }

    @Test
    void sourceCodeBlobIsNotOnDisk() throws Exception {
        repo.commit("README.md", "a").commit("src/Secret.java", "class Secret {}");
        readDocs();
        try (Stream<Path> files = Files.walk(cloneDir())) {
            assertThat(files.filter(Files::isRegularFile)
                            .filter(p -> !cloneDir().resolve(".git").equals(p) && !p.startsWith(cloneDir().resolve(".git"))))
                    .isEmpty();
        }
        String secretBlob = TestRepo.git(repo.work, "rev-parse", "HEAD:src/Secret.java").trim();
        String missing = process.run(
                cloneDir(), Optional.empty(), List.of("rev-list", "--objects", "--missing=print", "--all"), Map.of());
        assertThat(missing.lines()).as("the source blob stays missing in the partial clone").contains("?" + secretBlob);
    }

    @Test
    void readsCodePathsOnlyWhenExplicitlyEnabled() throws Exception {
        repo.commit("README.md", "a").commit("src/Secret.java", "class Secret {}");
        ProjectSource withCode = new ProjectSource(
                cfg.ref(),
                cfg.displayName(),
                cfg.developBranch(),
                cfg.liveBranch(),
                cfg.changelog(),
                cfg.readme(),
                cfg.docs(),
                cfg.vaultPaths(),
                cfg.driftIgnorePaths(),
                cfg.owners(),
                List.of("src/**"));

        CommitSha head = reader.fetch(withCode, "develop").orElseThrow();
        assertThat(paths(reader.readDocs(withCode, head))).containsExactly("README.md");
        assertThat(reader.readTextFile(withCode, head, "src/Secret.java")).contains("class Secret {}");
    }

    @Test
    void missingBranchReturnsEmpty() throws Exception {
        repo.commit("README.md", "a");
        assertThat(reader.fetch(cfg, "prod")).isEmpty();
    }

    @Test
    void forcePushIsFollowed() throws Exception {
        repo.commit("README.md", "a").commit("docs/x.md", "b");
        reader.fetch(cfg, "develop");
        repo.forcePush();
        assertThat(reader.fetch(cfg, "develop")).contains(repo.head());
    }

    @Test
    void changedPathsWorksWithoutCodeBlobs() throws Exception {
        repo.commit("README.md", "a").branchLive().commit("src/Secret.java", "b");
        CommitSha live = reader.fetch(cfg, "live").orElseThrow();
        CommitSha develop = reader.fetch(cfg, "develop").orElseThrow();
        assertThat(reader.changedPaths(cfg, live, develop)).containsExactly("src/Secret.java");
        assertThat(reader.commitsSince(cfg, "develop", live)).isEqualTo(1);
    }

    @Test
    void historyListsCommitsOfAPath() throws Exception {
        repo.commit("docs/x.md", "1").commit("README.md", "r").commit("docs/x.md", "2");
        reader.fetch(cfg, "develop");
        List<FileCommit> history = reader.history(cfg, "develop", "docs/x.md", Instant.EPOCH);
        assertThat(history).hasSize(2);
        assertThat(history.getFirst().sha()).isEqualTo(repo.head());
        assertThat(history.getFirst().author()).isEqualTo("Tester");
        assertThat(reader.history(cfg, "develop", "docs/x.md", Instant.now().plusSeconds(60))).isEmpty();
    }

    @Test
    void tokenNeverInArgsOrRemoteUrl() throws Exception {
        repo.commit("README.md", "a");
        readDocs();
        assertThat(process.recordedArgs()).isNotEmpty().noneMatch(a -> a.contains(TOKEN));
        assertThat(process.readLocalConfig(cloneDir())).noneMatch(entry -> entry.value().contains(TOKEN));
        assertThatThrownBy(() -> process.run(cloneDir(), Optional.empty(), List.of("config", "--unset", "remote.origin.url"), Map.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(Files.readString(cloneDir().resolve(".git/config"))).doesNotContain(TOKEN);
    }

    @Test
    void failureMessageNeverContainsToken() {
        assertThatThrownBy(() -> process.run(tmp, Optional.of(TOKEN), List.of("fetch", "origin"), Map.of()))
                .satisfies(e -> assertThat(e.getMessage()).doesNotContain(TOKEN));
    }

    @Test
    void umlautAndSpacePathsAreRead() throws Exception {
        repo.commit("docs/Rückgabe Prozess.md", "x");
        assertThat(paths(readDocs())).contains("docs/Rückgabe Prozess.md");
    }

    @Test
    void gitProcessRefusesWritingCommands() {
        for (String cmd : List.of("push", "commit", "merge")) {
            assertThatThrownBy(() -> process.run(tmp, Optional.empty(), List.of(cmd), Map.of()))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining(cmd);
        }
        assertThatThrownBy(() -> process.run(tmp, Optional.empty(), List.of("-c", "a=b", "push", "origin"), Map.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void gitProcessRefusesWriteBypassThroughOptions() {
        for (List<String> args : List.of(
                List.of("-c", "alias.x=push x", "x"),
                List.of("--config-env", "alias.x=SOME_ENV", "x"),
                List.of("--config-env=alias.x=SOME_ENV", "x"),
                List.of("-c", "alias.fetch=push", "fetch"),
                List.of("status"),
                List.of("pull"),
                List.of("remote", "add", "x", "y"))) {
            assertThatThrownBy(() -> process.run(tmp, Optional.empty(), args, Map.of()))
                    .as(args.toString())
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void hangingGitIsKilledAfterTheLimitAndTheLockIsReleased() {
        GitProcess hanging = new GitProcess(
                List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                        "-cp", System.getProperty("java.class.path"), HangingGit.class.getName()),
                Duration.ofSeconds(2));
        GitCliReader stuck = new GitCliReader(dataDir, hanging, ref -> "file:///nowhere", Optional.of(TOKEN));
        for (int attempt = 0; attempt < 2; attempt++) {
            long start = System.nanoTime();
            assertThatThrownBy(() -> stuck.fetch(cfg, "develop"))
                    .isInstanceOf(GitProcess.GitFailedException.class)
                    .hasMessageContaining("timed out")
                    .satisfies(e -> assertThat(e.getMessage()).doesNotContain(TOKEN));
            assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(20));
        }
    }

    /** Stands in for git: prints nothing, never ends, and keeps stdout open. */
    public static final class HangingGit {
        public static void main(String[] args) throws Exception {
            Thread.sleep(120_000);
        }
    }

    /** Keeps the arguments for the token assertions; production code keeps nothing. */
    static final class RecordingGitProcess extends GitProcess {
        private final List<String> recorded = new java.util.concurrent.CopyOnWriteArrayList<>();

        @Override
        protected void onCommand(List<String> command) {
            recorded.addAll(command);
        }

        List<String> recordedArgs() {
            return List.copyOf(recorded);
        }
    }

    /** A bare remote plus a working repository that pushes to it. */
    static final class TestRepo {
        final Path bare;
        final Path work;
        private int n;

        TestRepo(Path bare, Path work) throws Exception {
            this.bare = bare;
            this.work = work;
            Files.createDirectories(bare);
            Files.createDirectories(work);
            git(bare, "init", "--bare", "-b", "develop");
            git(bare, "config", "uploadpack.allowFilter", "true");
            git(bare, "config", "uploadpack.allowAnySHA1InWant", "true");
            git(work, "init", "-b", "develop");
            git(work, "remote", "add", "origin", bare.toString());
        }

        TestRepo commit(String path, String content) throws Exception {
            Path file = work.resolve(path);
            Files.createDirectories(file.getParent());
            Files.writeString(file, content, StandardCharsets.UTF_8);
            git(work, "add", "-A");
            git(work, "commit", "-m", "change " + (++n));
            git(work, "push", "origin", "develop");
            return this;
        }

        TestRepo branchLive() throws Exception {
            git(work, "push", "origin", "develop:refs/heads/live");
            return this;
        }

        /** Rewrites the last commit and force-pushes it. */
        void forcePush() throws Exception {
            git(work, "commit", "--amend", "-m", "rewritten", "--allow-empty");
            git(work, "push", "--force", "origin", "develop");
        }

        CommitSha head() throws Exception {
            return new CommitSha(git(work, "rev-parse", "HEAD").trim());
        }

        static String git(Path dir, String... args) throws IOException, InterruptedException {
            List<String> cmd = new ArrayList<>(List.of(
                    "git", "-c", "user.name=Tester", "-c", "user.email=t@example.com", "-c", "commit.gpgsign=false"));
            if (Files.isDirectory(dir.resolve("objects")) && Files.isRegularFile(dir.resolve("HEAD"))) {
                cmd.add("--git-dir=" + dir.toAbsolutePath());
            }
            cmd.addAll(List.of(args));
            Process p = new ProcessBuilder(cmd).directory(dir.toFile()).redirectErrorStream(true).start();
            String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (p.waitFor() != 0) {
                throw new IllegalStateException("git " + String.join(" ", args) + " failed: " + out);
            }
            return out;
        }
    }
}
