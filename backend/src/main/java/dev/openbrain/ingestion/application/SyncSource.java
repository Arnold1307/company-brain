package dev.openbrain.ingestion.application;

import dev.openbrain.catalog.Catalog;
import dev.openbrain.catalog.CatalogHolder;
import dev.openbrain.catalog.CommitSha;
import dev.openbrain.catalog.ProjectSource;
import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.catalog.SourceRef;
import dev.openbrain.catalog.VaultSettings;
import dev.openbrain.ingestion.PathGlob;
import dev.openbrain.ingestion.RepoFile;
import dev.openbrain.ingestion.events.SnapshotActivated;
import dev.openbrain.ingestion.application.port.GitRepositoryReader;
import dev.openbrain.ingestion.application.port.SyncStates;
import dev.openbrain.ingestion.domain.LinkResolver;
import dev.openbrain.ingestion.domain.MarkdownParser;
import dev.openbrain.ingestion.domain.ParsedDocument;
import dev.openbrain.ingestion.domain.ResolvedLink;
import dev.openbrain.ingestion.domain.Section;
import dev.openbrain.knowledge.DocumentInput;
import dev.openbrain.knowledge.DocumentType;
import dev.openbrain.knowledge.KnowledgeWriter;
import dev.openbrain.knowledge.LinkInput;
import dev.openbrain.knowledge.SectionInput;
import dev.openbrain.knowledge.SnapshotId;
import dev.openbrain.platform.SecretScanner;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Brings one ref of one source up to date: fetch the branch itself (nothing from a webhook is believed), read the
 * documentation files, parse them, store them as a new invisible snapshot and activate it in one step. The previous
 * state stays active until then, and stays active when anything goes wrong; the status page gets a short reason.
 * An unchanged commit does nothing. Syncs of the same source and ref run one after the other.
 */
public final class SyncSource {

    private static final Logger LOG = LoggerFactory.getLogger(SyncSource.class);
    private static final SecretScanner SECRET_SCANNER = new SecretScanner();

    static final String FETCH_FAILED = "Abruf aus GitLab fehlgeschlagen. Der letzte gute Stand bleibt sichtbar.";
    static final String BUILD_FAILED = "Aufbau des Stands fehlgeschlagen. Der letzte gute Stand bleibt sichtbar.";

    private final CatalogHolder catalogHolder;
    private final GitRepositoryReader reader;
    private final KnowledgeWriter writer;
    private final SyncStates states;
    private final Consumer<SnapshotActivated> events;
    private final Clock clock;
    private final Map<String, ReentrantLock> locks = new ConcurrentHashMap<>();

    public SyncSource(
            CatalogHolder catalogHolder,
            GitRepositoryReader reader,
            KnowledgeWriter writer,
            SyncStates states,
            Consumer<SnapshotActivated> events,
            Clock clock) {
        this.catalogHolder = catalogHolder;
        this.reader = reader;
        this.writer = writer;
        this.states = states;
        this.events = events;
        this.clock = clock;
    }

    /** What to read for one ref: the repository settings as the reader needs them, the branch and the file rules. */
    private record Target(
            SourceRef source, RefKind ref, ProjectSource project, String branch, boolean vault, List<Pattern> exclude) {}

    public void sync(SourceId sourceId, RefKind ref) {
        Optional<Target> target = target(sourceId, ref);
        if (target.isEmpty()) {
            LOG.warn("Sync of source {} ref {} skipped: not in the configuration", sourceId.value(), ref);
            return;
        }
        ReentrantLock lock = locks.computeIfAbsent(sourceId.value() + ":" + ref, k -> new ReentrantLock());
        lock.lock();
        try {
            run(target.get());
        } finally {
            lock.unlock();
        }
    }

    private void run(Target t) {
        SourceId id = t.source().id();
        Optional<CommitSha> head;
        try {
            head = reader.fetch(t.project(), t.branch());
        } catch (RuntimeException e) {
            states.failed(id, t.ref(), clock.instant(), FETCH_FAILED);
            throw e;
        }
        if (head.isEmpty()) {
            String reason = reader.hasBranches(t.project())
                    ? "Branch " + t.branch() + " nicht gefunden. Der letzte gute Stand bleibt sichtbar."
                    : "Das Repository ist leer.";
            states.failed(id, t.ref(), clock.instant(), reason);
            return;
        }
        CommitSha commit = head.get();
        Optional<CommitSha> previous = writer.activeCommit(id, t.ref());
        if (previous.equals(head)) {
            states.unchanged(id, t.ref(), clock.instant());
            return;
        }
        List<String> warnings;
        SnapshotId snapshot = null;
        try {
            List<RepoFile> files = readFiles(t, commit);
            warnings = missingFiles(t, files);
            snapshot = writer.beginSnapshot(id, t.ref(), commit);
            store(t, snapshot, files);
            writer.activate(snapshot);
        } catch (RuntimeException e) {
            fail(snapshot, id, t.ref());
            throw e;
        }
        states.succeeded(id, t.ref(), clock.instant(), warnings);
        events.accept(new SnapshotActivated(id, t.ref(), commit, previous, previous.isEmpty()));
    }

    private void fail(@Nullable SnapshotId snapshot, SourceId id, RefKind ref) {
        if (snapshot != null) {
            try {
                writer.markFailed(snapshot, BUILD_FAILED);
            } catch (RuntimeException secondary) {
                LOG.warn("Snapshot {} could not be marked failed", snapshot.value(), secondary);
            }
        }
        states.failed(id, ref, clock.instant(), snapshot == null ? FETCH_FAILED : BUILD_FAILED);
    }

    private List<RepoFile> readFiles(Target t, CommitSha commit) {
        List<RepoFile> files = reader.readDocs(t.project(), commit);
        if (t.exclude().isEmpty()) {
            return files;
        }
        return files.stream()
                .filter(f -> t.exclude().stream().noneMatch(p -> p.matcher(f.path()).matches()))
                .toList();
    }

    /** The configured readme and changelog are expected; a missing one is a warning, not a failure. */
    private static List<String> missingFiles(Target t, List<RepoFile> files) {
        if (t.vault()) {
            return List.of();
        }
        Set<String> present = new HashSet<>();
        files.forEach(f -> present.add(f.path()));
        List<String> missing = new ArrayList<>();
        for (String expected : List.of(t.project().changelog(), t.project().readme())) {
            if (!expected.isBlank() && !present.contains(expected)) {
                missing.add(expected + " fehlt");
            }
        }
        return missing;
    }

    private void store(Target t, SnapshotId snapshot, List<RepoFile> files) {
        Set<String> paths = new HashSet<>();
        files.forEach(f -> paths.add(f.path()));
        Map<String, Integer> behindByCommit = new HashMap<>();
        for (RepoFile file : files) {
            ParsedDocument parsed = MarkdownParser.parse(file.path(), file.content());
            writer.addDocument(snapshot, toInput(t, file, parsed, paths));
            int behind = behindByCommit.computeIfAbsent(
                    file.lastCommit().value(), c -> reader.commitsSince(t.project(), t.branch(), file.lastCommit()));
            writer.recordCommitsBehind(snapshot, file.path(), behind);
        }
    }

    private static DocumentInput toInput(Target t, RepoFile file, ParsedDocument parsed, Set<String> allPaths) {
        List<SectionInput> sections = new ArrayList<>();
        for (Section s : parsed.sections()) {
            String safeText = SECRET_SCANNER.mask(s.text());
            // the masked check runs on the raw section text, before the text is stored
            boolean masked = !safeText.equals(s.text());
            sections.add(new SectionInput(s.headingPath(), s.anchor(), safeText,
                    masked ? sha256(safeText) : s.contentHash(), masked));
        }
        List<LinkInput> links = new ArrayList<>();
        for (ResolvedLink r : LinkResolver.resolve(parsed.links(), allPaths)) {
            var link = r.link();
            links.add(switch (r.state()) {
                // a link to a heading of the same note has no target path of its own: it points at the note itself
                case RESOLVED -> new LinkInput(
                        link.target(), link.heading(), link.alias(), link.embed(), LinkInput.Status.RESOLVED,
                        r.targetPaths().isEmpty() ? file.path() : r.targetPaths().getFirst());
                case AMBIGUOUS -> new LinkInput(
                        link.target(), link.heading(), link.alias(), link.embed(), LinkInput.Status.AMBIGUOUS, null);
                case DEAD -> new LinkInput(
                        link.target(), link.heading(), link.alias(), link.embed(), LinkInput.Status.DEAD, null);
            });
        }
        return new DocumentInput(
                file.path(), typeOf(t, file.path()), parsed.title(), parsed.frontmatter(), parsed.tags(), links,
                sections, file.lastCommit(), file.lastChangedAt(), file.lastAuthor());
    }

    private static String sha256(String value) {
        try {
            byte[] hash = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(hash);
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }

    private static DocumentType typeOf(Target t, String path) {
        if (t.vault()) {
            return DocumentType.NOTE;
        }
        if (path.equals(t.project().readme())) {
            return DocumentType.README;
        }
        if (path.equals(t.project().changelog())) {
            return DocumentType.CHANGELOG;
        }
        return DocumentType.DOC;
    }

    private Optional<Target> target(SourceId id, RefKind ref) {
        Optional<Catalog> maybe = catalogHolder.current();
        if (maybe.isEmpty()) {
            return Optional.empty();
        }
        Catalog catalog = maybe.get();
        if (catalog.vault().id().equals(id)) {
            if (ref != RefKind.MAIN) {
                return Optional.empty();
            }
            VaultSettings settings = catalog.vaultSettings();
            // the reader knows projects only: the vault is read like one whose "docs" are the include patterns
            ProjectSource asProject = new ProjectSource(
                    catalog.vault(), "Vault", settings.mainBranch(), settings.mainBranch(), "", "",
                    settings.include(), List.of(), List.of());
            return Optional.of(new Target(
                    catalog.vault(), ref, asProject, settings.mainBranch(), true,
                    settings.exclude().stream().map(PathGlob::toRegex).toList()));
        }
        for (ProjectSource p : catalog.projects()) {
            if (p.ref().id().equals(id)) {
                return switch (ref) {
                    case DEVELOP -> Optional.of(new Target(p.ref(), ref, p, p.developBranch(), false, List.of()));
                    case LIVE -> Optional.of(new Target(p.ref(), ref, p, p.liveBranch(), false, List.of()));
                    case MAIN -> Optional.empty();
                };
            }
        }
        return Optional.empty();
    }
}
