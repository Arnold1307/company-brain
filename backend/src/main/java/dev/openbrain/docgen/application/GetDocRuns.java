package dev.openbrain.docgen.application;

import dev.openbrain.catalog.SourceId;
import dev.openbrain.docgen.application.port.DocRunStore;
import dev.openbrain.docgen.domain.DocGenException;
import dev.openbrain.docgen.domain.DocRun;
import dev.openbrain.docgen.domain.DocRunId;
import dev.openbrain.identity.AccessScope;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** Queries documentation generation runs strictly within the caller's {@link AccessScope}. */
public final class GetDocRuns {

    private static final int DEFAULT_LIMIT = 50;

    private final DocRunStore store;

    public GetDocRuns(DocRunStore store) {
        this.store = store;
    }

    public List<DocRun> list(AccessScope scope, @Nullable SourceId filterSource) {
        if (filterSource != null && !scope.canRead(filterSource)) {
            throw new DocGenException(DocGenException.Code.DOCGEN_NOT_FOUND, "Projekt nicht gefunden.");
        }
        return store.listForSources(scope.readable(), filterSource, DEFAULT_LIMIT);
    }

    public DocRun get(AccessScope scope, DocRunId id) {
        return store.findById(id)
                .filter(run -> scope.canRead(run.sourceId()))
                .orElseThrow(() -> new DocGenException(DocGenException.Code.DOCGEN_NOT_FOUND, "Doku-Lauf nicht gefunden."));
    }
}
