package dev.openbrain.proposals.adapter.out;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.openbrain.catalog.CommitSha;
import dev.openbrain.platform.GitProcess;
import dev.openbrain.proposals.GitIdentity;
import dev.openbrain.proposals.ProposalCommit;
import dev.openbrain.proposals.application.port.VaultProposalPublisher;
import dev.openbrain.proposals.application.port.VaultUnavailableException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GitVaultProposalPublisherIT {
    private static final String TOKEN = "glpat-secret-test-token-123456";
    @TempDir Path temp;
    private Path bare;
    private Path clone;
    private CommitSha base;
    private CapturingGitProcess git;
    private GitVaultProposalPublisher publisher;

    @BeforeEach
    void setUp() throws Exception {
        bare = temp.resolve("vault.git");
        Path seed = temp.resolve("seed");
        Files.createDirectories(bare);
        Files.createDirectories(seed);
        git(seed, "init", "-b", "main");
        git(seed, "-c", "user.name=Vault", "-c", "user.email=vault@example.test", "commit", "--allow-empty", "-m", "base");
        git(seed, "remote", "add", "origin", bare.toString());
        git(bare, "init", "--bare", "-b", "main");
        git(seed, "push", "origin", "main");
        git(bare, "config", "receive.advertisePushOptions", "true");
        base = new CommitSha(git(seed, "rev-parse", "HEAD").strip());
        clone = temp.resolve("data/clones/1");
        git(temp, "clone", bare.toString(), clone.toString());
        this.git = new CapturingGitProcess();
        publisher = new GitVaultProposalPublisher(clone, temp.resolve("worktrees"), "main", "inbox/", bare.toString(), git);
    }

    @Test void pushesOnlyOneFileWithMergeRequestOptionsAndAttribution() throws Exception {
        var result = publisher.publish(proposal());
        assertThat(result).isInstanceOf(VaultProposalPublisher.Published.class);
        assertThat(git(bare, "diff-tree", "--no-commit-id", "--name-only", "-r", "refs/heads/open-brain/mara/retouren-9c1").strip())
                .isEqualTo("inbox/retouren.md");
        String message = git(bare, "log", "-1", "--format=%an%n%B", "refs/heads/open-brain/mara/retouren-9c1");
        assertThat(message).contains("Mara Weber", "Open-Brain-Origin: finding/7");
        assertThat(git.commands.toString()).contains("merge_request.create", "merge_request.target=main", "merge_request.title=Retourenregel");
        assertThat(git.commands.toString()).doesNotContain(TOKEN);
        assertThat(git(bare, "rev-parse", "refs/heads/main").strip()).isEqualTo(base.value());
    }

    @Test void cleansUpItsWorktreeAfterPublishing() throws Exception {
        publisher.publish(proposal());
        try (Stream<Path> leftovers = Files.list(temp.resolve("worktrees"))) {
            assertThat(leftovers).as("proposal worktree directories left behind").isEmpty();
        }
        long registered = git(clone, "worktree", "list", "--porcelain").lines().filter(l -> l.startsWith("worktree ")).count();
        assertThat(registered).as("worktrees registered in the clone (only the clone itself expected)").isEqualTo(1);
    }

    @Test void refusesMainAndBranchesOutsideNamespace() {
        assertThatThrownBy(() -> publisher.publish(proposal().withBranch("main"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> publisher.publish(proposal().withBranch("feature/x"))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test void refusesBranchInAnotherUsersNamespace() throws Exception {
        assertThatThrownBy(() -> publisher.publish(proposal().withBranch("open-brain/other/retouren-9c1")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(git(bare, "for-each-ref", "--format=%(refname)")).doesNotContain("open-brain/other/");
    }

    @Test void refusesForeignRemoteAndDoesNotWriteToIt() throws Exception {
        Path foreign = temp.resolve("foreign.git");
        Files.createDirectories(foreign);
        git(foreign, "init", "--bare", "-b", "main");
        Path foreignClone = temp.resolve("foreign-clone");
        git(temp, "clone", bare.toString(), foreignClone.toString());
        git(foreignClone, "remote", "set-url", "origin", foreign.toString());
        var wrong = new GitVaultProposalPublisher(foreignClone, temp.resolve("foreign-worktrees"), "main", "inbox/", bare.toString(), new GitProcess());
        assertThatThrownBy(() -> wrong.publish(proposal())).isInstanceOf(GitVaultProposalPublisher.WrongRemoteException.class);
        assertThat(git(foreign, "for-each-ref", "--format=%(refname)")).isBlank();
    }

    @Test void refusesPushUrlOrUrlRewriteRuleThatCouldRedirectTheToken() throws Exception {
        Path foreign = temp.resolve("foreign.git");
        Files.createDirectories(foreign);
        git(foreign, "init", "--bare", "-b", "main");

        git(clone, "config", "remote.origin.pushurl", foreign.toString());
        assertThatThrownBy(() -> publisher.publish(proposal())).isInstanceOf(GitVaultProposalPublisher.WrongRemoteException.class);
        git(clone, "config", "--unset", "remote.origin.pushurl");

        git(clone, "config", "url." + foreign + ".insteadOf", bare.toString());
        assertThatThrownBy(() -> publisher.publish(proposal())).isInstanceOf(GitVaultProposalPublisher.WrongRemoteException.class);

        assertThat(git(foreign, "for-each-ref", "--format=%(refname)")).isBlank();
        assertThat(git(bare, "for-each-ref", "--format=%(refname)")).doesNotContain("open-brain/");
        assertThat(git.commands.toString()).doesNotContain(TOKEN);
    }

    @Test void unreachableVaultIsUnavailableNotAnErrorWithTheToken() throws Exception {
        Path missing = temp.resolve("missing.git");
        git(clone, "remote", "set-url", "origin", missing.toString());
        var broken = new GitVaultProposalPublisher(clone, temp.resolve("broken-worktrees"), "main", "inbox/", missing.toString(), git);
        assertThatThrownBy(() -> broken.publish(proposal()))
                .isInstanceOf(VaultUnavailableException.class)
                .satisfies(e -> assertThat(e.getMessage()).doesNotContain(TOKEN));
        assertThat(git.commands.toString()).doesNotContain(TOKEN);
    }

    @Test void pushTimeoutIsNotCountedAsRefusal() throws Exception {
        Path hook = bare.resolve("hooks/pre-receive");
        Files.writeString(hook, "#!/bin/sh\nsleep 30\n", StandardCharsets.UTF_8);
        hook.toFile().setExecutable(true, false);
        var slow = new GitVaultProposalPublisher(clone, temp.resolve("slow-worktrees"), "main", "inbox/", bare.toString(),
                new GitProcess(List.of("git"), Duration.ofSeconds(3)));
        assertThatThrownBy(() -> slow.publish(proposal())).isInstanceOf(VaultUnavailableException.class);
        assertThat(git(bare, "rev-parse", "refs/heads/main").strip()).isEqualTo(base.value());
    }

    @Test void pushRejectionMapsToPushDeniedWithReason() throws Exception {
        Path hook = bare.resolve("hooks/pre-receive");
        Files.writeString(hook, "#!/bin/sh\nexit 1\n", StandardCharsets.UTF_8);
        hook.toFile().setExecutable(true, false);
        var result = publisher.publish(proposal());
        assertThat(result).isInstanceOf(VaultProposalPublisher.PushDenied.class);
        assertThat(((VaultProposalPublisher.PushDenied) result).reason()).contains("git push failed").doesNotContain(TOKEN);
        assertThat(git(bare, "rev-parse", "refs/heads/main").strip()).isEqualTo(base.value());
    }

    @Test void rejectsStaleBaseAndUnsafePathAndDoesNotExposeToken() throws Exception {
        assertThat(publisher.publish(proposal().withBaseCommit(new CommitSha("0000000000000000000000000000000000000000"))))
                .isInstanceOf(VaultProposalPublisher.BaseChanged.class);
        assertThatThrownBy(() -> publisher.publish(proposal().withPath("inbox/../secret.md"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> publisher.publish(proposal().withPath("inbox/.obsidian/app.md"))).isInstanceOf(IllegalArgumentException.class);
        assertThat(git.commands.toString()).doesNotContain(TOKEN);
    }

    @Test void existingBranchIsReportedAndMainNeverMoves() throws Exception {
        publisher.publish(proposal());
        assertThat(publisher.publish(proposal())).isInstanceOf(VaultProposalPublisher.BranchExists.class);
        assertThat(git(bare, "rev-parse", "refs/heads/main").strip()).isEqualTo(base.value());
    }

    @Test void multilineDescriptionIsEncodedAsSinglePushOption() throws Exception {
        publisher.publish(proposal().withDescription("erste Zeile\nzweite Zeile"));
        List<String> push = git.commands.stream().filter(c -> c.contains("push")).findFirst().orElseThrow();
        assertThat(push).contains("merge_request.description=erste Zeile\\nzweite Zeile");
    }

    @Test void umlautNotePathIsPublishedAsOneFile() throws Exception {
        var result = publisher.publish(proposal().withPath("inbox/Rückgabe Prozess.md"));
        assertThat(result).isInstanceOf(VaultProposalPublisher.Published.class);
        assertThat(git(bare, "-c", "core.quotepath=false", "diff-tree", "--no-commit-id", "--name-only", "-r",
                "refs/heads/open-brain/mara/retouren-9c1").strip()).isEqualTo("inbox/Rückgabe Prozess.md");
    }

    @Test void existingNoteKeepsItsOriginalLineBreaksAndChangesOnlyTheProposedLines() throws Exception {
        commitToMain("inbox/bestand.md", "eins\r\nzwei\r\ndrei\r\n");
        var proposal = new ProposalCommit(TOKEN, new GitIdentity("Mara Weber", "mara@example.test"), "mara",
                "open-brain/mara/bestand-1a2b3c", "inbox/bestand.md", "eins\nzwei\nDREI\n", base,
                "Bestand", "Beschreibung", "finding/7");
        var result = publisher.publish(proposal);
        assertThat(result).isInstanceOf(VaultProposalPublisher.Published.class);
        assertThat(git(bare, "show", "refs/heads/open-brain/mara/bestand-1a2b3c:inbox/bestand.md"))
                .isEqualTo("eins\r\nzwei\r\nDREI\r\n");
        assertThat(git(bare, "diff", "--numstat", base.value(), "refs/heads/open-brain/mara/bestand-1a2b3c").strip())
                .isEqualTo("1\t1\tinbox/bestand.md");
    }

    @Test void newNoteOutsideTheProposalFolderIsRefusedBeforeAnyPush() throws Exception {
        assertThatThrownBy(() -> publisher.publish(proposal().withPath("fachlich/neu.md")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(git(bare, "for-each-ref", "refs/heads/open-brain").strip()).isEmpty();
    }

    @Test void publishesMultipleFilesOutsideProposalFolderInOneCommitWhenAllowed() throws Exception {
        var batch = new ProposalCommit(
                TOKEN,
                new GitIdentity("Mara Weber", "mara@example.test"),
                "mara",
                "open-brain/mara/doku-shop-4",
                List.of(
                        new ProposalCommit.FileChange("generiert/shop/spezifikation/index.md", "# Index\n"),
                        new ProposalCommit.FileChange("generiert/shop/spezifikation/order.md", "# Order\n")),
                true,
                base,
                "Doku aus shop/backend @ abc1234",
                "Automatisch erzeugte Doku",
                "docgen/4");

        var result = publisher.publish(batch);
        assertThat(result).isInstanceOf(VaultProposalPublisher.Published.class);
        String files = git(bare, "diff-tree", "--no-commit-id", "--name-only", "-r",
                "refs/heads/open-brain/mara/doku-shop-4").strip();
        assertThat(files.lines()).containsExactlyInAnyOrder(
                "generiert/shop/spezifikation/index.md",
                "generiert/shop/spezifikation/order.md");
        assertThat(git.commands.toString()).doesNotContain(TOKEN);
    }

    /** Adds one commit to main in the bare Vault, moves the base to it and fetches it into the clone. */
    private void commitToMain(String path, String content) throws Exception {
        Path seed = temp.resolve("seed");
        Files.createDirectories(seed.resolve(path).getParent());
        Files.write(seed.resolve(path), content.getBytes(StandardCharsets.UTF_8));
        // The seed must store the bytes as written; a Windows autocrlf setting would turn CRLF into LF in the blob.
        git(seed, "-c", "core.autocrlf=false", "add", "--", path);
        git(seed, "-c", "core.autocrlf=false", "commit", "-m", "add " + path);
        git(seed, "push", "origin", "main");
        base = new CommitSha(git(seed, "rev-parse", "HEAD").strip());
        git(clone, "fetch", "origin");
    }

    private ProposalCommit proposal() {
        return new ProposalCommit(TOKEN, new GitIdentity("Mara Weber", "mara@example.test"), "mara",
                "open-brain/mara/retouren-9c1", "inbox/retouren.md", "# Retouren\nFrist: 30 Tage\n", base,
                "Retourenregel", "Beschreibung", "finding/7");
    }

    private static String git(Path dir, String... args) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>(List.of("git", "-c", "user.name=Test", "-c", "user.email=test@example.test", "-c", "commit.gpgsign=false"));
        if (Files.isDirectory(dir.resolve("objects")) && Files.isRegularFile(dir.resolve("HEAD"))) {
            command.add("--git-dir=" + dir.toAbsolutePath());
        }
        command.addAll(List.of(args));
        Process p = new ProcessBuilder(command).directory(dir.toFile()).redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (p.waitFor() != 0) throw new IllegalStateException(out);
        return out;
    }

    private static final class CapturingGitProcess extends GitProcess {
        private final List<List<String>> commands = new ArrayList<>();
        CapturingGitProcess() { super(List.of("git"), Duration.ofSeconds(10)); }
        @Override protected void onCommand(List<String> command) { commands.add(command); }
    }
}
