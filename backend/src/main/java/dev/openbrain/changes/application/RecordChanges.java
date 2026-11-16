package dev.openbrain.changes.application;

import dev.openbrain.catalog.Catalog;
import dev.openbrain.catalog.CatalogHolder;
import dev.openbrain.catalog.CommitSha;
import dev.openbrain.catalog.ProjectSource;
import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.changes.ChangeKind;
import dev.openbrain.changes.LiveStage;
import dev.openbrain.changes.application.port.ChangeRepository;
import dev.openbrain.changes.application.port.ChangeRepository.Candidate;
import dev.openbrain.changes.application.port.ChangeRepository.UpsertResult;
import dev.openbrain.changes.domain.ChangelogEntry;
import dev.openbrain.changes.domain.ChangelogParser;
import dev.openbrain.changes.domain.Structured;
import dev.openbrain.ingestion.FileCommit;
import dev.openbrain.ingestion.RepoFile;
import dev.openbrain.ingestion.application.port.GitRepositoryReader;
import dev.openbrain.ingestion.events.SnapshotActivated;
import dev.openbrain.platform.events.ChangesRecorded;
import dev.openbrain.platform.events.RecordedChange;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Records changes from an activated documentation snapshot; Git dates, rather than heading dates, are authoritative. */
@Service
public class RecordChanges {

    private static final Duration BACKFILL = Duration.ofDays(90);
    private final CatalogHolder catalogHolder;
    private final GitRepositoryReader reader;
    private final ChangeRepository changes;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public RecordChanges(
            CatalogHolder catalogHolder,
            GitRepositoryReader reader,
            ChangeRepository changes,
            ApplicationEventPublisher events,
            Clock clock) {
        this.catalogHolder = catalogHolder;
        this.reader = reader;
        this.changes = changes;
        this.events = events;
        this.clock = clock;
    }

    @EventListener
    @Transactional
    public void record(SnapshotActivated event) {
        Instant now = clock.instant();
        Catalog catalog = catalogHolder.require();
        Optional<ProjectSource> project = catalog.projects().stream()
                .filter(p -> p.ref().id().equals(event.source()))
                .findFirst();
        if (project.isPresent()) {
            recordProject(project.get(), event, now);
        } else if (catalog.vault().id().equals(event.source())) {
            recordVault(catalog, event, now);
        }
    }

    private void recordProject(ProjectSource project, SnapshotActivated event, Instant now) {
        String branch = event.ref() == RefKind.LIVE ? project.liveBranch() : project.developBranch();
        if (project.changelog().isBlank()) return;
        Optional<String> content = reader.readFile(project, event.commit(), project.changelog());
        if (content.isEmpty()) return;

        List<FileCommit> allHistory = reader.history(project, branch, project.changelog(), Instant.EPOCH);
        if (allHistory.isEmpty()) return;

        Instant cutoff = now.minus(BACKFILL);
        List<FileCommit> recentCommits = new ArrayList<>();
        FileCommit boundaryCommit = null;
        for (FileCommit fc : allHistory) {
            if (!fc.at().isBefore(cutoff)) {
                recentCommits.add(fc);
            } else if (boundaryCommit == null) {
                boundaryCommit = fc;
                break;
            }
        }
        if (recentCommits.isEmpty()) return;

        List<Candidate> candidates = new ArrayList<>();
        List<String> categories = new ArrayList<>();
        var parsed = ChangelogParser.parse(content.get());

        if (parsed instanceof Structured structured) {
            List<FileCommit> commitsToInspect = new ArrayList<>(recentCommits);
            if (boundaryCommit != null) {
                commitsToInspect.add(boundaryCommit);
            }

            Map<CommitSha, Set<String>> keysByCommit = new LinkedHashMap<>();
            for (FileCommit fc : commitsToInspect) {
                Optional<String> atCommit = reader.readFile(project, fc.sha(), project.changelog());
                if (atCommit.isEmpty()) continue;
                var parsedAtCommit = ChangelogParser.parse(atCommit.get());
                Set<String> keys = parsedAtCommit instanceof Structured s
                        ? s.entries().stream().map(ChangelogEntry::normalizedKey).collect(Collectors.toSet())
                        : Set.of();
                keysByCommit.put(fc.sha(), keys);
            }

            Set<String> boundaryKeys = boundaryCommit != null
                    ? keysByCommit.getOrDefault(boundaryCommit.sha(), Set.of())
                    : Set.of();

            for (ChangelogEntry entry : structured.entries()) {
                if (boundaryKeys.contains(entry.normalizedKey())) {
                    continue;
                }
                FileCommit introducing = null;
                for (FileCommit fc : recentCommits) {
                    Set<String> keys = keysByCommit.get(fc.sha());
                    if (keys != null && keys.contains(entry.normalizedKey())) {
                        introducing = fc;
                    }
                }
                if (introducing != null) {
                    candidates.add(new Candidate(
                            event.source(), ChangeKind.CHANGELOG, entry.normalizedKey(), introducing.at(),
                            introducing.author(), introducing.sha().value(), project.changelog(),
                            entry.version().orElse(null), entry.text()));
                    categories.add(entry.category().name());
                }
            }
        } else {
            String text = ((dev.openbrain.changes.domain.Unrecognized) parsed).content().strip();
            if (!text.isBlank()) {
                FileCommit occurrence = recentCommits.getFirst();
                Optional<String> previous = event.previous()
                        .flatMap(commit -> reader.readFile(project, commit, project.changelog()));
                if (previous.isEmpty() && recentCommits.size() > 1) {
                    previous = reader.readFile(project, recentCommits.get(1).sha(), project.changelog());
                }
                List<String> oldLines = previous.stream()
                        .flatMap(String::lines)
                        .map(String::strip)
                        .filter(value -> !value.isBlank())
                        .toList();
                for (String addedLine : text.lines().map(String::strip).filter(value -> !value.isBlank()).toList()) {
                    if (oldLines.contains(addedLine)) continue;
                    String normalized = addedLine.replaceAll("\\s+", " ").toLowerCase(java.util.Locale.ROOT);
                    String key = hash("CHANGELOG:" + normalized);
                    candidates.add(new Candidate(event.source(), ChangeKind.CHANGELOG, key, occurrence.at(),
                            occurrence.author(), occurrence.sha().value(), project.changelog(), null, addedLine));
                    categories.add(ChangelogEntry.Category.OTHER.name());
                }
            }
        }

        List<String> liveKeys = activeLiveKeys(project, event);
        List<RecordedChange> recorded = new ArrayList<>();
        for (int i = 0; i < candidates.size(); i++) {
            Candidate candidate = candidates.get(i);
            boolean live = liveKeys.contains(candidate.key());
            UpsertResult result = changes.upsert(candidate, live ? LiveStage.LIVE : LiveStage.NOT_LIVE, now);
            if (result.created() || result.stageChanged() || event.firstSync()) {
                recorded.add(new RecordedChange(result.id().value(), candidate.source(), candidate.kind().name(), event.ref(),
                        candidate.commit(), candidate.path(), candidate.text(), categories.get(i), live, event.firstSync()));
            }
        }
        changes.setLiveStage(event.source(), liveKeys, now);
        if (!recorded.isEmpty() || event.firstSync()) {
            events.publishEvent(new ChangesRecorded(event.source(), recorded, event.firstSync()));
        }
    }

    private List<String> activeLiveKeys(ProjectSource project, SnapshotActivated event) {
        Optional<String> commit = changes.activeCommit(event.source(), RefKind.LIVE.name());
        if (commit.isEmpty() && event.ref() == RefKind.LIVE) {
            commit = Optional.of(event.commit().value());
        }
        if (commit.isEmpty()) return List.of();
        Optional<String> content = reader.readFile(project, new CommitSha(commit.get()), project.changelog());
        if (content.isEmpty()) return List.of();
        if (ChangelogParser.parse(content.get()) instanceof Structured structured) {
            return structured.entries().stream().map(ChangelogEntry::normalizedKey).distinct().toList();
        }
        return List.of();
    }

    private void recordVault(Catalog catalog, SnapshotActivated event, Instant now) {
        ProjectSource vault = asProject(catalog);
        List<RepoFile> files = reader.readDocs(vault, event.commit());
        List<RecordedChange> recorded = new ArrayList<>();
        for (RepoFile file : files) {
            List<FileCommit> history = reader.history(vault, vault.developBranch(), file.path(), now.minus(BACKFILL));
            for (FileCommit commit : history) {
                String text = commit.subject().isBlank() ? file.path() + " geändert" : commit.subject();
                Candidate candidate = new Candidate(event.source(), ChangeKind.VAULT,
                        hash(file.path() + ":" + commit.sha().value()), commit.at(), commit.author(),
                        commit.sha().value(), file.path(), null, text);
                UpsertResult result = changes.upsert(candidate, LiveStage.LIVE, now);
                if (result.created() || result.stageChanged() || event.firstSync()) {
                    recorded.add(new RecordedChange(result.id().value(), candidate.source(), candidate.kind().name(), RefKind.MAIN,
                            candidate.commit(), candidate.path(), candidate.text(), ChangelogEntry.Category.OTHER.name(), true,
                            event.firstSync()));
                }
            }
        }
        if (!recorded.isEmpty() || event.firstSync()) {
            events.publishEvent(new ChangesRecorded(event.source(), recorded, event.firstSync()));
        }
    }

    private ProjectSource asProject(Catalog catalog) {
        var settings = catalog.vaultSettings();
        return new ProjectSource(catalog.vault(), "Vault", settings.mainBranch(), settings.mainBranch(), "", "",
                settings.include(), List.of(), List.of());
    }

    private static String hash(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
