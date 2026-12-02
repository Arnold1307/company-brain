package dev.openbrain.ingestion.adapter.out;

import dev.openbrain.catalog.CatalogHolder;
import dev.openbrain.catalog.CommitSha;
import dev.openbrain.catalog.ProjectSource;
import dev.openbrain.catalog.SourceRef;
import dev.openbrain.ingestion.FileCommit;
import dev.openbrain.ingestion.PathGlob;
import dev.openbrain.ingestion.RepoFile;
import dev.openbrain.ingestion.application.port.GitRepositoryReader;
import dev.openbrain.platform.GitProcess;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Reads documentation through partial clones ({@code --filter=blob:none --no-checkout --sparse}) under
 * {@code <dataDir>/clones/<sourceId>}. Only the blobs of the configured documentation files are ever fetched.
 */
@Component
public class GitCliReader implements GitRepositoryReader {

    private static final Pattern BRANCH = Pattern.compile("[A-Za-z0-9_][A-Za-z0-9._/-]*");
    private static final String SEP = "\u001f";
    private static final String LOG_FORMAT = "--format=%H" + SEP + "%aI" + SEP + "%an" + SEP + "%s";

    private final Path clonesRoot;
    private final GitProcess git;
    private final Function<SourceRef, String> remoteUrl;
    private final Supplier<Optional<String>> tokenSupplier;

    @Autowired
    GitCliReader(
            CatalogHolder catalogHolder,
            GitProcess git,
            org.springframework.beans.factory.ObjectProvider<dev.openbrain.ingestion.application.port.RemoteUrlResolver>
                    remoteUrlResolver,
            @Value("${open-brain.data-dir:./data}") String dataDir) {
        this(
                Path.of(dataDir),
                git,
                remoteUrlResolver.getIfAvailable(
                        () -> ref -> trimSlash(catalogHolder.require().gitlab().baseUrl()) + "/" + ref.project() + ".git")
                        ::remoteUrl,
                () -> catalogHolder.current()
                        .map(c -> c.gitlab().serviceToken())
                        .filter(t -> !t.isBlank()));
    }

    /** @param remoteUrl the clone URL of a source; it must not contain credentials */
    public GitCliReader(Path dataDir, GitProcess git, Function<SourceRef, String> remoteUrl, Optional<String> token) {
        this(dataDir, git, remoteUrl, () -> token);
    }

    private GitCliReader(
            Path dataDir, GitProcess git, Function<SourceRef, String> remoteUrl, Supplier<Optional<String>> tokenSupplier) {
        this.clonesRoot = dataDir.resolve("clones");
        this.git = git;
        this.remoteUrl = remoteUrl;
        this.tokenSupplier = tokenSupplier;
    }

    @Override
    public synchronized Optional<CommitSha> fetch(ProjectSource source, String branch) {
        requireBranch(branch);
        Path dir = ensureClone(source);
        Optional<String> token = tokenSupplier.get();
        String heads = git.run(dir, token, List.of("ls-remote", "--heads", "origin", "refs/heads/" + branch), Map.of());
        if (heads.isBlank()) {
            return Optional.empty();
        }
        String local = "refs/remotes/origin/" + branch;
        git.run(
                dir,
                token,
                List.of("fetch", "--filter=blob:none", "--no-tags", "--force", "origin",
                        "+refs/heads/" + branch + ":" + local),
                Map.of());
        return Optional.of(new CommitSha(git.run(dir, Optional.empty(), List.of("rev-parse", local), Map.of()).strip()));
    }

    @Override
    public synchronized boolean hasBranches(ProjectSource source) {
        Path dir = ensureClone(source);
        return !git.run(dir, tokenSupplier.get(), List.of("ls-remote", "--heads", "origin"), Map.of()).isBlank();
    }

    @Override
    public List<RepoFile> readDocs(ProjectSource source, CommitSha commit) {
        Path dir = repoDir(source);
        List<Pattern> matchers = docPatterns(source).stream().map(PathGlob::toRegex).toList();
        String listing = git.run(dir, Optional.empty(), List.of("ls-tree", "-r", "-z", "--name-only", commit.value()), Map.of());
        Optional<String> token = tokenSupplier.get();
        List<RepoFile> files = new ArrayList<>();
        for (String path : listing.split("\0")) {
            if (path.isEmpty() || matchers.stream().noneMatch(m -> m.matcher(path).matches())) {
                continue;
            }
            // the blob is fetched on demand here (the promisor remote needs the token)
            String content = git.run(dir, token, List.of("show", commit.value() + ":" + path), Map.of());
            String[] meta = lastCommitOf(dir, commit.value(), path);
            files.add(new RepoFile(
                    path, content, new CommitSha(meta[0]), OffsetDateTime.parse(meta[1]).toInstant(), meta[2]));
        }
        return files;
    }

    @Override
    public List<FileCommit> history(ProjectSource source, String branch, String path, Instant since) {
        requireBranch(branch);
        String out = git.run(
                repoDir(source),
                Optional.empty(),
                List.of("log", "refs/remotes/origin/" + branch, LOG_FORMAT, "--", ":(literal)" + path),
                Map.of());
        List<FileCommit> commits = new ArrayList<>();
        for (String line : out.split("\n")) {
            if (line.isBlank()) {
                continue;
            }
            String[] f = line.split(SEP, 4);
            Instant at = OffsetDateTime.parse(f[1]).toInstant();
            if (!at.isBefore(since)) {
                commits.add(new FileCommit(new CommitSha(f[0]), at, f[2], f.length > 3 ? f[3] : ""));
            }
        }
        return commits;
    }

    @Override
    public Optional<String> readFile(ProjectSource source, CommitSha commit, String path) {
        String listing = git.run(
                repoDir(source), Optional.empty(), List.of("ls-tree", "-r", "-z", "--name-only", commit.value()), Map.of());
        if (java.util.Arrays.stream(listing.split("\0")).noneMatch(path::equals)) {
            return Optional.empty();
        }
        return Optional.of(git.run(
                repoDir(source), tokenSupplier.get(), List.of("show", commit.value() + ":" + path), Map.of()));
    }

    @Override
    public List<String> changedPaths(ProjectSource source, CommitSha a, CommitSha b) {
        String out = git.run(
                repoDir(source),
                Optional.empty(),
                List.of("diff", "--name-only", "--no-renames", "-z", a.value(), b.value()),
                Map.of());
        return Stream.of(out.split("\0")).filter(p -> !p.isEmpty()).toList();
    }

    @Override
    public int commitsSince(ProjectSource source, String branch, CommitSha from) {
        requireBranch(branch);
        String out = git.run(
                repoDir(source),
                Optional.empty(),
                List.of("rev-list", "--count", from.value() + "..refs/remotes/origin/" + branch),
                Map.of());
        return Integer.parseInt(out.strip());
    }

    @Override
    public List<String> listPaths(ProjectSource source, CommitSha commit) {
        String listing = git.run(
                repoDir(source), Optional.empty(), List.of("ls-tree", "-r", "-z", "--name-only", commit.value()), Map.of());
        return Stream.of(listing.split("\0")).filter(p -> !p.isEmpty()).toList();
    }

    @Override
    public Optional<String> readTextFile(ProjectSource source, CommitSha commit, String path) {
        if (path.isBlank() || path.startsWith("-")) {
            return Optional.empty();
        }
        Path dir = repoDir(source);
        if (!listPaths(source, commit).contains(path)) {
            return Optional.empty();
        }
        byte[] bytes = git.runBytes(dir, tokenSupplier.get(), List.of("show", commit.value() + ":" + path), Map.of());
        int prefix = Math.min(bytes.length, 8192);
        for (int i = 0; i < prefix; i++) {
            if (bytes[i] == 0) {
                return Optional.empty();
            }
        }
        try {
            String text = StandardCharsets.UTF_8
                    .newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
            return Optional.of(text);
        } catch (CharacterCodingException binary) {
            return Optional.empty();
        }
    }

    @Override
    public List<String> commitSubjectsBetween(
            ProjectSource source, CommitSha base, CommitSha head, List<String> pathSpecs, int limit) {
        if (base.equals(head) || limit <= 0) {
            return List.of();
        }
        List<String> args = new ArrayList<>();
        args.add("log");
        args.add("--format=%h %s");
        args.add("-n");
        args.add(Integer.toString(limit));
        args.add(base.value() + ".." + head.value());
        List<String> cleanSpecs = pathSpecs.stream().filter(s -> s != null && !s.isBlank()).toList();
        if (!cleanSpecs.isEmpty()) {
            args.add("--");
            for (String spec : cleanSpecs) {
                String clean = spec.startsWith("/") ? spec.substring(1) : spec;
                args.add(":(glob)" + clean);
            }
        }
        try {
            String out = git.run(repoDir(source), Optional.empty(), args, Map.of());
            return out.lines().filter(line -> !line.isBlank()).toList();
        } catch (GitProcess.GitRejectedException missingHistory) {
            return List.of();
        }
    }

    private String[] lastCommitOf(Path dir, String commit, String path) {
        String out = git.run(
                dir,
                Optional.empty(),
                List.of("log", "-1", "--format=%H" + SEP + "%aI" + SEP + "%an", commit, "--", ":(literal)" + path),
                Map.of());
        return out.strip().split(SEP, 3);
    }

    private Path repoDir(ProjectSource source) {
        return clonesRoot.resolve(Long.toString(source.ref().id().value()));
    }

    private Path ensureClone(ProjectSource source) {
        Path dir = repoDir(source);
        try {
            if (!Files.isDirectory(dir.resolve(".git"))) {
                deleteRecursively(dir);
                Files.createDirectories(clonesRoot);
                git.run(
                        clonesRoot,
                        tokenSupplier.get(),
                        List.of("clone", "--filter=blob:none", "--no-checkout", "--sparse", "--no-tags",
                                remoteUrl.apply(source.ref()), dir.getFileName().toString()),
                        Map.of());
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        List<String> setArgs = new ArrayList<>(List.of("sparse-checkout", "set", "--no-cone"));
        sparsePatterns(source).stream().map(p -> p.startsWith("/") ? p : "/" + p).forEach(setArgs::add);
        git.run(dir, Optional.empty(), setArgs, Map.of());
        return dir;
    }

    /** Sparse patterns include docs plus explicitly enabled code paths for docgen (if any). */
    private static List<String> sparsePatterns(ProjectSource source) {
        LinkedHashSet<String> patterns = new LinkedHashSet<>(docPatterns(source));
        for (String codePath : source.codePaths()) {
            if (codePath != null && !codePath.isBlank()) {
                patterns.add(codePath.strip());
            }
        }
        return List.copyOf(patterns);
    }

    /** Readme, changelog, wiki pages and the docs patterns of the configuration. */
    private static List<String> docPatterns(ProjectSource source) {
        LinkedHashSet<String> patterns = new LinkedHashSet<>();
        for (String p : Stream.concat(Stream.of(source.readme(), source.changelog()), source.docs().stream()).toList()) {
            if (p != null && !p.isBlank()) {
                patterns.add(p);
            }
        }
        patterns.add("wiki/**/*.md");
        return List.copyOf(patterns);
    }

    private static void requireBranch(String branch) {
        if (branch == null || !BRANCH.matcher(branch).matches() || branch.contains("..")) {
            throw new IllegalArgumentException("invalid branch name");
        }
    }

    private static String trimSlash(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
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
