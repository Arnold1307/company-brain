package dev.openbrain.proposals.adapter.out;

import dev.openbrain.catalog.Catalog;
import dev.openbrain.catalog.CommitSha;
import dev.openbrain.catalog.SourceRef;
import dev.openbrain.proposals.GitIdentity;
import dev.openbrain.proposals.ProposalCommit;
import dev.openbrain.proposals.VaultProposalPublisher;
import dev.openbrain.platform.GitProcess;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** The only code path allowed to write to the configured Vault remote. */
@Component
public class GitVaultProposalPublisher implements VaultProposalPublisher {
    private static final Pattern BRANCH = Pattern.compile("open-brain/[a-z0-9][a-z0-9._-]{0,39}/[a-z0-9][a-z0-9._-]{0,79}");
    private static final Pattern PATH = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._/-]{0,239}");
    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
    private static final Pattern TRAILER = Pattern.compile("[a-z][a-z0-9-]{0,30}/[A-Za-z0-9._-]{1,100}");

    private final Path clone;
    private final Path worktrees;
    private final String mainBranch;
    private final String proposalFolder;
    private final String expectedRemote;
    private final GitProcess git;

    @Autowired
    public GitVaultProposalPublisher(Catalog catalog, GitProcess git, @Value("${open-brain.data-dir:./data}") String dataDir) {
        this(
                Path.of(dataDir).resolve("clones").resolve(Long.toString(catalog.vault().id().value())),
                Path.of(dataDir).resolve("proposal-worktrees"),
                catalog.vaultSettings().mainBranch(),
                catalog.vaultSettings().proposalFolder(),
                trimSlash(catalog.gitlab().baseUrl()) + "/" + catalog.vault().project() + ".git",
                git);
    }

    /** Package-visible constructor keeps tests on a local bare repository and never reads a real Catalog secret. */
    GitVaultProposalPublisher(Path clone, Path worktrees, String mainBranch, String proposalFolder,
            String expectedRemote, GitProcess git) {
        this.clone = clone;
        this.worktrees = worktrees;
        this.mainBranch = mainBranch;
        this.proposalFolder = normalizeFolder(proposalFolder);
        this.expectedRemote = expectedRemote;
        this.git = git;
    }

    @Override
    public synchronized PublishResult publish(ProposalCommit proposal) {
        validate(proposal);
        verifyRemote();
        String branch = proposal.branch();
        if (!git.run(clone, java.util.Optional.empty(),
                List.of("ls-remote", "--heads", "origin", "refs/heads/" + branch), Map.of()).isBlank()) {
            return new BranchExists(branch);
        }
        String actualBase = remoteHead(mainBranch);
        if (!actualBase.equals(proposal.baseCommit().value())) {
            return new BaseChanged(proposal.baseCommit(), actualBase);
        }

        Path worktree = worktrees.resolve(UUID.randomUUID().toString());
        boolean added = false;
        try {
            Files.createDirectories(worktrees);
            write(List.of("worktree", "add", "--detach", worktree.toString(), proposal.baseCommit().value()));
            added = true;
            writeFile(worktree, proposal.path(), proposal.newContent());
            writeIn(worktree, List.of("add", "--", proposal.path()));
            String staged = git.run(worktree, java.util.Optional.empty(),
                    List.of("diff", "--cached", "--name-only", "--"), Map.of()).strip();
            if (!staged.equals(proposal.path())) {
                throw new IllegalStateException("proposal worktree contains changes outside the requested path");
            }
            String message = proposal.title() + "\n\nOpen-Brain-Origin: " + proposal.originTrailer();
            writeIn(worktree, List.of("commit", "--no-gpg-sign", "--author=" + proposal.author().name() + " <"
                    + proposal.author().email() + ">", "-m", message));
            String commit = git.run(worktree, java.util.Optional.empty(), List.of("rev-parse", "HEAD"), Map.of()).strip();

            // Recheck both protected conditions immediately before the only network write.
            if (!remoteHead(mainBranch).equals(proposal.baseCommit().value())) {
                return new BaseChanged(proposal.baseCommit(), remoteHead(mainBranch));
            }
            if (!git.run(clone, java.util.Optional.empty(),
                    List.of("ls-remote", "--heads", "origin", "refs/heads/" + branch), Map.of()).isBlank()) {
                return new BranchExists(branch);
            }
            try {
                git.runWrite(worktree, proposal.pat(), List.of("push", "origin", "HEAD:refs/heads/" + branch), mrOptions(proposal));
            } catch (GitProcess.GitFailedException e) {
                return new PushDenied(branch);
            }
            return new Published(branch, new CommitSha(commit));
        } catch (IOException e) {
            throw new IllegalStateException("could not prepare isolated proposal worktree", e);
        } finally {
            if (added) {
                try {
                    git.runWrite(clone, "", List.of("worktree", "remove", "--force", worktree.toString()), Map.of());
                } catch (RuntimeException ignored) {
                    // Cleanup is best-effort; the worktree contains no secret and no push occurs after this point.
                }
            }
        }
    }

    private void verifyRemote() {
        String origin = git.run(clone, java.util.Optional.empty(), List.of("config", "--get", "remote.origin.url"), Map.of()).strip();
        if (!origin.equals(expectedRemote)) {
            throw new WrongRemoteException("Vault clone origin does not match configured Vault project");
        }
    }

    private String remoteHead(String branch) {
        String result = git.run(clone, java.util.Optional.empty(),
                List.of("ls-remote", "--heads", "origin", "refs/heads/" + branch), Map.of()).strip();
        if (result.isBlank()) throw new IllegalStateException("configured Vault base branch is missing");
        return result.split("\\s+", 2)[0];
    }

    private void write(List<String> args) {
        git.runWrite(clone, "", args, Map.of());
    }

    private void writeIn(Path dir, List<String> args) {
        git.runWrite(dir, "", args, Map.of());
    }

    private void writeIn(Path dir, List<String> args, Map<String, String> options) {
        git.runWrite(dir, "", args, options);
    }

    private void writeFile(Path worktree, String path, String content) throws IOException {
        Path root = worktree.toRealPath();
        Path target = root.resolve(path).normalize();
        if (!target.startsWith(root)) throw new IllegalArgumentException("proposal path escapes worktree");
        Path current = root;
        for (Path segment : root.relativize(target)) {
            current = current.resolve(segment);
            if (Files.isSymbolicLink(current)) throw new IllegalArgumentException("proposal path traverses a symbolic link");
        }
        Files.createDirectories(target.getParent());
        Files.writeString(target, content, StandardCharsets.UTF_8);
    }

    private void validate(ProposalCommit p) {
        if (p.pat() == null || p.pat().isBlank()) throw new IllegalArgumentException("PAT is required");
        if (!BRANCH.matcher(p.branch()).matches() || p.branch().contains("..") || p.branch().endsWith(".lock")) {
            throw new IllegalArgumentException("proposal branch must be under open-brain/<user>/<slug>");
        }
        if (!PATH.matcher(p.path()).matches() || p.path().contains("\\") || p.path().contains("//")
                || p.path().split("/").length < 2 || p.path().split("/")[0].equals(".git")
                || !p.path().startsWith(proposalFolder) || List.of(p.path().split("/")).contains("..")
                || List.of(p.path().split("/")).contains(".")) {
            throw new IllegalArgumentException("proposal path must be a safe file under the configured proposal folder");
        }
        if (!p.author().name().matches("[^\\r\\n<>]{1,100}") || !EMAIL.matcher(p.author().email()).matches()) {
            throw new IllegalArgumentException("invalid commit author");
        }
        if (p.title().isBlank() || p.title().length() > 200 || p.title().contains("\n") || p.title().contains("\r")) {
            throw new IllegalArgumentException("invalid merge request title");
        }
        if (p.description().length() > 4000 || p.description().contains("\u0000")) throw new IllegalArgumentException("invalid description");
        if (!TRAILER.matcher(p.originTrailer()).matches()) throw new IllegalArgumentException("invalid origin trailer");
    }

    private Map<String, String> mrOptions(ProposalCommit p) {
        return Map.of(
                "merge_request.create", "",
                "merge_request.target", mainBranch,
                "merge_request.title", p.title(),
                "merge_request.description", p.description().replace("\r\n", "\n").replace("\n", "\\n"));
    }

    private static String normalizeFolder(String value) {
        String normalized = value.replace('\\', '/');
        if (normalized.startsWith("/") || normalized.contains("..")) throw new IllegalArgumentException("invalid proposal folder");
        return normalized.endsWith("/") ? normalized : normalized + "/";
    }

    private static String trimSlash(String value) {
        return value.replaceAll("/+$", "");
    }

    public static class WrongRemoteException extends RuntimeException {
        public WrongRemoteException(String message) { super(message); }
    }
}
