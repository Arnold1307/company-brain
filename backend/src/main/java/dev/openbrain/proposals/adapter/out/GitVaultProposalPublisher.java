package dev.openbrain.proposals.adapter.out;

import dev.openbrain.catalog.Catalog;
import dev.openbrain.catalog.CommitSha;
import dev.openbrain.platform.GitProcess;
import dev.openbrain.proposals.ProposalCommit;
import dev.openbrain.proposals.ProposalPathRules;
import dev.openbrain.proposals.application.port.VaultProposalPublisher;
import dev.openbrain.proposals.application.port.VaultUnavailableException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** The only code path allowed to write to the configured Vault remote. */
@Component
public class GitVaultProposalPublisher implements VaultProposalPublisher {
    private static final Pattern BRANCH = Pattern.compile("open-brain/[a-z0-9][a-z0-9._-]{0,39}/[a-z0-9][a-z0-9._-]{0,79}");
    private static final Pattern OWNER = Pattern.compile("[a-z0-9][a-z0-9._-]{0,39}");
    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
    private static final Pattern TRAILER = Pattern.compile("[a-z][a-z0-9-]{0,30}/[A-Za-z0-9._-]{1,100}");
    private static final Pattern PUSH_URL_KEY = Pattern.compile("remote\\..+\\.pushurl", Pattern.CASE_INSENSITIVE);
    private static final Pattern REWRITE_KEY = Pattern.compile("url\\..+\\.(push)?insteadof", Pattern.CASE_INSENSITIVE);
    private static final int MAX_REASON = 300;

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
        if (!remoteRef(proposal.pat(), branch).isBlank()) {
            return new BranchExists(branch);
        }
        String actualBase = remoteBaseHead(proposal.pat());
        if (!actualBase.equals(proposal.baseCommit().value())) {
            return new BaseChanged(proposal.baseCommit(), actualBase);
        }

        Path worktree = worktrees.resolve(UUID.randomUUID().toString());
        boolean added = false;
        try {
            Files.createDirectories(worktrees);
            write(clone, List.of("worktree", "add", "--detach", worktree.toString(), proposal.baseCommit().value()));
            added = true;
            writeProposal(worktree, proposal.path(), proposal.newContent());
            write(worktree, List.of("add", "--", proposal.path()));
            String staged = git.run(worktree, Optional.empty(),
                    List.of("diff", "--cached", "--name-only", "--"), Map.of()).strip();
            if (!staged.equals(proposal.path())) {
                throw new IllegalStateException("proposal worktree contains changes outside the requested path");
            }
            String message = proposal.title() + "\n\nOpen-Brain-Origin: " + proposal.originTrailer();
            write(worktree, List.of("commit", "--no-gpg-sign", "--author=" + proposal.author().name() + " <"
                    + proposal.author().email() + ">", "-m", message));
            String commit = git.run(worktree, Optional.empty(), List.of("rev-parse", "HEAD"), Map.of()).strip();

            // Recheck both protected conditions immediately before the only network write.
            String headNow = remoteBaseHead(proposal.pat());
            if (!headNow.equals(proposal.baseCommit().value())) {
                return new BaseChanged(proposal.baseCommit(), headNow);
            }
            if (!remoteRef(proposal.pat(), branch).isBlank()) {
                return new BranchExists(branch);
            }
            try {
                // An explicit URL, not the remote name: no pushurl or insteadOf can change where the token goes.
                git.runWrite(worktree, proposal.pat(),
                        List.of("push", expectedRemote, "HEAD:refs/heads/" + branch), mrOptions(proposal));
            } catch (GitProcess.GitRejectedException e) {
                return new PushDenied(branch, truncate(e.getMessage()));
            }
            return new Published(branch, new CommitSha(commit));
        } catch (IOException e) {
            throw new IllegalStateException("could not prepare isolated proposal worktree", e);
        } catch (GitProcess.GitFailedException e) {
            // timeouts, interrupted or unrunnable git: the Vault could not be written, which is not a refusal
            throw new VaultUnavailableException();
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

    /**
     * The clone must fetch and push only to the configured Vault project. A second origin URL, a push URL or a URL rewrite
     * rule could send the token elsewhere, so each is refused. Only key names appear in messages, never values.
     */
    private void verifyRemote() {
        List<GitProcess.ConfigEntry> config = readConfig();
        List<String> origins = config.stream()
                .filter(e -> e.key().equalsIgnoreCase("remote.origin.url"))
                .map(GitProcess.ConfigEntry::value)
                .toList();
        if (origins.size() != 1 || !origins.getFirst().equals(expectedRemote)) {
            throw new WrongRemoteException("Vault clone origin does not match configured Vault project");
        }
        if (config.stream().anyMatch(e -> PUSH_URL_KEY.matcher(e.key()).matches())) {
            throw new WrongRemoteException("Vault clone sets a push URL; remove the remote pushurl setting");
        }
        if (config.stream().anyMatch(e -> REWRITE_KEY.matcher(e.key()).matches())) {
            throw new WrongRemoteException("Vault clone rewrites URLs; remove the insteadOf setting");
        }
    }

    private List<GitProcess.ConfigEntry> readConfig() {
        try {
            return git.readLocalConfig(clone);
        } catch (GitProcess.GitFailedException e) {
            throw new VaultUnavailableException();
        }
    }

    /** The commit a ref points to on the Vault remote, or blank. Runs with the token, because the remote may require it. */
    private String remoteRef(String pat, String branch) {
        return lsRemote(pat, "refs/heads/" + branch);
    }

    private String remoteBaseHead(String pat) {
        String result = lsRemote(pat, "refs/heads/" + mainBranch);
        if (result.isBlank()) {
            throw new IllegalStateException("configured Vault base branch is missing");
        }
        return result.split("\\s+", 2)[0];
    }

    private String lsRemote(String pat, String ref) {
        try {
            return git.run(clone, Optional.of(pat), List.of("ls-remote", "--heads", expectedRemote, ref), Map.of()).strip();
        } catch (GitProcess.GitFailedException e) {
            throw new VaultUnavailableException();
        }
    }

    private void write(Path dir, List<String> args) {
        git.runWrite(dir, "", args, Map.of());
    }

    /**
     * Writes the proposed note into the isolated worktree at the base commit. A new note must sit in the proposal folder.
     * An existing note keeps the line-break style of its original file, read here at the base commit, so the diff shows
     * only the proposed lines.
     */
    private void writeProposal(Path worktree, String path, String content) throws IOException {
        Path root = worktree.toRealPath();
        Path target = root.resolve(path).normalize();
        if (!target.startsWith(root)) throw new IllegalArgumentException("proposal path escapes worktree");
        Path current = root;
        for (Path segment : root.relativize(target)) {
            current = current.resolve(segment);
            if (Files.isSymbolicLink(current)) throw new IllegalArgumentException("proposal path traverses a symbolic link");
        }
        boolean existing = Files.isRegularFile(target);
        if (!existing && !path.startsWith(proposalFolder)) {
            throw new IllegalArgumentException("a new proposal note must be created in the configured proposal folder");
        }
        String lineBreak = existing ? lineBreakOf(Files.readAllBytes(target)) : "\n";
        String normalized = content.replace("\r\n", "\n").replace('\r', '\n');
        Files.createDirectories(target.getParent());
        Files.writeString(target, lineBreak.equals("\n") ? normalized : normalized.replace("\n", lineBreak),
                StandardCharsets.UTF_8);
    }

    private static String lineBreakOf(byte[] original) {
        String text = new String(original, StandardCharsets.UTF_8);
        if (text.contains("\r\n")) return "\r\n";
        if (text.contains("\n")) return "\n";
        return text.contains("\r") ? "\r" : "\n";
    }

    private void validate(ProposalCommit p) {
        if (p.pat() == null || p.pat().isBlank()) throw new IllegalArgumentException("PAT is required");
        if (p.ownerUsername() == null || !OWNER.matcher(p.ownerUsername()).matches()) {
            throw new IllegalArgumentException("invalid requesting GitLab username");
        }
        // The namespace comes from the authenticated requester, so one user cannot push into another user's branches.
        if (!BRANCH.matcher(p.branch()).matches() || p.branch().contains("..") || p.branch().endsWith(".lock")
                || !p.branch().startsWith("open-brain/" + p.ownerUsername() + "/")) {
            throw new IllegalArgumentException("proposal branch must be under open-brain/<requesting user>/<slug>");
        }
        if (p.path().startsWith("/") || p.path().contains("//")) {
            throw new IllegalArgumentException("proposal path must be a relative file path");
        }
        // The path policy (including the umlaut-aware character set) lives in ProposalPathRules only.
        ProposalPathRules.Result rules = ProposalPathRules.check(p.path());
        if (!rules.allowed()) {
            throw new IllegalArgumentException("proposal path is not allowed: " + rules.reason());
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

    private static String truncate(@Nullable String text) {
        if (text == null) {
            return "";
        }
        return text.length() <= MAX_REASON ? text : text.substring(0, MAX_REASON);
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
