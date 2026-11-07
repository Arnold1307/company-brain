package dev.openbrain.changes.application;

import dev.openbrain.catalog.Catalog;
import dev.openbrain.catalog.CommitSha;
import dev.openbrain.catalog.ProjectSource;
import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.changes.ChangeId;
import dev.openbrain.changes.ChangeKind;
import dev.openbrain.changes.LiveStage;
import dev.openbrain.changes.adapter.out.ChangeJdbcRepository;
import dev.openbrain.changes.adapter.out.ChangeJdbcRepository.Candidate;
import dev.openbrain.changes.domain.ChangelogEntry;
import dev.openbrain.changes.domain.ChangelogParser;
import dev.openbrain.changes.domain.Structured;
import dev.openbrain.catalog.SourceRef;
import dev.openbrain.ingestion.FileCommit;
import dev.openbrain.ingestion.RepoFile;
import dev.openbrain.ingestion.events.SnapshotActivated;
import dev.openbrain.platform.events.ChangesRecorded;
import dev.openbrain.platform.events.RecordedChange;
import dev.openbrain.ingestion.application.port.GitRepositoryReader;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.jspecify.annotations.Nullable;

/** Records changes from an activated documentation snapshot; Git dates, rather than heading dates, are authoritative. */
@Service
public final class RecordChanges {

    private static final Duration BACKFILL = Duration.ofDays(90);
    private final Catalog catalog;
    private final GitRepositoryReader reader;
    private final ChangeJdbcRepository changes;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public RecordChanges(
            Catalog catalog,
            GitRepositoryReader reader,
            ChangeJdbcRepository changes,
            ApplicationEventPublisher events,
            Clock clock) {
        this.catalog = catalog;
        this.reader = reader;
        this.changes = changes;
        this.events = events;
        this.clock = clock;
    }

    @EventListener
    public void record(SnapshotActivated event) {
        Instant now = clock.instant();
        Optional<ProjectSource> project = catalog.projects().stream()
                .filter(p -> p.ref().id().equals(event.source()))
                .findFirst();
        if (project.isPresent()) {
            recordProject(project.get(), event, now);
        } else if (catalog.vault().id().equals(event.source())) {
            recordVault(event, now);
        } else {
            return;
        }
    }

    private void recordProject(ProjectSource project, SnapshotActivated event, Instant now) {
        String branch = event.ref() == RefKind.LIVE ? project.liveBranch() : project.developBranch();
        if (project.changelog().isBlank()) return;
        Optional<String> content = reader.readFile(project, event.commit(), project.changelog());
        if (content.isEmpty()) return;
        List<FileCommit> history = reader.history(project, branch, project.changelog(), now.minus(BACKFILL));
        if (history.isEmpty()) return;

        List<Candidate> candidates = new ArrayList<>();
        List<String> categories = new ArrayList<>();
        var parsed = ChangelogParser.parse(content.get());
        if (parsed instanceof Structured structured) {
            for (ChangelogEntry entry : structured.entries()) {
                FileCommit occurrence = occurrence(entry, project, history);
                if (occurrence != null) {
                    candidates.add(new Candidate(
                            event.source(), ChangeKind.CHANGELOG, entry.normalizedKey(), occurrence.at(),
                            occurrence.author(), occurrence.sha().value(), project.changelog(),
                            entry.version().orElse(null), entry.text()));
                    categories.add(entry.category().name());
                }
            }
        } else {
            String text = ((dev.openbrain.changes.domain.Unrecognized) parsed).content().strip();
            if (!text.isBlank()) {
                FileCommit occurrence = history.getFirst();
                Optional<String> previous = event.previous()
                        .flatMap(commit -> reader.readFile(project, commit, project.changelog()));
                if (previous.isEmpty() && history.size() > 1) {
                    previous = reader.readFile(project, history.get(1).sha(), project.changelog());
                }
                List<String> oldLines = previous.stream()
                        .flatMap(value -> value.lines())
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
        changes.setLiveStage(event.source(), liveKeys, now);
        List<RecordedChange> recorded = new ArrayList<>();
        for (int i = 0; i < candidates.size(); i++) {
            Candidate candidate = candidates.get(i);
            boolean live = liveKeys.contains(candidate.key());
            ChangeId id = changes.upsert(candidate, live ? LiveStage.LIVE : LiveStage.NOT_LIVE, now);
            recorded.add(new RecordedChange(id.value(), candidate.source(), candidate.kind().name(), event.ref(),
                    candidate.commit(), candidate.path(), candidate.text(), categories.get(i), live, event.firstSync()));
        }
        changes.setLiveStage(event.source(), liveKeys, now);
        events.publishEvent(new ChangesRecorded(event.source(), recorded, event.firstSync()));
    }

    private @Nullable FileCommit occurrence(ChangelogEntry entry, ProjectSource project, List<FileCommit> history) {
        // The parser gives stable keys across release headings. Choose the newest history event whose snapshot
        // contains this exact semantic entry; inspecting each commit avoids trusting the changelog's stated date.
        for (FileCommit commit : history) {
            Optional<String> atCommit = reader.readFile(project, commit.sha(), project.changelog());
            if (atCommit.isEmpty()) continue;
            if (ChangelogParser.parse(atCommit.get()) instanceof Structured structured
                    && structured.entries().stream().anyMatch(e -> e.normalizedKey().equals(entry.normalizedKey()))) {
                return commit;
            }
        }
        return null;
    }

    private List<String> activeLiveKeys(ProjectSource project, SnapshotActivated event) {
        Optional<String> commit = event.ref() == RefKind.LIVE
                ? Optional.of(event.commit().value())
                : changes.activeCommit(event.source(), RefKind.LIVE.name());
        if (commit.isEmpty()) return List.of();
        Optional<String> content = reader.readFile(project, new CommitSha(commit.get()), project.changelog());
        if (content.isEmpty()) return List.of();
        if (ChangelogParser.parse(content.get()) instanceof Structured structured) {
            return structured.entries().stream().map(ChangelogEntry::normalizedKey).distinct().toList();
        }
        return List.of();
    }

    private void recordVault(SnapshotActivated event, Instant now) {
        ProjectSource vault = asProject();
        List<RepoFile> files = reader.readDocs(vault, event.commit());
        List<RecordedChange> recorded = new ArrayList<>();
        for (RepoFile file : files) {
            List<FileCommit> history = reader.history(vault, vault.developBranch(), file.path(), now.minus(BACKFILL));
            for (FileCommit commit : history) {
                String text = commit.subject().isBlank() ? file.path() + " geändert" : commit.subject();
                Candidate candidate = new Candidate(event.source(), ChangeKind.VAULT,
                        hash(file.path() + ":" + commit.sha().value()), commit.at(), commit.author(),
                        commit.sha().value(), file.path(), null, text);
                ChangeId id = changes.upsert(candidate, LiveStage.LIVE, now);
                recorded.add(new RecordedChange(id.value(), candidate.source(), candidate.kind().name(), RefKind.MAIN,
                        candidate.commit(), candidate.path(), candidate.text(), ChangelogEntry.Category.OTHER.name(), true,
                        event.firstSync()));
            }
        }
        events.publishEvent(new ChangesRecorded(event.source(), recorded, event.firstSync()));
    }

    private ProjectSource asProject() {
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
