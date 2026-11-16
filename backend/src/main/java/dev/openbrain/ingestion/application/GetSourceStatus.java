package dev.openbrain.ingestion.application;

import dev.openbrain.catalog.Catalog;
import dev.openbrain.catalog.CatalogHolder;
import dev.openbrain.catalog.ProjectSource;
import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceKind;
import dev.openbrain.catalog.SourceRef;
import dev.openbrain.identity.AccessScope;
import dev.openbrain.ingestion.application.port.SyncStates;
import dev.openbrain.knowledge.KnowledgeWriter;
import dev.openbrain.platform.StatusContributor;
import dev.openbrain.platform.StatusNote;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The status page: for each source the person may read, the last good commit and the outcome of the latest sync per
 * ref, plus the notes other modules contribute. A source outside the scope does not appear, neither in the list nor
 * in a note tied to it.
 */
public final class GetSourceStatus {

    private record Key(long source, RefKind ref) {}

    private final CatalogHolder catalogHolder;
    private final SyncStates states;
    private final KnowledgeWriter writer;
    private final List<StatusContributor> contributors;

    public GetSourceStatus(
            CatalogHolder catalogHolder,
            SyncStates states,
            KnowledgeWriter writer,
            List<StatusContributor> contributors) {
        this.catalogHolder = catalogHolder;
        this.states = states;
        this.writer = writer;
        this.contributors = List.copyOf(contributors);
    }

    public StatusView read(AccessScope scope) {
        Catalog catalog = catalogHolder.require();
        Map<Key, SyncStates.State> byKey = new HashMap<>();
        states.all().forEach(s -> byKey.put(new Key(s.source().value(), s.ref()), s));

        List<StatusView.SourceStatus> sources = new ArrayList<>();
        if (scope.canRead(catalog.vault().id())) {
            sources.add(sourceStatus(catalog.vault(), "Vault", List.of(RefKind.MAIN), byKey));
        }
        for (ProjectSource project : catalog.projects()) {
            if (scope.canRead(project.ref().id())) {
                sources.add(sourceStatus(
                        project.ref(), project.displayName(), List.of(RefKind.DEVELOP, RefKind.LIVE), byKey));
            }
        }

        List<StatusNote> notes = new ArrayList<>();
        for (StatusContributor contributor : contributors) {
            for (StatusNote note : contributor.notes()) {
                if (note.source() == null || scope.canRead(note.source())) {
                    notes.add(note);
                }
            }
        }
        return new StatusView(sources, notes);
    }

    private StatusView.SourceStatus sourceStatus(
            SourceRef ref, String name, List<RefKind> refs, Map<Key, SyncStates.State> byKey) {
        List<StatusView.RefStatus> result = new ArrayList<>();
        for (RefKind kind : refs) {
            SyncStates.State state = byKey.get(new Key(ref.id().value(), kind));
            String commit = writer.activeCommit(ref.id(), kind).map(c -> c.value()).orElse(null);
            result.add(state == null
                    ? new StatusView.RefStatus(kind, commit, null, null, null, List.of())
                    : new StatusView.RefStatus(
                            kind, commit, state.lastAttemptAt(), state.lastSuccessAt(), state.error(), state.warnings()));
        }
        SourceKind sourceKind = ref.kind();
        return new StatusView.SourceStatus(ref.id().value(), name, sourceKind, result);
    }
}
