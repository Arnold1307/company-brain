package dev.openbrain.ingestion.application;

import dev.openbrain.catalog.Catalog;
import dev.openbrain.catalog.CatalogHolder;
import dev.openbrain.catalog.CommitSha;
import dev.openbrain.catalog.ProjectSource;
import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.catalog.SourceRef;
import dev.openbrain.catalog.VaultSettings;
import dev.openbrain.identity.AccessScope;
import dev.openbrain.identity.UserId;
import dev.openbrain.ingestion.application.port.FilePremises;
import dev.openbrain.ingestion.application.port.GitRepositoryReader;
import dev.openbrain.ingestion.application.port.SyncStates;
import dev.openbrain.ingestion.application.port.SyncStates.State;
import dev.openbrain.ingestion.domain.FilePremise;
import dev.openbrain.ingestion.domain.FilePremisePath;
import dev.openbrain.ingestion.domain.FilePremiseState;
import dev.openbrain.ingestion.domain.FilePremiseStateChange;
import dev.openbrain.knowledge.KnowledgeWriter;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class FilePremiseService {
    private static final Logger LOG = LoggerFactory.getLogger(FilePremiseService.class);

    private record Key(SourceId source, RefKind ref) {}

    private final CatalogHolder catalogHolder;
    private final FilePremises premises;
    private final GitRepositoryReader git;
    private final SyncStates syncStates;
    private final KnowledgeWriter knowledge;
    private final Clock clock;

    public FilePremiseService(
            CatalogHolder catalogHolder,
            FilePremises premises,
            GitRepositoryReader git,
            SyncStates syncStates,
            KnowledgeWriter knowledge,
            Clock clock) {
        this.catalogHolder = catalogHolder;
        this.premises = premises;
        this.git = git;
        this.syncStates = syncStates;
        this.knowledge = knowledge;
        this.clock = clock;
    }

    public long create(AccessScope scope, UserId creator, long sourceId, RefKind ref, String rawPath) {
        SourceId source = new SourceId(sourceId);
        if (!scope.canRead(source)) {
            throw new PremiseNotFound();
        }
        String path = FilePremisePath.requireValid(rawPath);
        if (target(source, ref).isEmpty()) {
            throw new IllegalArgumentException("Quelle und Ref sind nicht konfiguriert.");
        }
        return premises.create(source, ref, path, creator, clock.instant());
    }

    public List<FilePremiseView> list(AccessScope scope, UserId currentUser) {
        List<FilePremise> readable = premises.list(scope);
        refresh(readable);
        List<FilePremiseView> result = new ArrayList<>(readable.size());
        for (FilePremise premise : readable) {
            FilePremise current = premises.find(premise.id(), scope).orElseThrow(PremiseNotFound::new);
            result.add(view(current, currentUser));
        }
        return List.copyOf(result);
    }

    public boolean delete(long id, AccessScope scope, UserId creator) {
        return premises.delete(id, creator, scope);
    }

    private void refresh(List<FilePremise> readable) {
        Map<Key, SyncStates.State> syncByKey = new HashMap<>();
        for (SyncStates.State state : syncStates.all()) {
            syncByKey.put(new Key(state.source(), state.ref()), state);
        }
        Map<Key, List<FilePremise>> grouped = new HashMap<>();
        for (FilePremise premise : readable) {
            grouped.computeIfAbsent(new Key(premise.source(), premise.ref()), ignored -> new ArrayList<>()).add(premise);
        }
        for (Map.Entry<Key, List<FilePremise>> entry : grouped.entrySet()) {
            refresh(entry.getKey(), entry.getValue(), syncByKey.get(entry.getKey()));
        }
    }

    private void refresh(Key key, List<FilePremise> group, @Nullable State sync) {
        Optional<ProjectSource> target = target(key.source(), key.ref());
        if (target.isEmpty()) {
            recordUncheckable(group, "Quelle oder Ref ist nicht mehr konfiguriert.");
            return;
        }
        if (sync == null || sync.lastSuccessAt() == null || sync.error() != null) {
            String reason = sync != null && sync.error() != null ? sync.error() : "Noch kein erfolgreicher Sync.";
            recordUncheckable(group, reason);
            return;
        }
        Optional<CommitSha> active = knowledge.activeCommit(key.source(), key.ref());
        if (active.isEmpty()) {
            recordUncheckable(group, "Kein erfolgreich synchronisierter Stand verfügbar.");
            return;
        }
        List<String> paths;
        try {
            paths = git.listPaths(target.get(), active.get());
        } catch (RuntimeException failure) {
            LOG.warn("Could not evaluate file premises for source {} ref {}", key.source().value(), key.ref(), failure);
            recordUncheckable(group, "Repository-Baum konnte nicht geprüft werden.");
            return;
        }
        Set<String> present = Set.copyOf(paths);
        for (FilePremise premise : group) {
            boolean exists = present.contains(premise.path());
            FilePremiseState state = exists
                    ? FilePremiseState.HOLDS
                    : premise.everHeld() ? FilePremiseState.BROKEN : FilePremiseState.DORMANT;
            premises.recordCheck(
                    premise.id(),
                    state,
                    active.get().value(),
                    clock.instant(),
                    exists ? null : state == FilePremiseState.BROKEN
                            ? "Datei fehlt im zuletzt erfolgreich synchronisierten Stand."
                            : "Datei war im zuletzt erfolgreich synchronisierten Stand nicht vorhanden.");
        }
    }

    private void recordUncheckable(List<FilePremise> group, String reason) {
        for (FilePremise premise : group) {
            premises.recordCheck(premise.id(), FilePremiseState.UNCHECKABLE, null, clock.instant(), reason);
        }
    }

    private Optional<ProjectSource> target(SourceId source, RefKind ref) {
        Optional<Catalog> maybe = catalogHolder.current();
        if (maybe.isEmpty()) {
            return Optional.empty();
        }
        Catalog catalog = maybe.get();
        if (catalog.vault().id().equals(source) && ref == RefKind.MAIN) {
            VaultSettings settings = catalog.vaultSettings();
            SourceRef vault = catalog.vault();
            return Optional.of(new ProjectSource(
                    vault, "Vault", settings.mainBranch(), settings.mainBranch(), "", "",
                    settings.include(), List.of(), List.of()));
        }
        return catalog.projects().stream()
                .filter(project -> project.ref().id().equals(source))
                .filter(project -> ref == RefKind.DEVELOP || ref == RefKind.LIVE)
                .findFirst();
    }

    private FilePremiseView view(FilePremise premise, UserId currentUser) {
        List<FilePremiseStateChange> history = premises.history(premise.id());
        return new FilePremiseView(
                premise.id(),
                premise.source().value(),
                premise.ref(),
                premise.path(),
                premise.state(),
                premise.checkedCommit(),
                premise.checkedAt(),
                premise.lastPresentCommit(),
                premise.reason(),
                premise.createdAt(),
                premise.createdBy().equals(currentUser),
                history);
    }

    public static final class PremiseNotFound extends RuntimeException {}
}
